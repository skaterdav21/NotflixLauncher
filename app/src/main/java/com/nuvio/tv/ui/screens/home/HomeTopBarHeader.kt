@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.tv.ui.components.NUVIO_OVERLAY_HEIGHT
import com.nuvio.tv.ui.components.overlayShape
import com.nuvio.tv.ui.components.NuvioOverlayButton
import androidx.compose.ui.graphics.Shape
import android.content.Context
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.notification.LauncherNotificationListenerService
import com.nuvio.tv.livetv.home.LiveTvHomeDrawer
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.datePattern
import com.nuvio.tv.ui.util.tryRequestFocus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Up from a Home hero that covers the top bar. Grid's carousel takes the focus and spans the bar's
 * height, so a plain Up found the profile button and Right from there went back into the hero: the gear
 * could not be reached by remote (Dec 13). Modern's hero takes no focus, so Up already lands here.
 */
object HomeTopBarFocus {
    internal val requester = FocusRequester()
    internal var attached by mutableStateOf(false)
    /** Where Down from the bar goes when the layout's hero sits under it (set by [downFromHomeTopBar]). */
    internal var below by mutableStateOf<FocusRequester?>(null)

    /** Down from the bar: the Live TV row if it was left open, the full-screen hero, or [below]. */
    internal fun leaveDownward(): Boolean =
        LiveTvHomeDrawer.focusIfOpen() || HeroLanding.focusHero() || below?.tryRequestFocus() == true
}

/**
 * Grid's posters scroll up under the top bar, and the bar was drawn over them (Dec 13). While the page is
 * scrolled away from its top the bar fades out; it comes back at the top, or as soon as it has the focus.
 */
object HomeTopBarScroll {
    internal var contentScrolled by mutableStateOf(false)
}

/** Called by a Home layout whose content scrolls under the top bar. */
@Composable
fun ReportHomeContentScrolled(scrolled: Boolean) {
    androidx.compose.runtime.SideEffect { HomeTopBarScroll.contentScrolled = scrolled }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { HomeTopBarScroll.contentScrolled = false } }
}

/**
 * For a hero that the bar is drawn over (Classic, Grid): Down from the bar goes to it. Without this Down did nothing
 * there, because the hero starts above the bar's bottom edge, so it isn't "below" the bar (Dec 21 report).
 */
fun Modifier.downFromHomeTopBar(): Modifier = composed {
    val target = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(target) {
        HomeTopBarFocus.below = target
        onDispose { if (HomeTopBarFocus.below === target) HomeTopBarFocus.below = null }
    }
    focusRequester(target)
}

/** For the hero: Up goes into the top bar while it is on screen (none in the mobile view). */
fun Modifier.upToHomeTopBar(): Modifier = focusProperties {
    if (HomeTopBarFocus.attached) up = HomeTopBarFocus.requester
}

