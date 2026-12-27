package com.nuvio.tv.core.apps

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.drawable.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val CUSTOM_ICON_DIR = "custom_app_icons"
/** Longest side of a picked icon image, in pixels. */
private const val CUSTOM_ICON_MAX_PX = 512

/**
 * An app shown in the side menu: its name (the user's own, if they renamed it) and its logo ([MenuIcons]).
 * [glyph]: the logo is one colour, tinted like the menu's own icons; otherwise it is shown grey.
 */
data class MenuApp(
    val packageName: String,
    val label: String,
    val icon: Bitmap?,
    val glyph: Boolean,
    /** A link to the picture instead of [icon]: a radio station's logo in Quick Settings. */
    val picture: String? = null
)

/** One app that can be opened from the launcher. */
data class InstalledApp(
    val packageName: String,
    /** The name shown: the user's own name for the app if they gave one, else the app's. */
    val label: String,
    /** True when the app has a TV (leanback) entry; those show their banner. */
    val isTvApp: Boolean,
    /** The name the app itself uses. */
    val originalLabel: String = label,
    /** The activity the app opens from the launcher; icon packs are matched on it. */
    val componentName: ComponentName? = null,
    /** Changes whenever the icon pack or this app's chosen icon changes, so cards load the new image. */
    val iconKey: String = "",
    /** The user hid this app from the Home row. It still shows (dimmed) on the Apps page so it can be shown again. */
    val hidden: Boolean = false,
    /** The user hid this app from the Apps page (this profile). The gear panel's Apps still lists it. */
    val hiddenOnPage: Boolean = false,
    /** Pinned to the side menu, like a taskbar shortcut (this profile). */
    val pinned: Boolean = false,
    /** The user hid this app from the gear panel's Apps (this profile). Settings > Hidden apps brings it back. */
    val hiddenInGear: Boolean = false
) {
    /** Hidden from at least one place: listed in Settings > Hidden apps. */
    val hiddenAnywhere: Boolean get() = hidden || hiddenOnPage || hiddenInGear
}

/**
 * The app tiles' pictures, by app and tile shape. Sized by memory (24 MB), not count: Home's row, the Apps page and
 * the gear panel each use their own shape, and 48 pictures in all kept pushing each other out, so the Apps row loaded
 * its pictures again every time it was reached (blank logos, and the lag on the way to it). A tile shows what's here
 * in its first frame ([peek]) rather than a blank one while it asks.
 */
object AppTileImages {
    val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    fun key(app: InstalledApp, shape: AppTileShape) = app.packageName + "|" + app.iconKey + "|" + shape.key
    fun peek(app: InstalledApp, shape: AppTileShape): Bitmap? = cache.get(key(app, shape))
}

/**
 * The apps on this device, the way FLauncher / ArcLauncher list them: everything with a
 * LEANBACK_LAUNCHER entry, plus (for phones and apps with only a normal icon) LAUNCHER entries.
 * Updates itself when an app is installed, updated or removed.
 */
