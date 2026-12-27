package com.nuvio.tv.livetv.ui

import androidx.compose.material.icons.filled.GridView
import com.nuvio.tv.ui.components.NuvioRoundButton
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay

/**
 * The guide's ⚙: the same panel as the play bar's, with the switches for how the top of
 * the guide looks. Sits at the top right so you can see the guide change as you flip them.
 */
@Composable
internal fun GuideGearPanel(
    settings: LiveTvSettings,
    onChange: ((LiveTvSettings) -> LiveTvSettings) -> Unit,
    filtersActive: Boolean,
    onFilters: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    BackHandler { onDismiss() }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }

    @Composable
    fun toggle(modifier: Modifier, title: String, note: String?, on: Boolean, action: () -> Unit) {
        GearRow(modifier, onClick = action) { focused ->
            Column(Modifier.weight(1f)) {
                LiveText(title, size = LiveType.Body, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                note?.let { LiveText(it, size = LiveType.Tiny, color = gearText(focused, dim = true), maxLines = 1) }
            }
            Switch(on, focused)
        }
    }

    // On a phone a tap beside the panel closes it. Its back is solid: the guide showed through its text.
    Box(Modifier.fillMaxSize().mobileTap(onDismiss, onLongPress = {})) {
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(start = mobileDp(0.dp, 12.dp), end = mobileDp(36.dp, 12.dp), top = 24.dp)
                .mobileTap({}, onLongPress = {})
                .width(470.dp)
                // The highlight never leaves the panel: an arrow with nowhere to go inside it
                // stays put, and isn't passed on (Left used to fall through and open Nuvio's menu).
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .onKeyEvent { e ->
                    val dir = when (e.key) {
                        Key.DirectionLeft -> FocusDirection.Left
                        Key.DirectionRight -> FocusDirection.Right
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionDown -> FocusDirection.Down
                        else -> return@onKeyEvent false
                    }
                    // Move the highlight ourselves, then keep the arrow either way.
                    if (e.type == KeyEventType.KeyDown) focusManager.moveFocus(dir)
                    true
                }
                .background(NuvioTheme.colors.BackgroundElevated, RoundedCornerShape(20.dp))
                .glass(glassColor("darker"), RoundedCornerShape(20.dp))
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                LiveText(stringResource(R.string.iptv_guide_gear_guide_display), size = LiveType.Body, weight = FontWeight.Bold, modifier = Modifier.spokenHeading().weight(1f))
                LiveText(stringResource(R.string.iptv_guide_gear_the_guide_changes_as_you_go), size = LiveType.Small, color = LiveLook.OnImage.copy(alpha = 0.55f))
            }
            Spacer(Modifier.height(6.dp))
            val hidden = BarPart.parse(settings.guideInfoHidden)
            fun flip(key: String) = onChange {
                val cur = BarPart.parse(it.guideInfoHidden)
                it.copy(guideInfoHidden = BarPart.join(if (key in cur) cur - key else cur + key))
            }
            @Composable
            fun part(modifier: Modifier, key: String, title: String, note: String? = null) =
                toggle(modifier, title, note, key !in hidden) { flip(key) }
            @Composable
            fun heading(text: String) = LiveText(
                text.uppercase(), size = LiveType.Tiny, weight = FontWeight.Bold, color = LiveLook.OnImage.copy(alpha = 0.5f),
                modifier = Modifier.spokenHeading().padding(start = 10.dp, top = 8.dp, bottom = 2.dp)
            )
            // The options scroll inside 360dp; a row cut at the bottom edge looked misaligned (Dec 13), so the
            // content fades out there while more of it is below.
            val optionsScroll = rememberScrollState()
            Column(
                Modifier.heightIn(max = mobileDp(360.dp, 520.dp))
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (optionsScroll.canScrollForward) {
                            val fade = 36.dp.toPx()
                            drawRect(
                                Brush.verticalGradient(listOf(Color.Transparent, LiveLook.Shade), startY = size.height - fade, endY = size.height),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstOut
                            )
                        }
                    }
                    .verticalScroll(optionsScroll)
            ) {
                heading(stringResource(R.string.iptv_guide_gear_info_panel))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    toggle(Modifier.weight(1f).focusRequester(first), stringResource(R.string.iptv_guide_gear_show_info_panel), stringResource(R.string.iptv_guide_gear_show_info_panel_hint), settings.showProgramDetails) {
                        onChange { it.copy(showProgramDetails = !it.showProgramDetails) }
                    }
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_poster), stringResource(R.string.iptv_guide_gear_poster_hint), settings.showPosters) {
                        onChange { it.copy(showPosters = !it.showPosters) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    part(Modifier.weight(1f), GuideInfoPart.CHANNEL, stringResource(R.string.iptv_guide_gear_channel_name_logo))
                    part(Modifier.weight(1f), GuideInfoPart.TAGS, stringResource(R.string.iptv_guide_gear_tags), stringResource(R.string.iptv_guide_gear_tags_hint))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    part(Modifier.weight(1f), GuideInfoPart.TITLE, stringResource(R.string.iptv_guide_gear_show_title))
                    part(Modifier.weight(1f), GuideInfoPart.TIME, stringResource(R.string.iptv_guide_gear_start_end_time))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    part(Modifier.weight(1f), GuideInfoPart.LEFT, stringResource(R.string.iptv_guide_gear_time_left))
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_episode_number), null, settings.showEpisodeNumbers) {
                        onChange { it.copy(showEpisodeNumbers = !it.showEpisodeNumbers) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    part(Modifier.weight(1f), GuideInfoPart.CATEGORY, stringResource(R.string.iptv_guide_gear_category))
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_playlist_name), null, settings.showPlaylistInInfo) {
                        onChange { it.copy(showPlaylistInInfo = !it.showPlaylistInInfo) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    part(Modifier.weight(1f), GuideInfoPart.PROGRESS, stringResource(R.string.iptv_guide_gear_progress_bar))
                    part(Modifier.weight(1f), GuideInfoPart.DESCRIPTION, stringResource(R.string.iptv_guide_gear_description))
                }
                heading(stringResource(R.string.iptv_guide_gear_layout))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_preview_window), stringResource(R.string.iptv_guide_gear_preview_window_hint), settings.showPreview) {
                        onChange { it.copy(showPreview = !it.showPreview) }
                    }
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_smaller_top), stringResource(R.string.iptv_guide_gear_smaller_top_hint), settings.smallHeader) {
                        onChange { it.copy(smallHeader = !it.smallHeader) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    toggle(Modifier.weight(1f), stringResource(R.string.iptv_guide_gear_clock_24h), null, settings.use24HourClock) {
                        onChange { it.copy(use24HourClock = !it.use24HourClock) }
                    }
                    GearRow(Modifier.weight(1f), onClick = {
                        onChange { it.copy(guideInfoBackground = when (it.guideInfoBackground) { "standard" -> "darker"; "darker" -> "solid"; else -> "standard" }) }
                    }) { focused ->
                        Column(Modifier.weight(1f)) {
                            LiveText(stringResource(R.string.iptv_guide_gear_guide_darkness), size = LiveType.Body, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                        }
                        LiveText(
                            when (settings.guideInfoBackground) { "darker" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_standard); "solid" -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_darkest); else -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_lightest) },
                            size = LiveType.Small, color = gearText(focused, dim = true)
                        )
                    }
                }
                GearRow(Modifier.fillMaxWidth(), onClick = {
                    onChange { it.copy(guideBackdrop = GuideBackdrops.next(it.guideBackdrop)) }
                }) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(stringResource(R.string.iptv_guide_gear_background_color), size = LiveType.Body, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused))
                        LiveText(stringResource(R.string.iptv_guide_gear_behind_the_guide_and_sports), size = LiveType.Tiny, color = gearText(focused, dim = true))
                    }
                    LiveText(
                        androidx.compose.ui.res.stringResource(GuideBackdrops.label(settings.guideBackdrop)),
                        size = LiveType.Small, color = gearText(focused, dim = true)
                    )
                }
            }
            Box(Modifier.padding(vertical = 6.dp, horizontal = 4.dp).fillMaxWidth().height(1.dp).background(LiveLook.Tint.copy(alpha = 0.10f)))
            GearRow(Modifier.fillMaxWidth(), onClick = onFilters) { focused ->
                LiveText(
                    androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_guide_filters),
                    size = LiveType.Body, weight = if (focused) FontWeight.Bold else FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f)
                )
                if (filtersActive) LiveText("✓", size = LiveType.Title, color = gearText(focused))
                LiveText("›", size = LiveType.Title, color = gearText(focused, dim = true))
            }
            GearRow(Modifier.fillMaxWidth(), onClick = onSettings) { focused ->
                LiveText(stringResource(R.string.iptv_guide_gear_all_live_tv_settings), size = LiveType.Body, weight = FontWeight.Medium, color = gearText(focused), modifier = Modifier.weight(1f))
                LiveText("›", size = LiveType.Title, color = gearText(focused, dim = true))
            }
        }
    }
}

