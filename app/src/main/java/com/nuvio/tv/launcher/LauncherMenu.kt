package com.nuvio.tv.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.APP_SHORTCUT_ROUTE_PREFIX
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledAppsRepository
import com.nuvio.tv.core.apps.MenuApp
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.core.media.NowPlayingSource
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.ui.components.SidebarFade
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * Pinned apps and the app playing in the background, in the side menu. Kept in launcher files so Nuvio One's
 * files only hold short hooks into it.
 */

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LauncherEntryPoint {
    fun installedAppsRepository(): InstalledAppsRepository
}

internal fun launcherApps(context: Context): InstalledAppsRepository =
    EntryPointAccessors.fromApplication(context.applicationContext, LauncherEntryPoint::class.java).installedAppsRepository()

/** Settings → Sidebar → Now Playing. Kept on this device. */
object LauncherNowPlayingSettings {
    private const val PREFS = "launcher_now_playing"
    private const val KEY_IN_MENU = "playing_app_in_menu"
    private const val KEY_CARD = "card_on_home"
    private const val KEY_DOTS = "playing_dots"
    private const val KEY_RESUME = "resume_after_video"

    @Volatile private var loaded = false
    private val _inMenu = MutableStateFlow(true)
    private val _card = MutableStateFlow(true)
    private val _dots = MutableStateFlow(true)
    private val _resume = MutableStateFlow(false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            _inMenu.value = p.getBoolean(KEY_IN_MENU, true)
            _card.value = p.getBoolean(KEY_CARD, true)
            _dots.value = p.getBoolean(KEY_DOTS, true)
            _resume.value = p.getBoolean(KEY_RESUME, false)
            loaded = true
        }
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { loaded = false; load(context); NowPlayingControls.reload(context) }

    /** Another app playing in the background shows in the side menu. */
    fun playingAppInMenu(context: Context): StateFlow<Boolean> { load(context); return _inMenu.asStateFlow() }

    /** The Now playing card in Home's top bar. */
    fun cardOnHome(context: Context): StateFlow<Boolean> { load(context); return _card.asStateFlow() }

    /** The small dot on whatever is playing in the side menu (an app, Music or nuTube). */
    fun playingDots(context: Context): StateFlow<Boolean> { load(context); return _dots.asStateFlow() }

    /** The audio a video interrupted starts again by itself after the video (off: it waits, paused, on the card). */
    fun resumeAfterVideo(context: Context): StateFlow<Boolean> { load(context); return _resume.asStateFlow() }

    fun setResumeAfterVideo(context: Context, on: Boolean) {
        load(context); _resume.value = on; prefs(context).edit().putBoolean(KEY_RESUME, on).apply()
    }

    fun setPlayingDots(context: Context, on: Boolean) {
        load(context); _dots.value = on; prefs(context).edit().putBoolean(KEY_DOTS, on).apply()
    }

    fun setPlayingAppInMenu(context: Context, on: Boolean) {
        load(context); _inMenu.value = on; prefs(context).edit().putBoolean(KEY_IN_MENU, on).apply()
    }

    fun setCardOnHome(context: Context, on: Boolean) {
        load(context); _card.value = on; prefs(context).edit().putBoolean(KEY_CARD, on).apply()
    }
}

/** Pinned apps in the side menu's page order (Sidebar → Pages), kept in it as "app:<package>". */
object LauncherMenuOrder {
    const val APP_PREFIX = "app:"

    fun appId(packageName: String) = APP_PREFIX + packageName

    fun isApp(id: String) = id.startsWith(APP_PREFIX)

    fun packageOf(id: String) = id.removePrefix(APP_PREFIX)

    /**
     * The menu's order with the apps pinned to it ([pinned], package names) among the pages, where they were moved
     * to. An app not placed yet goes after the pages; unpinned apps are left out. Pages-only readers
     * (SideMenuPages.order) skip the app entries.
     */
    fun orderWithApps(saved: String, pinned: List<String>): List<String> {
        val out = SideMenuPages.order(saved).toMutableList()
        val tokens = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val pinnedIds = pinned.map(::appId).toSet()
        tokens.forEachIndexed { i, token ->
            if (token !in pinnedIds || token in out) return@forEachIndexed
            // Right after whatever came before it in the saved order.
            val before = tokens.take(i).lastOrNull { it in out }
            out.add(if (before == null) 0 else out.indexOf(before) + 1, token)
        }
        pinned.map(::appId).filter { it !in out }.forEach { out.add(it) }
        return out
    }
}

/** What the side menu adds: app entries, and which of Nuvio's own pages gets the playing dot. */
@Immutable
class LauncherMenu(
    private val pinned: List<String>,
    private val items: Map<String, DrawerItem>,
    private val playingApp: String?,
    /** Music or nuTube (SideMenuPages ids) while Nuvio's own audio plays or is paused there. */
    val playingPage: String?
) {
    /** The page order with pinned apps in it. */
    fun order(saved: String): List<String> = LauncherMenuOrder.orderWithApps(saved, pinned)

    /** The menu entry for a pinned app's id in [order]; null for pages (and for an app still loading). */
    fun appItem(id: String): DrawerItem? = if (LauncherMenuOrder.isApp(id)) items[LauncherMenuOrder.packageOf(id)] else null

    /** The app playing in the background when it isn't pinned: it goes after the pages. */
    val unpinnedPlaying: DrawerItem? get() = playingApp?.takeIf { it !in pinned }?.let { items[it] }
}