@Singleton
class InstalledAppsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val iconPackManager: IconPackManager,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager
) {
    private val pm: PackageManager get() = context.packageManager

    private val images = AppTileImages.cache
    // Side-menu logos (pinned apps and the app playing), by package.
    private val menuIcons = LruCache<String, MenuIcon>(16)

    // Everything here (the order, hidden apps, names, icon pack and icon picks) belongs to the Nuvio profile in use: the
    // first profile keeps the original file, each other profile has its own ("launcher_apps_p<id>") and starts with the
    // usual A to Z. The Apps page and the Home row share it within a profile.
    private fun prefsFor(profileId: Int) =
        com.nuvio.tv.core.profile.ActiveProfile.prefsFor(context, "launcher_apps", profileId)

    @Volatile private var prefs = prefsFor(profileManager.activeProfileId.value)

    // The order the user arranged (package names). Apps not in it follow, A to Z.
    private val savedOrder = MutableStateFlow(AppOrder.decode(prefs.getString(KEY_ORDER, null)))
    private val savedLabels = MutableStateFlow(AppLabels.decode(prefs.getString(KEY_LABELS, null)))
    // The icon pack used for every app (a package name), and icons picked for single apps.
    private val savedPack = MutableStateFlow(prefs.getString(KEY_ICON_PACK, null)?.takeIf { it.isNotBlank() })
    private val savedIcons = MutableStateFlow(AppLabels.decode(prefs.getString(KEY_ICONS, null)))
    // Apps the user hid from the Home row (package names).
    private val savedHidden = MutableStateFlow(AppHidden.decode(prefs.getString(KEY_HIDDEN, null)))
    // Apps the user hid from the Apps page (package names).
    private val savedHiddenPage = MutableStateFlow(AppHidden.decode(prefs.getString(KEY_HIDDEN_PAGE, null)))
    // Apps the user hid from the gear panel's Apps (package names).
    private val savedHiddenGear = MutableStateFlow(AppHidden.decode(prefs.getString(KEY_HIDDEN_GEAR, null)))
    // Apps pinned to the side menu (package names), in the order they were pinned.
    private val savedPinned = MutableStateFlow(AppOrder.decode(prefs.getString(KEY_PINNED, null)))

    init {
        // Switching profile loads that profile's arrangement.
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob()).launch {
            com.nuvio.tv.core.profile.ActiveProfile.baselineReady.await()
            profileManager.activeProfileId.collect { id ->
                // Always read again: a profile that existed before gets its one-time copy only now (see ActiveProfile).
                readSaved(prefsFor(id))
            }
        }
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob()).launch {
            settingsRestored.collect { if (it > 0) reload() }
        }
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob()).launch {
            com.nuvio.tv.mobile.PhoneOwnMenu.state.collect { savedPinned.value = pinnedIn(prefs) }
        }
    }

    /** Settings Sync wrote this profile's arrangement from another TV: read it again. */
    fun reload() = readSaved(prefsFor(com.nuvio.tv.core.profile.ActiveProfile.id))

    /** The pinned apps: a phone's own ones when it keeps its own menu. */
    private fun pinnedIn(saved: android.content.SharedPreferences) = AppOrder.decode(
        com.nuvio.tv.mobile.PhoneOwnMenu.of(profileManager.activeProfileId.value)?.pinned ?: saved.getString(KEY_PINNED, null))

    private fun readSaved(next: android.content.SharedPreferences) {
        prefs = next
        images.evictAll()
        savedOrder.value = AppOrder.decode(next.getString(KEY_ORDER, null))
        savedLabels.value = AppLabels.decode(next.getString(KEY_LABELS, null))
        savedPack.value = next.getString(KEY_ICON_PACK, null)?.takeIf { it.isNotBlank() }
        savedIcons.value = AppLabels.decode(next.getString(KEY_ICONS, null))
        savedHidden.value = AppHidden.decode(next.getString(KEY_HIDDEN, null))
        savedHiddenPage.value = AppHidden.decode(next.getString(KEY_HIDDEN_PAGE, null))
        savedHiddenGear.value = AppHidden.decode(next.getString(KEY_HIDDEN_GEAR, null))
        savedPinned.value = pinnedIn(next)
    }
    val order: StateFlow<List<String>> = savedOrder.asStateFlow()
    val selectedIconPack: StateFlow<String?> = savedPack.asStateFlow()

    /** Emits the current list at once, then again whenever the set of apps or their order changes. */
    val apps: Flow<List<InstalledApp>> = combine(installed(), savedOrder, savedLabels, savedPack, savedIcons, savedHidden, savedHiddenPage, savedPinned, savedHiddenGear) { values ->
        @Suppress("UNCHECKED_CAST")
        val list = values[0] as List<InstalledApp>
        @Suppress("UNCHECKED_CAST")
        val order = values[1] as List<String>
        @Suppress("UNCHECKED_CAST")
        val labels = values[2] as Map<String, String>
        val pack = values[3] as String?
        @Suppress("UNCHECKED_CAST")
        val icons = values[4] as Map<String, String>
        @Suppress("UNCHECKED_CAST")
        val hidden = values[5] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val hiddenPage = values[6] as Set<String>
        @Suppress("UNCHECKED_CAST")
        val pinned = (values[7] as List<String>).toSet()
        @Suppress("UNCHECKED_CAST")
        val hiddenGear = values[8] as Set<String>
        AppOrder.apply(
            list.map { app ->
                val named = labels[app.packageName]?.let { app.copy(label = it) } ?: app
                named.copy(iconKey = IconChoice.key(pack, icons[app.packageName]), hidden = app.packageName in hidden, hiddenOnPage = app.packageName in hiddenPage, pinned = app.packageName in pinned, hiddenInGear = app.packageName in hiddenGear)
            },
            order
        )
    }

    /** The apps the Home row shows: [apps] without the ones the user hid. */
    val homeApps: Flow<List<InstalledApp>> = apps.map { list -> list.filterNot { it.hidden } }

    /** Hides [app] from the Home row ([hidden] true) or shows it there again. Nothing is uninstalled. */
    fun setHidden(app: InstalledApp, hidden: Boolean) {
        val updated = AppHidden.set(savedHidden.value, app.packageName, hidden)
        prefs.edit().putString(KEY_HIDDEN, AppHidden.encode(updated)).apply()
        savedHidden.value = updated
    }

    /** Hides [app] from the Apps page ([hidden] true) or shows it there again, for the active profile. Nothing is uninstalled. */
    fun setHiddenOnPage(app: InstalledApp, hidden: Boolean) {
        val updated = AppHidden.set(savedHiddenPage.value, app.packageName, hidden)
        prefs.edit().putString(KEY_HIDDEN_PAGE, AppHidden.encode(updated)).apply()
        savedHiddenPage.value = updated
    }

    /** Hides [app] from the gear panel's Apps ([hidden] true) or shows it there again, for the active profile. */
    fun setHiddenInGear(app: InstalledApp, hidden: Boolean) {
        val updated = AppHidden.set(savedHiddenGear.value, app.packageName, hidden)
        prefs.edit().putString(KEY_HIDDEN_GEAR, AppHidden.encode(updated)).apply()
        savedHiddenGear.value = updated
    }

    /** The apps pinned to the side menu (package names, in the order pinned), for the profile in use. Where they sit in the menu is part of the page order (SideMenuPages.orderWithApps). */
    val pinned: StateFlow<List<String>> = savedPinned.asStateFlow()

    /** Icons picked for single apps (package to choice), so the side menu follows a change. */
    val iconPicks: StateFlow<Map<String, String>> = savedIcons.asStateFlow()

    /** The names the user gave apps (package to name), so the side menu follows a rename. */
    val labels: StateFlow<Map<String, String>> = savedLabels.asStateFlow()

    /** Pins [app] to the side menu (at the end) or takes it off. */
    fun setPinned(app: InstalledApp, pinned: Boolean) = setPinned(app.packageName, pinned)

    fun setPinned(packageName: String, pinned: Boolean) {
        val now = savedPinned.value
        savePinned(if (pinned) (now - packageName) + packageName else now - packageName)
    }

    private fun savePinned(list: List<String>) {
        val own = com.nuvio.tv.mobile.PhoneOwnMenu.edit(profileManager.activeProfileId.value) { it.copy(pinned = AppOrder.encode(list)) }
        if (!own) prefs.edit().putString(KEY_PINNED, AppOrder.encode(list)).apply()
        savedPinned.value = list
    }

    /** Uses the icon pack [packageName] for every app; null goes back to each app's own icon. Per-app picks are kept. */
    fun setIconPack(packageName: String?) {
        val clean = packageName?.takeIf { it.isNotBlank() }
        prefs.edit().apply { if (clean == null) remove(KEY_ICON_PACK) else putString(KEY_ICON_PACK, clean) }.apply()
        images.evictAll()
        savedPack.value = clean
    }

    /**
     * Picks the icon for one app: [choice] is an icon from a pack ([IconChoice.fromPack]), [IconChoice.SYSTEM]
     * (the app's own, whatever the pack says) or null (follow the icon pack again).
     */
    fun setAppIcon(app: InstalledApp, choice: String?) {
        val previous = savedIcons.value[app.packageName]
        val updated = if (choice.isNullOrBlank()) savedIcons.value - app.packageName else savedIcons.value + (app.packageName to choice)
        prefs.edit().putString(KEY_ICONS, AppLabels.encode(updated)).apply()
        images.evictAll()
        savedIcons.value = updated
        // An image the user picked earlier is not needed any more. Only this profile's own files are removed.
        if (previous != null && previous != choice) {
            IconChoice.fileName(previous)
                ?.takeIf { it.startsWith("p${profileManager.activeProfileId.value}_") }
                ?.let { runCatching { File(customIconDir(), it).delete() } }
        }
    }

    private fun customIconDir() = File(context.filesDir, CUSTOM_ICON_DIR)

    /**
     * Uses the image at [uri] (picked in a file manager) as [app]'s icon, for the active profile. The image is copied into
     * the app's own storage and scaled down, so it keeps working if the original is moved or deleted. False when the
     * file is not an image the device can read.
     */
    suspend fun setCustomIcon(app: InstalledApp, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= CUSTOM_ICON_MAX_PX) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching false
            val longest = maxOf(decoded.width, decoded.height)
            val bitmap = if (longest > CUSTOM_ICON_MAX_PX) {
                val scale = CUSTOM_ICON_MAX_PX.toFloat() / longest
                Bitmap.createScaledBitmap(
                    decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true
                )
            } else decoded
            val dir = customIconDir().apply { mkdirs() }
            val name = "p${profileManager.activeProfileId.value}_${app.packageName}_${System.currentTimeMillis()}.png"
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            setAppIcon(app, IconChoice.fromFile(name))
            true
        }.getOrDefault(false)
    }

    /** The icon pack chosen for this app alone, or null when it follows the global pack. */
    fun appIconChoice(app: InstalledApp): String? = savedIcons.value[app.packageName]

    /** Gives [app] the name [name] on the Apps page and the Home row; blank puts the app's own name back. */
    fun rename(app: InstalledApp, name: String?) {
        val updated = AppLabels.set(savedLabels.value, app.packageName, name)
        prefs.edit().putString(KEY_LABELS, AppLabels.encode(updated)).apply()
        savedLabels.value = updated
    }

    /**
     * Moves [app] one place earlier (-1) or later (+1) in the list as it is shown now. With [skipHidden] (the Home
     * row) the app swaps places with the next app that is shown there, not with a hidden one in between.
     */
    fun move(shown: List<InstalledApp>, app: InstalledApp, delta: Int, skipHidden: Boolean = false, skipHiddenOnPage: Boolean = false) {
        val hidden = shown.filter { (skipHidden && it.hidden) || (skipHiddenOnPage && it.hiddenOnPage) }.map { it.packageName }.toSet()
        val updated = AppOrder.move(shown.map { it.packageName }, app.packageName, delta, hidden) ?: return
        prefs.edit().putString(KEY_ORDER, AppOrder.encode(updated)).apply()
        savedOrder.value = updated
    }

    private fun installed(): Flow<List<InstalledApp>> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                // An icon pack that was updated or removed must be read again.
                iconPackManager.invalidateCache(i?.data?.schemeSpecificPart)
                images.evictAll()
                trySend(Unit)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        context.registerReceiver(receiver, filter)
        trySend(Unit)
        awaitClose { runCatching { context.unregisterReceiver(receiver) } }
    }.refreshSafely(fallback = emptyList()) { query() }.flowOn(Dispatchers.IO)

    companion object {
        private const val KEY_ORDER = "order"
        private const val KEY_LABELS = "labels"
        private const val KEY_ICON_PACK = "icon_pack"
        private const val KEY_ICONS = "icons"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_HIDDEN_PAGE = "hidden_page"
        private const val KEY_HIDDEN_GEAR = "hidden_gear"
        private const val KEY_PINNED = "pinned_menu"

        /** Ticks when Settings Sync wrote this TV's app arrangement from another TV (LauncherSettingsSync). */
        val settingsRestored = MutableStateFlow(0)
    }

    private fun query(): List<InstalledApp> {
        fun list(category: String) = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category), 0
        )
        val tv = list(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvPackages = tv.map { it.activityInfo.packageName }.toSet()
        val normal = list(Intent.CATEGORY_LAUNCHER).filter { it.activityInfo.packageName !in tvPackages }
        return (tv.map { it to true } + normal.map { it to false })
            .filter { (ri, _) -> ri.activityInfo.packageName != context.packageName }
            .distinctBy { (ri, _) -> ri.activityInfo.packageName }
            .map { (ri, isTv) ->
                InstalledApp(
                    packageName = ri.activityInfo.packageName,
                    label = ri.loadLabel(pm).toString(),
                    isTvApp = isTv,
                    componentName = ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    /** The app's banner (TV apps) or icon for [tileShape], from the icon pack if one applies, loaded off the main thread and remembered. */
    suspend fun image(app: InstalledApp, tileShape: AppTileShape = AppTileShapeStore.shape.value): Bitmap? {
        val cacheKey = AppTileImages.key(app, tileShape)
        images.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            chosenIcon(app.packageName, app.componentName)?.let { picked ->
                val art = if (tileShape.usesIcon) AppTileArt.prepare(picked, tileShape.round) else picked
                images.put(cacheKey, art)
                return@withContext art
            }
            runCatching {
                val info = pm.getApplicationInfo(app.packageName, 0)
                // Only the banner shape shows a TV app's banner; the square shapes use its icon.
                val banner = app.isTvApp && !tileShape.usesIcon
                val drawable = (if (banner) info.loadBanner(pm) else null) ?: info.loadIcon(pm)
                if (tileShape.usesIcon) {
                    // Filled to the whole shape, like Projectivy (see AppTileArt).
                    AppTileArt.fullBleed(drawable) ?: AppTileArt.prepare(drawable.toBitmap(192, 192), tileShape.round)
                } else {
                    // Banners are wider than tall; keep their shape, size icons to the card.
                    drawable.toBitmap(if (banner) 320 else 144, if (banner) 180 else 144)
                }
            }.getOrNull()?.also { images.put(cacheKey, it) }
        }
    }

    /**
     * The icon the user chose for [packageName] in Apps: an image picked from a file, an icon picked from a pack, or
     * the icon pack's icon for it. Null for the app's own icon. Call off the main thread.
     */
    private suspend fun chosenIcon(packageName: String, component: android.content.ComponentName?): Bitmap? {
        val choice = savedIcons.value[packageName]
        val pack = savedPack.value
        IconChoice.fileName(choice)?.let { name ->
            runCatching { BitmapFactory.decodeFile(File(customIconDir(), name).path) }.getOrNull()?.let { return it }
        }
        return runCatching {
            when {
                choice == IconChoice.SYSTEM -> null
                choice != null -> IconChoice.parse(choice)?.let { (packPackage, drawable) ->
                    iconPackManager.loadSpecificIcon(packPackage, drawable)
                }
                pack != null -> iconPackManager.loadIconForApp(packageName, component, pack)
                else -> null
            }?.asAndroidBitmap()
        }.getOrNull()
    }

    /** Opens the app. False when it has nothing to open (for example it was just removed). */
    fun launch(app: InstalledApp): Boolean = launch(app.packageName)

    /** Opens the app [packageName] (also a side-menu shortcut). False when it has nothing to open. */
    fun launch(packageName: String): Boolean {
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
            ?: return false
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess.also { opened -> if (opened) RecentApps.note(context, packageName) }
    }

    /**
     * [packageName] as the side menu shows it: name and square icon (never its banner), loaded off the main thread.
     * Null when the app isn't installed (a pinned app that was removed).
     */
    suspend fun menuApp(packageName: String): MenuApp? = withContext(Dispatchers.IO) {
        val info = runCatching { pm.getApplicationInfo(packageName, 0) }.getOrNull() ?: return@withContext null
        val label = savedLabels.value[packageName] ?: pm.getApplicationLabel(info).toString()
        // Kept by the icon chosen in Apps too, so a new choice is loaded.
        val key = packageName + "|" + IconChoice.key(savedPack.value, savedIcons.value[packageName])
        val icon = menuIcons.get(key) ?: runCatching {
            val component = (pm.getLeanbackLaunchIntentForPackage(packageName) ?: pm.getLaunchIntentForPackage(packageName))?.component
            MenuIcons.load(context, pm, packageName, chosenIcon(packageName, component))
        }.getOrNull()?.also { menuIcons.put(key, it) }
        MenuApp(packageName, label, icon?.bitmap, icon?.glyph == true)
    }

    /** The system's page for the app: Force stop, Uninstall, Clear data. */
    fun openAppInfo(app: InstalledApp): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
}

/** How an app's icon is chosen, kept apart from Android so it can be tested. */
object IconChoice {
    /** This app shows its own icon, whatever icon pack is selected. */
    const val SYSTEM = "system"
    private const val PREFIX = "iconpack:"
    private const val FILE_PREFIX = "file:"

    /** An image the user picked from a file manager, saved in the app's own storage under [name]. */
    fun fromFile(name: String) = "$FILE_PREFIX$name"

    /** The saved file name of an image choice; null for anything else. */
    fun fileName(choice: String?): String? =
        choice?.takeIf { it.startsWith(FILE_PREFIX) }?.removePrefix(FILE_PREFIX)
            ?.takeIf { it.isNotBlank() && '/' !in it && '\\' !in it }

    fun fromPack(packPackage: String, drawable: String) = "$PREFIX$packPackage:$drawable"

    /** The icon pack and drawable of a pack choice; null for anything else. */
    fun parse(choice: String?): Pair<String, String>? {
        if (choice == null || !choice.startsWith(PREFIX)) return null
        val parts = choice.removePrefix(PREFIX).split(':', limit = 2)
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) parts[0] to parts[1] else null
    }

    /** Changes whenever the pack or this app's own choice does. */
    fun key(pack: String?, choice: String?) = "${pack.orEmpty()}|${choice.orEmpty()}"
}