/** The ⚙ in the guide's top bar: OK opens the Guide display panel, Down goes back to the channels. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun GuideGearButton(modifier: Modifier = Modifier, onOpen: () -> Unit, onDown: () -> Unit) =
    NuvioRoundButton(androidx.compose.material.icons.Icons.Default.Settings, stringResource(R.string.iptv_guide_gear_cd_guide_display), onOpen, modifier.downToGuide(onDown))

/** Down from a button in the guide's top bar goes to the channels. */
private fun Modifier.downToGuide(onDown: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.key == Key.DirectionDown) {
        if (e.type == KeyEventType.KeyDown) onDown()
        true
    } else false
}

/** Multiview uses the guide's existing TV focus treatment and Down-to-guide behavior. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun GuideMultiviewButton(modifier: Modifier = Modifier, onOpen: () -> Unit, onDown: () -> Unit) =
    NuvioRoundButton(
        androidx.compose.material.icons.Icons.Default.GridView, stringResource(R.string.iptv_guide_gear_cd_multiview),
        { GuideHeaderReturn.mark(GuideHeaderReturn.MULTIVIEW); onOpen() }, modifier.downToGuide(onDown)
    )

/**
 * Which guide header button opened another screen (Multiview, Recordings), so Back from that
 * screen puts the highlight on the button again instead of the group list. The guide reads it
 * once when it opens, like its "back from full screen" flag.
 */
