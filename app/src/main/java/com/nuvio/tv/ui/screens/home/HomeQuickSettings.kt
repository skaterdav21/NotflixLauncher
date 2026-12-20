@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Home gear panel's main page, laid out like Google TV's quick settings: the date and time with an "All settings"
 * button on top, then tiles two to a line. Each tile opens the matching Android settings page (the same pages
 * Google TV's own tiles lead to) or one of the launcher's own pages (Apps, Nuvio settings).
 */
@Composable
internal fun HomeQuickSettingsPanel(
    firstFocus: FocusRequester,
    onOpenApps: () -> Unit,
    onOpenNuvioSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ambient = com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController.current
    // Some TVs answer a page they don't have with Android's "Can't find an app" box (Shield), or with the main
    // Settings page itself: treat either as not there unless the main page is what's wanted, and try the next way.
    val mainSettings = remember { context.packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.name }
    fun start(intent: Intent, mainIsFine: Boolean = false): Boolean = try {
        val target = context.packageManager.resolveActivity(intent, 0)?.activityInfo
        // Google TV's stand-ins (frameworkpackagestubs) answer some actions on boxes without that page (Shield's
        // Accessibility) and close at once, so they count as no page.
        if (target != null && (target.name.endsWith("ResolverActivity") || target.packageName == STUB_PACKAGE ||
                target.name in PagesThatDontOpen.names || (!mainIsFine && target.name == mainSettings))) false
        else { context.startActivity(intent); PagesThatDontOpen.last = target?.name; onDismiss(); true }
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    // A page can be listed and still not open: Shield lists Display & Sound (the Sound page) but the TV's Settings app
    // hasn't got it and crashes, so the tile did nothing. Opening a page pauses Nuvio; if Nuvio never pauses, or is
    // back within a moment, the page didn't stay: try the next way.
    val activity = remember(context) {
        generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstNotNullOfOrNull { it as? androidx.activity.ComponentActivity }
    }
    fun startFirstThatStays(attempts: List<() -> Boolean>, from: Int = 0) {
        var i = from
        while (i < attempts.size && !attempts[i]()) i++
        if (i >= attempts.lastIndex || activity == null) return
        val page = PagesThatDontOpen.last
        activity.lifecycleScope.launch {
            val state = activity.lifecycle.currentStateFlow
            val resumed = androidx.lifecycle.Lifecycle.State.RESUMED
            val left = kotlinx.coroutines.withTimeoutOrNull(1_000) { state.first { !it.isAtLeast(resumed) } } != null
            // Within a second: no one opens a page and backs out that fast. At 1.5 s, a quick Back counted as a failed page.
            val bounced = left && kotlinx.coroutines.withTimeoutOrNull(1_000) { state.first { it.isAtLeast(resumed) } } != null
            if (left && !bounced) {
                // It stayed open: it works on this TV, whatever a later check makes of it.
                page?.let { PagesThatDontOpen.opened += it }
                return@launch
            }
            // A page that has opened before isn't skipped, nor followed by the next way to it: a later check could
            // be fooled (a quick Back, Google TV not pausing Nuvio in time), and every tile then fell back to the main
            // Settings page until the app restarted. Nor is the main Settings page, every tile's last resort.
            if (page != null && (page in PagesThatDontOpen.opened || page == mainSettings)) return@launch
            // Skipped from now on (this run of the app), so the next ways to it aren't tried and failed too.
            page?.let { PagesThatDontOpen.names += it }
            startFirstThatStays(attempts, i + 1)
        }
    }

    // Android TV has no public page for some of these, and boxes name theirs differently (Shield's "Remotes &
    // accessories", Fire TV's "Controllers & Bluetooth"). Each tile tries, in order: its own page in the TV's
    // Settings app found by [pageNames] (when [namedFirst]), the standard page (TV Settings first, so Sound and
    // Display don't pop up a chooser), its page by name, and last the main Settings page, so it always leads somewhere.
    fun openSystem(action: String, pageNames: List<String> = emptyList(), namedFirst: Boolean = false, tvAction: String? = null) {
        // Android TV's own action for the page, tried first where a TV answers it (a TCL's Sound Mode and Sound
        // Customization panel, which the generic action doesn't reach); a TV without it falls through to the rest.
        val tv = tvAction?.let { a -> listOf<() -> Boolean>({ start(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) }.orEmpty()
        val named = { settingsPageByName(context, pageNames)?.let { start(it) } == true }
        val standard = listOf(TV_SETTINGS_PACKAGE, null).map { pkg ->
            { start(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { if (pkg != null) it.setPackage(pkg) }) }
        }
        val main = listOf(TV_SETTINGS_PACKAGE, null).map { pkg ->
            { start(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).also { if (pkg != null) it.setPackage(pkg) }, mainIsFine = true) }
        }
        val attempts = tv + if (namedFirst) listOf(named) + standard + main else standard + listOf(named) + main
        startFirstThatStays(attempts)
    }

    // The clock moves on while the panel is open.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    // Home's weather switch (Settings → Launcher) covers the weather here too.
    val showWeather = LauncherClockVisibility.Spot.HOME_WEATHER !in rememberHiddenClockSpots()
    val timeText = remember(now) { formatQuickSettingsTime(context, now) }
    val dateText = remember(now) { SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)) }
    val audioOutput = remember(now) { activeAudioOutputName(context) }
    val googleHomePanel = remember { googleHomePanelIntent(context) }
    val audioOutputPicker = remember { audioOutputPickerIntent(context) }

    // Scrolls once the notifications below the tiles outgrow the panel; focus carries the scroll.
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // The weather to the right of the date (the same reading as under Home's clock).
                // A thin divider and the weather in the clock's white keep it a separate item from the date.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(dateText, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextSecondary)
                    if (showWeather && HomeWeather.now.collectAsState().value != null) {
                        Box(Modifier.width(1.dp).height(16.dp).background(NuvioTheme.colors.TextSecondary.copy(alpha = 0.35f)))
                    }
                    if (showWeather) HomeWeatherInline()
                }
                Text(timeText, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary)
            }
            // "All settings" shows only while the gear has the highlight, as on Google TV.
            var gearFocused by remember { mutableStateOf(false) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                QuickSettingsAllButton(
                    modifier = Modifier.onFocusChanged { gearFocused = it.hasFocus },
                    onClick = { openSystem(Settings.ACTION_SETTINGS) }
                )
                Text(
                    stringResource(R.string.quick_settings_all_settings),
                    style = MaterialTheme.typography.labelSmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    modifier = Modifier.alpha(if (gearFocused) 1f else 0f)
                )
            }
        }
        val tiles = listOf(
            QuickTile(Icons.Default.Apps, stringResource(R.string.apps_title), null, onClick = onOpenApps),
            QuickTile(Icons.Default.Home, stringResource(R.string.home_drawer_nuvio_settings), null) {
                // Opens Settings on its Launcher section.
                com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value = com.nuvio.tv.ui.screens.settings.SettingsCategory.DEFAULT_LAUNCHER
                onDismiss(); onOpenNuvioSettings()
            },
            QuickTile(Icons.Default.VideoLibrary, stringResource(R.string.quick_settings_library), null) {
                onDismiss(); onOpenLibrary()
            },
            // Starts Nuvio's own screensaver (the artwork one); with it switched off, opens its settings instead.
            QuickTile(Icons.Default.Wallpaper, stringResource(R.string.quick_settings_screensaver), null, art = true) {
                val saver = ambient
                onDismiss()
                if (saver != null && saver.enabled) saver.show() else {
                    com.nuvio.tv.launcher.SettingsCategoryLaunch.pending.value = com.nuvio.tv.ui.screens.settings.SettingsCategory.APPEARANCE
                    onOpenNuvioSettings()
                }
            },
            QuickTile(Icons.Default.SettingsEthernet, stringResource(R.string.quick_settings_network), null) { openSystem(Settings.ACTION_WIFI_SETTINGS) },
            QuickTile(Icons.Default.Bluetooth, stringResource(R.string.quick_settings_bluetooth), null) { openSystem(Settings.ACTION_BLUETOOTH_SETTINGS, BLUETOOTH_PAGES) },
            QuickTile(Icons.Default.Tv, stringResource(R.string.quick_settings_display), null) { openSystem(Settings.ACTION_DISPLAY_SETTINGS, DISPLAY_PAGES) },
            // The TV's own output picker (speakers, HDMI, Bluetooth headphones) where it has one, else Display & Sound.
            QuickTile(Icons.Default.VolumeUp, stringResource(R.string.quick_settings_audio_output), audioOutput) {
                // Shield answers the standard Sound page with nothing at all, so its own page comes first.
                if (audioOutputPicker?.let { start(it) } != true) openSystem(Settings.ACTION_SOUND_SETTINGS, SOUND_PAGES, namedFirst = true, tvAction = TV_SOUND_ACTION)
            },
            QuickTile(Icons.Default.Accessibility, stringResource(R.string.quick_settings_accessibility), null) { openSystem(Settings.ACTION_ACCESSIBILITY_SETTINGS, ACCESSIBILITY_PAGES) },
            // Google TV's own Google Home panel (smart home devices), where the TV has one; as Projectivy does.
            googleHomePanel?.let { panel ->
                QuickTile(Icons.Default.Lightbulb, stringResource(R.string.quick_settings_google_home), null) {
                    runCatching { context.startActivity(panel) }
                    onDismiss()
                }
            },
        ).filterNotNull()
        tiles.chunked(2).forEachIndexed { rowIndex, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { colIndex, tile ->
                    QuickSettingsTile(
                        tile,
                        Modifier.weight(1f).then(if (rowIndex == 0 && colIndex == 0) Modifier.focusRequester(firstFocus) else Modifier)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (LauncherClockVisibility.Spot.NOTIFICATIONS_BUTTON in rememberHiddenClockSpots()) QuickSettingsNotifications(firstFocus, onDismissPanel = onDismiss)
    }
}

private const val TV_SETTINGS_PACKAGE = "com.android.tv.settings"
private const val TV_SOUND_ACTION = "com.android.tv.action.VIEW_SOUND_SETTINGS"

// Settings apps to look in for a page by name, besides whichever answers the main Settings page.
private val SETTINGS_PACKAGES = listOf(TV_SETTINGS_PACKAGE, "com.amazon.tv.settings.v2", "com.amazon.tv.settings")
// Page names, best first: Shield and Android TV's "Remotes & accessories", Fire TV's "Controllers & Bluetooth".
private val BLUETOOTH_PAGES = listOf("Accessories", "ConnectedDevices", "BluetoothSettings", "Bluetooth", "Controllers", "Remotes")
// Shield has no Display page of its own: Display & Sound (DisplaySoundActivity) is it.
private val DISPLAY_PAGES = listOf("DisplaySound", "DisplaySettings", "Display")
private val ACCESSIBILITY_PAGES = listOf("AccessibilitySettings", "Accessibility")
private const val STUB_PACKAGE = "com.google.android.tv.frameworkpackagestubs"
private val SOUND_PAGES = listOf("DisplaySound", "SoundSettings", "SoundActivity", "AudioSettings", "Sound", "Audio")
// Pages that need something passed in, or are a pop-up step rather than a menu.
private val NOT_A_MENU = listOf("Pair", "Dialog", "Request", "Receiver", "Confirm", "Add", "Rename", "Unpair", "Picker")

/** Settings pages that were listed but didn't stay open when started (see startFirstThatStays). */
private object PagesThatDontOpen {
    val names = mutableSetOf<String>()
    /** Pages seen to open and stay on this TV: never skipped. */
    val opened = mutableSetOf<String>()
    var last: String? = null
}

/** The TV Settings app's page whose name has one of [names] (the first name that matches wins), or null. */
private fun settingsPageByName(context: Context, names: List<String>): Intent? = runCatching {
    if (names.isEmpty()) return@runCatching null
    val pm = context.packageManager
    val main = pm.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName
    val pages = (listOfNotNull(main) + SETTINGS_PACKAGES).distinct().flatMap { pkg ->
        runCatching { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities?.toList() }.getOrNull().orEmpty()
    }.filter { page ->
        val name = page.name.substringAfterLast('.')
        page.exported && page.permission == null && NOT_A_MENU.none { name.contains(it, ignoreCase = true) }
    }
    names.firstNotNullOfOrNull { wanted -> pages.firstOrNull { it.name.substringAfterLast('.').contains(wanted, ignoreCase = true) } }
        ?.let { Intent().setClassName(it.packageName, it.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}.getOrNull()

private class QuickTile(val icon: ImageVector, val label: String, val value: String?, val art: Boolean = false, val onClick: () -> Unit)

/** Google TV's Quick Settings look: rounded frosted tiles that turn white with dark text when focused. */
@Composable
private fun QuickSettingsTile(tile: QuickTile, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Card(
        onClick = tile.onClick,
        modifier = modifier,
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.10f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF0E2433)
        ),
        border = CardDefaults.border(focusedBorder = Border.None),
        scale = CardDefaults.scale(focusedScale = 1.03f)
    ) {
        // Every tile the same height, with room for a label on two lines (or a label and its value).
        Box(Modifier.fillMaxWidth().height(60.dp)) {
            if (tile.art) ScreensaverTileArt(Modifier.matchParentSize())
            Row(
                Modifier.matchParentSize().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(tile.icon, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    // One line: the padding is set so the longest label ("Launcher Settings") fits the 440dp panel's tiles.
                    Text(tile.label, style = MaterialTheme.typography.titleSmall, color = LocalContentColor.current, maxLines = 1, softWrap = false)
                    tile.value?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The Screensaver tile's picture, as on Google TV: soft hills rising behind the label and a moon to the right of it, both faded so they read as background. */
@Composable
private fun ScreensaverTileArt(modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(Color.White.copy(alpha = 0.18f), radius = h * 0.15f, center = androidx.compose.ui.geometry.Offset(w * 0.80f, h * 0.36f))
        fun hills(top: Float, phase: Float, color: Color) {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * top)
                val steps = 24
                for (i in 0..steps) {
                    val x = w * i / steps
                    val y = h * top + h * 0.07f * kotlin.math.sin((i.toFloat() / steps) * 6.28f * 1.5f + phase)
                    lineTo(x, y)
                }
                lineTo(w, h)
                close()
            }
            drawPath(path, color)
        }
        hills(0.55f, 0f, Color(0xFF6FB6E0).copy(alpha = 0.08f))
        hills(0.70f, 2f, Color(0xFF9AD0F0).copy(alpha = 0.10f))
    }
}

@Composable
private fun QuickSettingsAllButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = CardDefaults.shape(CircleShape),
        colors = CardDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.10f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF0E2433)
        ),
        border = CardDefaults.border(focusedBorder = Border.None),
        scale = CardDefaults.scale(focusedScale = 1.05f)
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.Settings,
                contentDescription = stringResource(R.string.quick_settings_all_settings),
                tint = LocalContentColor.current,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

private fun formatQuickSettingsTime(context: Context, millis: Long): String {
    val pattern = if (LauncherClockFormat.is24(context)) "HH:mm" else "h:mm a"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

/** Android TV's audio output picker (TV system UI, Android 12+), or null where the TV doesn't have it. */
private fun audioOutputPickerIntent(context: Context): Intent? = runCatching {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return@runCatching null
    Intent().setClassName("com.android.systemui", "com.android.systemui.media.dialog.tv.TvMediaOutputDialogActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .takeIf { context.packageManager.resolveActivity(it, 0) != null }
}.getOrNull()

/** Google TV's Google Home panel, or null where the TV doesn't have it. */
private fun googleHomePanelIntent(context: Context): Intent? = runCatching {
    Intent().setClassName("com.google.android.apps.tv.dreamx", "com.google.android.libraries.tv.smarthome.core.SmartHomeMainActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .takeIf { context.packageManager.resolveActivity(it, 0) != null }
}.getOrNull()

/** What the sound is going to now ("HDMI", a Bluetooth speaker's name…), or null for the TV's own speakers. */
internal fun activeAudioOutputName(context: Context): String? = runCatching {
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
    val external = devices.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            it.type == AudioDeviceInfo.TYPE_HDMI_ARC || it.type == AudioDeviceInfo.TYPE_HDMI_EARC ||
            it.type == AudioDeviceInfo.TYPE_HDMI
    }
    external?.productName?.toString()?.takeIf { it.isNotBlank() }
}.getOrNull()