/** The saved arrangement of apps, kept apart from Android so it can be tested. */
object AppOrder {
    fun encode(order: List<String>): String = order.joinToString("\n")
    fun decode(saved: String?): List<String> = saved?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    /** [apps] (A to Z) rearranged: saved packages first in their saved order, anything new after, A to Z. */
    fun apply(apps: List<InstalledApp>, order: List<String>): List<InstalledApp> {
        if (order.isEmpty()) return apps
        val rank = order.withIndex().associate { it.value to it.index }
        return apps.sortedWith(compareBy<InstalledApp> { rank[it.packageName] ?: Int.MAX_VALUE }.thenBy { it.label.lowercase() })
    }

    /** The whole shown order with [pkg] moved by [delta] places; null when it can't move that way. */
    fun move(shown: List<String>, pkg: String, delta: Int, hidden: Set<String> = emptySet()): List<String>? {
        val from = shown.indexOf(pkg)
        if (from < 0 || delta == 0) return null
        // Hidden apps are not in the row the user is looking at, so one place there steps over them.
        val step = if (delta > 0) 1 else -1
        var to = from
        var left = kotlin.math.abs(delta)
        while (left > 0) {
            to += step
            if (to !in shown.indices) return null
            if (shown[to] !in hidden) left--
        }
        return shown.toMutableList().apply { add(to, removeAt(from)) }
    }
}