@Composable
fun HomeTopBarHeader(
    onNotificationsClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Nuvio One's Downloads button: shown first in the bar when set; [downloadsFocusRequester] is its focus target. */
    onDownloadsClick: (() -> Unit)? = null,
    downloadsFocusRequester: FocusRequester? = null,
    /** Notflix Launcher: Up from the Notflix billboard lands on Notifications through this. */
    entryFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val notifications by LauncherNotificationListenerService.notifications.collectAsStateWithLifecycle()
    val notificationCount = notifications.size

    // Only real HDMI/CEC inputs get a button; boxes without any (e.g. a Shield) show none.
    val tvInputs = remember { loadPassthroughInputs(context) }
    val openTvInputs = rememberTvInputsOpener(tvInputs)

    androidx.compose.runtime.DisposableEffect(Unit) {
        HomeTopBarFocus.attached = true
        onDispose { HomeTopBarFocus.attached = false }
    }
    val touch = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    var barFocused by remember { mutableStateOf(false) }
    val barAlpha by androidx.compose.animation.core.animateFloatAsState(
        if (HomeTopBarScroll.contentScrolled && !barFocused) 0f else 1f, label = "topBarAlpha"
    )
    Row(
        modifier = modifier
            .padding(end = com.nuvio.tv.mobile.mobileHomeRowPadding(BAR_END), top = 28.dp) // Phone edge
            .graphicsLayer {
                alpha = barAlpha
                if (touch && barAlpha == 0f) translationY = -2f * (size.height + 28.dp.toPx()) // Out of a finger's reach too
            }
            .onFocusChanged { barFocused = it.hasFocus }
            .focusRequester(HomeTopBarFocus.requester)
            .onKeyEvent { event -> // after the buttons' own keys (Now Playing's Down switches cards)
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && HomeTopBarFocus.leaveDownward()
            }
            .focusGroup(), // entered from the hero: focus goes to the bar's first button
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Downloads Button
        if (onDownloadsClick != null) {
            NuvioOverlayButton(
                onDownloadsClick,
                if (downloadsFocusRequester != null) Modifier.focusRequester(downloadsFocusRequester) else Modifier
            ) { BarIcon(Icons.Default.Download, stringResource(R.string.vod_downloads_title)) }
        }

        val hidden = rememberHiddenClockSpots()
        val profileAsSettings = LauncherClockVisibility.Spot.PROFILE_AS_SETTINGS !in hidden
        val shown = rememberHomeTopBarOrder().filter { it.hiddenBy !in hidden && (it != HomeTopBarItem.PROFILE || !profileAsSettings) }
        // The ones showing nothing now (nothing playing, no VPN, no weather yet): the gap is measured to the piece before them.
        val empty = remember { androidx.compose.runtime.mutableStateMapOf<HomeTopBarItem, Boolean>() }
        shown.forEachIndexed { i, item ->
            androidx.compose.runtime.key(item) {
                val before = shown.take(i).lastOrNull { empty[it] != true }
                Box(Modifier.gapBeforeUnlessEmpty(barGap(before, item)).onSizeChanged { empty[item] = it.width == 0 }) {
                    when (item) {
                        // What Spotify (or any other app) is playing, and your teams' score (HomeSportsCard).
                        HomeTopBarItem.NOW_PLAYING -> HomeTopBarPlayingSlot()
                        HomeTopBarItem.VPN -> HomeVpnChip()
                        HomeTopBarItem.TV_INPUTS -> { // TV Inputs Button
                            if (tvInputs.isNotEmpty()) {
                                NuvioOverlayButton(openTvInputs) { BarIcon(Icons.Default.Tv, stringResource(R.string.profile_tv_inputs_label)) }
                            }
                        }
                        HomeTopBarItem.NOTIFICATIONS -> { // Notifications Button (switched off, the notifications live in the gear panel: Settings > Launcher)
                            NuvioOverlayButton(
                                onNotificationsClick,
                                if (entryFocusRequester != null) Modifier.focusRequester(entryFocusRequester) else Modifier
                            ) {
                                Row(
                                    modifier = Modifier
                                        .wrapContentWidth()
                                        .fillMaxHeight()
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    BarIcon(Icons.Default.Notifications, stringResource(R.string.top_bar_notifications))
                                    if (notificationCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                                .clip(CircleShape)
                                                .background(NuvioTheme.colors.Secondary)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (notificationCount > 99) "99+" else notificationCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp,
                                                    lineHeight = 11.sp
                                                ),
                                                color = NuvioTheme.colors.OnSecondary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        // The profile, apart from the settings button: goes to the profile picker.
                        HomeTopBarItem.PROFILE -> LocalHomeProfile.current?.let { profile ->
                            BarRoundButton(profile.name, CircleShape, profile.onSwitch) {
                                ProfileAvatarCircle(profile.name, profile.colorHex, size = 36.dp, avatarImageUrl = profile.avatarImageUrl, imageCrossfade = false)
                            }
                        }
                        HomeTopBarItem.SETTINGS -> { // Settings Button: the profile's picture, or a gear with only one profile or the two apart. Opens the gear panel.
                            val profile = LocalHomeProfile.current.takeIf { profileAsSettings }
                            val settingsLabel = stringResource(R.string.top_bar_settings)
                            val settingsShape = if (profile != null) CircleShape else overlayShape()
                            Box {
                                BarRoundButton(settingsLabel, settingsShape, onSettingsClick) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (profile != null) {
                                            ProfileAvatarCircle(
                                                name = profile.name,
                                                colorHex = profile.colorHex,
                                                size = 36.dp,
                                                avatarImageUrl = profile.avatarImageUrl,
                                                imageCrossfade = false
                                            )
                                        } else {
                                            BarIcon(Icons.Default.Settings, null)
                                        }
                                    }
                                }
                                // With the bell hidden the notifications live in the gear panel: a dot on the button's edge says some are waiting there.
                                if (notificationCount > 0 && LauncherClockVisibility.Spot.NOTIFICATIONS_BUTTON in hidden) {
                                    Box(
                                        modifier = Modifier
                                            .zIndex(1f)
                                            .align(Alignment.BottomEnd)
                                            .offset(1.dp, 1.dp)
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(NuvioTheme.colors.Secondary)
                                    )
                                }
                            }
                        }
                        HomeTopBarItem.CLOCK -> HomeTopBarClock()
                        HomeTopBarItem.WEATHER -> HomeTopBarWeather()
                    }
                }
            }
        }

        // Ambient Mode shows the weather this bar fetches, so it keeps fetching for it when Home's own is off.
        if (HomeTopBarItem.WEATHER in shown || LauncherClockVisibility.Spot.AMBIENT_WEATHER !in hidden) HomeWeatherRefresher()
    }
}

/** The settings button and the profile's own. */
@Composable
private fun BarRoundButton(label: String, shape: Shape, onClick: () -> Unit, content: @Composable () -> Unit) =
    NuvioOverlayButton(onClick, Modifier.width(NUVIO_OVERLAY_HEIGHT).semantics { contentDescription = label }, shape, bold = true, content = content)

@Composable
private fun BarIcon(icon: ImageVector, label: String?) =
    Icon(icon, contentDescription = label, tint = NuvioTheme.skin.overlayInk, modifier = Modifier.size(18.dp))

internal val BAR_GAP = 14.dp
/** Ends the bar in line with the fourth Continue Watching card at the stock card size. */
private val BAR_END = 34.dp
/** Beside the clock or the weather, which have no button around them: the same on either side of a button. */
private val TEXT_GAP = 8.dp

/** The gap between two neighbours in the bar. */
internal fun barGap(before: HomeTopBarItem?, item: HomeTopBarItem) = if (before?.isText == true || item.isText) TEXT_GAP else BAR_GAP

/** The gap before an item in the bar; none for one that shows nothing now, so it leaves no hole wherever it is in the order. */
private fun Modifier.gapBeforeUnlessEmpty(gap: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val item = measurable.measure(constraints)
    val before = if (item.width == 0) 0 else gap.roundToPx()
    layout(item.width + before, item.height) { item.placeRelative(before, 0) }
}

/** The time, to the right of Settings. Follows the TV's 12/24-hour setting and updates on the minute. */
/** The screensaver's clock, top right and kept small (Google TV's style): the time, then the date and weather on one line. */
@Composable
internal fun ScreensaverClock(modifier: Modifier = Modifier) {
    val hidden = rememberHiddenClockSpots()
    val showClock = LauncherClockVisibility.Spot.AMBIENT_CLOCK !in hidden
    val showWeather = LauncherClockVisibility.Spot.AMBIENT_WEATHER !in hidden
    if (!showClock && !showWeather) return
    val context = LocalContext.current
    val clockMode by LauncherClockFormat.mode.collectAsState()
    val time by produceState(initialValue = formatClock(context), clockMode) {
        while (true) {
            value = formatClock(context)
            val now = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000L - now % 60_000L)
        }
    }
    val date = remember(time) { java.text.SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(java.util.Date()) }
    val shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)
    val line = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, shadow = shadow)
    val dim = Color.White.copy(alpha = 0.8f)
    // The AM/PM is its own smaller text, centred on the digits (as a span on the light face it went missing). The date
    // and weather sit centred under the time, split by a faint line as in the gear panel.
    val marker = remember(time) {
        java.text.DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings.firstOrNull { it.isNotBlank() && time.contains(it) }
    }
    val digits = marker?.let { time.replace(it, "").trim() } ?: time
    val markerFirst = marker != null && time.trimStart().startsWith(marker)
    androidx.compose.foundation.layout.Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (showClock) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val amPm: @Composable () -> Unit = {
                if (marker != null) Text(marker, color = Color.White, maxLines = 1, style = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, shadow = shadow))
            }
            if (markerFirst) amPm()
            Text(
                digits, color = Color.White, maxLines = 1,
                style = androidx.compose.ui.text.TextStyle(fontFamily = ClockFamily, fontWeight = FontWeight.Light, fontSize = 44.sp, lineHeight = 44.sp, shadow = shadow)
            )
            if (!markerFirst) amPm()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showClock) Text(date, color = dim, style = line)
            (if (showWeather) HomeWeather.now.collectAsState().value else null)?.let { weather ->
                if (showClock) Box(Modifier.width(1.dp).height(14.dp).background(Color.White.copy(alpha = 0.35f)))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(weather.icon, contentDescription = null, tint = dim, modifier = Modifier.size(16.dp))
                    Text("${weather.degrees}°", color = dim, style = line)
                }
            }
        }
    }
}