internal object GuideHeaderReturn {
    const val MULTIVIEW = "multiview"
    const val RECORDINGS = "recordings"
    @Volatile private var target: String? = null
    fun mark(button: String) { target = button }
    fun take(): String? = target.also { target = null }
}

/**
 * Recordings, beside the guide's ⚙: what's recorded and set to record, and Schedule a
 * Recording. A red dot while something is recording.
 */
@Composable
internal fun GuideRecordingsButton(modifier: Modifier = Modifier, onOpen: () -> Unit, onDown: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val recorder = androidx.compose.runtime.remember {
        runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(
                context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
            ).liveTvRecorder()
        }.getOrNull()
    }
    val recordingNow = recorder?.recordings?.collectAsState()?.value.orEmpty()
        .any { it.status == com.nuvio.tv.livetv.record.RecordingStatus.RECORDING }
    val icon = androidx.compose.material.icons.Icons.Default.RadioButtonChecked
    val name = stringResource(R.string.iptv_guide_gear_cd_recordings)
    NuvioRoundButton(
        icon, name, { GuideHeaderReturn.mark(GuideHeaderReturn.RECORDINGS); onOpen() }, modifier.downToGuide(onDown),
        content = if (recordingNow) ({ androidx.tv.material3.Icon(icon, contentDescription = name, tint = LIVE_RED, modifier = Modifier.size(com.nuvio.tv.ui.components.NUVIO_ROUND_ICON)) }) else null
    )
}