/** The apps hidden from the Home row, kept apart from Android so it can be tested. One package per line. */
object AppHidden {
    fun encode(hidden: Set<String>): String = AppOrder.encode(hidden.sorted())
    fun decode(saved: String?): Set<String> = saved?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    fun set(hidden: Set<String>, pkg: String, hide: Boolean): Set<String> = if (hide) hidden + pkg else hidden - pkg
}

/** The names the user gave apps, kept apart from Android so it can be tested. One line per app: package, tab, name. */
object AppLabels {
    fun encode(labels: Map<String, String>): String = labels.entries.joinToString("\n") { "${it.key}\t${it.value.replace('\n', ' ').replace('\t', ' ')}" }

    fun decode(saved: String?): Map<String, String> = saved?.lines().orEmpty().mapNotNull { line ->
        val i = line.indexOf('\t')
        if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
    }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }.toMap()

    /** [labels] with [pkg] named [name] (trimmed, at most 40 characters), or with the custom name removed when blank. */
    fun set(labels: Map<String, String>, pkg: String, name: String?): Map<String, String> {
        val clean = name?.replace('\n', ' ')?.replace('\t', ' ')?.trim()?.take(40).orEmpty()
        return if (clean.isEmpty()) labels - pkg else labels + (pkg to clean)
    }
}