@Composable
internal fun HomeTopBarClock() {
    val context = LocalContext.current
    val clockMode by LauncherClockFormat.mode.collectAsState()
    val time by produceState(initialValue = formatClock(context), clockMode) {
        while (true) {
            value = formatClock(context)
            val now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L + 50L)
        }
    }
    Text(
        text = withSmallAmPm(time),
        style = topBarTextStyle().copy(
            fontFamily = ClockFamily,
            fontWeight = FontWeight.Light,
            fontSize = 20.sp,
            lineHeight = 20.sp,
            letterSpacing = (-0.02).em
        ),
        color = NuvioTheme.skin.overlayInk,
        maxLines = 1
    )
}

/** Inter's variable font at a light weight for the clock (the app's InterFamily stops at Normal). */
private val ClockFamily = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(R.font.inter_variable, FontWeight.Light)
)

/**
 * The AM/PM marker at half size, and raised so it sits centred on the digits rather than on their baseline. Works
 * wherever the locale puts it (before or after the time) and does nothing on a 24-hour clock. The space between them
 * is narrowed too.
 */
private fun withSmallAmPm(time: String): androidx.compose.ui.text.AnnotatedString {
    val markers = java.text.DateFormatSymbols.getInstance(Locale.getDefault()).amPmStrings
    val marker = markers.firstOrNull { it.isNotBlank() && time.contains(it) }
        ?: return androidx.compose.ui.text.AnnotatedString(time)
    val start = time.indexOf(marker)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(time)
        addStyle(
            androidx.compose.ui.text.SpanStyle(
                fontSize = 0.5.em,
                letterSpacing = 0.02.em,
                // Android scales this by the clock's full-size ascent (Inter ~0.97 em), not the half-size marker's:
                // 0.19 raises it ~0.18 em, which centres its capitals (0.36 em at half size) on the digits (0.73 em).
                baselineShift = androidx.compose.ui.text.style.BaselineShift(0.19f)
            ),
            start,
            start + marker.length
        )
        val space = if (start > 0) start - 1 else marker.length
        if (time.getOrNull(space)?.let { it.isWhitespace() || Character.isSpaceChar(it) } == true) {
            addStyle(androidx.compose.ui.text.SpanStyle(fontSize = 0.6.em), space, space + 1)
        }
    }
}