/** The side menu's app entries, kept up to date. */
@Composable
fun rememberLauncherMenu(): LauncherMenu {
    val context = LocalContext.current
    val repo = remember { launcherApps(context) }
    LaunchedEffect(Unit) {
        LauncherMenuActions.attach(context)
        NowPlaying.attachInApp(context)
    }
    val pinned by repo.pinned.collectAsState()
    val inMenu by remember { LauncherNowPlayingSettings.playingAppInMenu(context) }.collectAsState()
    val dots by remember { LauncherNowPlayingSettings.playingDots(context) }.collectAsState()
    val session = NowPlaying.external.collectAsState().value
    // Only while it is actually playing. Paused or stopped, the app's dot fades at once, and the app itself (unless
    // pinned) a few seconds later, so the gap between two songs doesn't make it blink out and back.
    val live = session?.takeIf { it.isPlaying }?.packageName
    val dotApp = live?.takeIf { dots }
    val liveInMenu = live?.takeIf { inMenu }
    var lingering by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(liveInMenu) {
        leaving = false
        if (liveInMenu != null) { lingering = liveInMenu; return@LaunchedEffect }
        delay(3_000)
        leaving = true
        delay(SidebarFade.MILLIS.toLong())
        lingering = null
        leaving = false
    }
    val playingApp = liveInMenu ?: lingering
    val playingLeaving = liveInMenu == null && leaving
    // Nuvio's own audio: the dot goes on Music, or on nuTube for a video carried on as audio, while it plays.
    val playingPage = when (NowPlaying.inApp.collectAsState().value?.takeIf { dots && it.isPlaying }?.source) {
        NowPlayingSource.MUSIC -> SideMenuPages.MUSIC
        NowPlayingSource.RADIO -> SideMenuPages.RADIO
        NowPlayingSource.NUTUBE -> SideMenuPages.YOUTUBE
        else -> null
    }
    val packages = remember(pinned, playingApp) { (pinned + listOfNotNull(playingApp)).distinct() }
    // Loaded again when an app is renamed (in Apps, or just for the menu), or its icon changed in Apps.
    val labels by repo.labels.collectAsState()
    val iconPicks by repo.iconPicks.collectAsState()
    val iconPack by repo.selectedIconPack.collectAsState()
    val menuNames by remember { LauncherMenuNames.names(context) }.collectAsState()
    val apps by produceState(initialValue = emptyList<Pair<MenuApp, ImageBitmap?>>(), packages, labels, iconPicks, iconPack) {
        value = packages.mapNotNull { pkg -> repo.menuApp(pkg)?.let { it to it.icon?.asImageBitmap() } }
    }
    return remember(pinned, apps, menuNames, playingApp, playingLeaving, dotApp, playingPage) {
        val items = apps.associate { (app, icon) ->
            app.packageName to DrawerItem(
                route = APP_SHORTCUT_ROUTE_PREFIX + app.packageName,
                label = menuNames[app.packageName] ?: app.label,
                appPackage = app.packageName,
                appIcon = icon,
                appIconGlyph = app.glyph,
                nowPlaying = app.packageName == dotApp,
                // The app that is only in the menu because it plays fades in, and out when it goes.
                appLeaving = if (app.packageName == playingApp && app.packageName !in pinned) playingLeaving else null
            )
        }
        LauncherMenu(pinned, items, playingApp, playingPage)
    }
}

/** Opening a menu app. */
object LauncherMenuActions {
    @SuppressLint("StaticFieldLeak") // the application context
    @Volatile private var appContext: Context? = null

    internal fun attach(context: Context) {
        appContext = context.applicationContext
    }

    /** Opens [packageName]: the app playing opens on its own player screen (its session's page). */
    fun open(packageName: String) {
        val context = appContext ?: return
        val opened = NowPlaying.open(context, packageName) { launcherApps(context).launch(packageName) }
        if (!opened) Toast.makeText(context, R.string.launcher_app_open_failed, Toast.LENGTH_SHORT).show()
    }
}

/** Sidebar → Pages: pinned apps, by name, and unpinning. */
class PinnedPages(
    val pinned: List<String>,
    private val names: Map<String, String>,
    private val repo: InstalledAppsRepository,
    private val context: Context
) {
    fun name(id: String): String = LauncherMenuOrder.packageOf(id).let { names[it] ?: it }
    fun unpin(id: String) = repo.setPinned(LauncherMenuOrder.packageOf(id), false)
    /** The app's name in the side menu only (LauncherMenuNames); null goes back to the app's name. */
    fun rename(id: String, name: String?) = LauncherMenuNames.set(context, LauncherMenuOrder.packageOf(id), name)
}

@Composable
fun rememberPinnedPages(): PinnedPages {
    val context = LocalContext.current
    val repo = remember { launcherApps(context) }
    val pinned by repo.pinned.collectAsState()
    val labels by repo.labels.collectAsState()
    val menuNames by remember { LauncherMenuNames.names(context) }.collectAsState()
    val names by produceState(initialValue = emptyMap<String, String>(), pinned, labels, menuNames) {
        value = pinned.associateWith { pkg -> menuNames[pkg] ?: repo.menuApp(pkg)?.label ?: pkg }
    }
    return remember(pinned, names) { PinnedPages(pinned, names, repo, context.applicationContext) }
}