/**
 * The clock and weather's text: Inter at a light weight (already in the app, like beacon's Manrope), with a soft dark
 * shadow so it reads on bright artwork without a box behind it.
 */
@Composable
internal fun topBarTextStyle() = MaterialTheme.typography.titleMedium.copy(
    fontFamily = com.nuvio.tv.ui.theme.InterFamily,
    fontWeight = FontWeight.Normal,
    // Dark and tight enough to read on white artwork.
    shadow = androidx.compose.ui.graphics.Shadow(
        color = Color.Black.copy(alpha = 0.9f),
        offset = androidx.compose.ui.geometry.Offset(0f, 2f),
        blurRadius = 6f
    )
)

/** 12 or 24-hour for the launcher's clocks (Home, the gear panel, the screensaver): the TV's setting unless changed. */
internal object LauncherClockFormat {
    enum class Mode { AUTO, H12, H24 }
    private const val PREFS = "launcher_clock"
    private val _mode = kotlinx.coroutines.flow.MutableStateFlow<Mode?>(null)
    val mode: kotlinx.coroutines.flow.StateFlow<Mode?> = _mode

    fun get(context: Context): Mode = _mode.value ?: runCatching {
        Mode.valueOf(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", null) ?: "AUTO")
    }.getOrDefault(Mode.AUTO).also { _mode.value = it }

    fun set(context: Context, mode: Mode) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", mode.name).apply()
        _mode.value = mode
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { _mode.value = null; get(context) }

    fun is24(context: Context): Boolean = when (get(context)) {
        Mode.AUTO -> DateFormat.is24HourFormat(context)
        Mode.H12 -> false
        Mode.H24 -> true
    }
}

private fun formatClock(context: Context): String {
    val pattern = DateFormat.getBestDateTimePattern(
        Locale.getDefault(),
        if (LauncherClockFormat.is24(context)) "Hm" else "hmm"
    )
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
}
