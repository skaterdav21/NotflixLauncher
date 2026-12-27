package com.nuvio.tv.mobile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.player.PlayerChapters
import com.nuvio.tv.ui.screens.player.PlayerControlsProgressBarHost
import com.nuvio.tv.ui.screens.player.PlayerControlsTimeTextHost
import com.nuvio.tv.ui.screens.player.PlayerUiState
import com.nuvio.tv.ui.screens.player.PlayerViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.LocalNuTubeUpright
import com.nuvio.tv.youtube.NuTubeRepeat
import com.nuvio.tv.youtube.NuTubeUpright
import kotlinx.coroutines.delay

/** One row of the gear's menu. */
internal class MobilePlayerMenuItem(val label: String, val value: String? = null, val onClick: () -> Unit)

/** What the buttons over a nuTube video do; null for one this video hasn't got. */
internal class MobileNuTubeActions(
    val onPlayPause: () -> Unit,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
    val onSubtitles: (() -> Unit)?,
    val onChapters: () -> Unit,
    val onLike: (() -> Unit)?,
    val onDislike: (() -> Unit)?,
    val onComments: (() -> Unit)?,
    val onSave: (() -> Unit)?,
    val onChat: (() -> Unit)?,
    /** The next video plays by itself; [onAutoplay] turns that on or off. */
    val autoplay: Boolean,
    val onAutoplay: (() -> Unit)?,
    /** Something was touched: the buttons stay a while longer. */
    val onStay: () -> Unit,
)

/**
 * The buttons over a nuTube video on a phone, as the YouTube app has them: Play in the middle with Previous and Next
 * beside it, Autoplay, subtitles and the gear at the top, the time and full screen over the seek bar at the bottom. Everything
 * else is in the gear's menu. Sideways also the title, and Like, Dislike, Comments and Save under the bar; upright the
 * page under the video has those. The TV keeps its own rows (PlayerControlsOverlay).
 */
@Composable
internal fun MobileNuTubeControls(
    state: PlayerUiState,
    viewModel: PlayerViewModel,
    live: Boolean,
    channel: String?,
    liked: Boolean,
    disliked: Boolean,
    chatOn: Boolean,
    actions: MobileNuTubeActions,
    menu: List<MobilePlayerMenuItem>,
    playFocus: FocusRequester,
    barFocus: FocusRequester,
    /** How much of the video's foot the buttons take, in pixels: subtitles stand over them. */
    onClearance: (Float) -> Unit,
) {
    val upright = LocalNuTubeUpright.current
    val context = LocalContext.current
    val turns = remember { NuTubeUpright.enabled(context) }
    var menuOpen by remember { mutableStateOf(false) }
    val stay by rememberUpdatedState(actions.onStay)
    LaunchedEffect(menuOpen) { while (menuOpen) { stay(); delay(1_000L) } }
    if (menuOpen) NuvioMenuDialog(title = state.title, subtitle = channel, onDismiss = { menuOpen = false }, suppressFirstKeyUp = false) {
        menu.forEach { row -> NuvioMenuRow(row.label, onClick = { menuOpen = false; row.onClick() }, value = row.value) }
    }
    val side = if (upright) NuvioTheme.spacing.md else NuvioTheme.spacing.xxl
    var height by remember { mutableStateOf(0) }
    val playing = state.isPlaying || state.isExoBufferingWithPlayIntent

    // One even shade, so the buttons read on any picture.
    Box(Modifier.fillMaxSize().onSizeChanged { height = it.height }.background(NuvioTheme.colors.VideoControlsScrim.copy(alpha = 0.5f))) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding()
                .padding(start = BACK_ROOM, end = if (upright) NuvioTheme.spacing.sm else side, top = TOP_EDGE),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = NuvioTheme.spacing.md)) {
                if (!upright) {
                    Text(state.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) // theme-check: ok: white over video
                    if (!channel.isNullOrBlank()) Text(channel, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis) // theme-check: ok: white over video
                }
            }
            actions.onAutoplay?.let { AutoplaySwitch(actions.autoplay) { it(); actions.onStay() } }
            actions.onChat?.let {
                OverButton(Icons.Default.Forum, stringResource(if (chatOn) R.string.nutube_label_chat_hide else R.string.nutube_label_chat_show), it, on = chatOn)
            }
            actions.onSubtitles?.let { OverButton(Icons.Default.ClosedCaption, stringResource(R.string.cd_subtitles), it) }
            OverButton(Icons.Default.Settings, stringResource(R.string.cd_more_actions), { menuOpen = true })
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (upright) NuvioTheme.spacing.xl else NuvioTheme.spacing.xxl),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val either = actions.onPrevious != null || actions.onNext != null
            // Both places are kept while there is one, so Play stays in the middle.
            if (either) SkipPlace { actions.onPrevious?.let { OverButton(Icons.Default.SkipPrevious, stringResource(R.string.nutube_label_previous), it) } }
            MobilePlayerButton(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                { actions.onPlayPause(); actions.onStay() }, Modifier, size = PLAY_SIZE
            )
            if (either) SkipPlace { actions.onNext?.let { OverButton(Icons.Default.SkipNext, stringResource(R.string.nutube_label_next), it) } }
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = side)
                .padding(bottom = if (upright) 0.dp else NuvioTheme.spacing.sm)
                .onGloballyPositioned { if (height > 0) onClearance((height - it.positionInParent().y).coerceAtLeast(0f)) }
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlayerControlsTimeTextHost(viewModel)
                if (!live) ChapterNow(state, viewModel, actions.onChapters, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                if (turns) OverButton(
                    if (upright) Icons.Default.Fullscreen else Icons.Default.FullscreenExit,
                    stringResource(if (upright) R.string.nutube_full_screen else R.string.nutube_full_screen_exit),
                    { NuTubeUpright.toggleFullScreen(upright) }
                )
            }
            if (!live) PlayerControlsProgressBarHost(
                viewModel = viewModel, chapters = state.chapters, showChapterTitle = false, focusRequester = barFocus,
                downFocusRequester = playFocus, onFocused = actions.onStay, onClick = actions.onPlayPause
            )
            if (!upright) Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                actions.onLike?.let { OverButton(Icons.Default.ThumbUp, stringResource(if (liked) R.string.nutube_label_unlike else R.string.nutube_label_like), it, on = liked) }
                actions.onDislike?.let { OverButton(Icons.Default.ThumbDown, stringResource(if (disliked) R.string.nutube_label_undislike else R.string.nutube_label_dislike), it, on = disliked) }
                actions.onComments?.let { OverButton(Icons.Default.Forum, stringResource(R.string.nutube_label_comments), it) }
                actions.onSave?.let { OverButton(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.nutube_save_to_playlist), it) }
            }
        }
    }
}

/** The chapter that is on, beside the time; a tap lists them all. */
@Composable
private fun ChapterNow(state: PlayerUiState, viewModel: PlayerViewModel, onChapters: () -> Unit, modifier: Modifier) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    val name = PlayerChapters.indexAt(state.chapters, timeline.currentPosition).takeIf { it >= 0 }?.let { state.chapters[it].title }
    Box(modifier) {
        if (!name.isNullOrBlank()) Text(
            "·  $name", style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, // theme-check: ok: white over video
            modifier = Modifier.clickable(role = Role.Button, onClick = onChapters).padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.md)
        )
    }
}

/** The gear's rows for a nuTube video, most used first. */
@Composable
internal fun nuTubeMenu(
    state: PlayerUiState, live: Boolean, upright: Boolean, channelHidden: Boolean, repeat: NuTubeRepeat,
    onQuality: (() -> Unit)?, onSpeed: () -> Unit, onAudio: () -> Unit, onChapters: () -> Unit, onLoop: (() -> Unit)?,
    onAudioOnly: (() -> Unit)?, onWindow: (() -> Unit)?, onDescription: () -> Unit, onDownload: (() -> Unit)?, onChannel: (() -> Unit)?,
    onAspect: () -> Unit, onZoom: () -> Unit, onHideChannel: (() -> Unit)?, onExternal: (() -> Unit)?, onInfo: () -> Unit, onReport: () -> Unit,
): List<MobilePlayerMenuItem> = buildList {
    onQuality?.let { add(MobilePlayerMenuItem(stringResource(R.string.nutube_quality), onClick = it)) }
    if (!live) add(MobilePlayerMenuItem(stringResource(R.string.cd_playback_speed), "${state.playbackSpeed.toString().removeSuffix(".0")}x", onSpeed)) // theme-check: ok: a number
    if (state.audioTracks.size > 1) add(MobilePlayerMenuItem(stringResource(R.string.cd_audio_tracks), onClick = onAudio))
    if (!live && state.chapters.isNotEmpty()) add(MobilePlayerMenuItem(stringResource(R.string.player_chapters), onClick = onChapters))
    onLoop?.let {
        val now = when (repeat) {
            NuTubeRepeat.NEXT -> R.string.nutube_repeat_next
            NuTubeRepeat.ONE -> R.string.nutube_repeat_one
            NuTubeRepeat.STOP -> R.string.nutube_repeat_stop
        }
        add(MobilePlayerMenuItem(stringResource(R.string.nutube_when_it_ends), stringResource(now), it))
    }
    onAudioOnly?.let { add(MobilePlayerMenuItem(stringResource(R.string.nutube_label_background_audio), onClick = it)) }
    onWindow?.let { add(MobilePlayerMenuItem(stringResource(R.string.pip_title), onClick = it)) }
    if (!upright) {
        onChannel?.let { add(MobilePlayerMenuItem(stringResource(R.string.nutube_label_channel), onClick = it)) }
        add(MobilePlayerMenuItem(stringResource(R.string.library_list_description_label), onClick = onDescription))
        if (!live) onDownload?.let { add(MobilePlayerMenuItem(stringResource(R.string.nutube_download), onClick = it)) }
        add(MobilePlayerMenuItem(stringResource(R.string.cd_aspect_ratio), onClick = onAspect))
        add(MobilePlayerMenuItem(stringResource(R.string.player_zoom_title), onClick = onZoom))
    }
    onHideChannel?.let { add(MobilePlayerMenuItem(stringResource(if (channelHidden) R.string.nutube_label_channel_show else R.string.nutube_label_channel_hide), onClick = it)) }
    onExternal?.let { add(MobilePlayerMenuItem(stringResource(R.string.cd_open_external_player), onClick = it)) }
    add(MobilePlayerMenuItem(stringResource(R.string.cd_stream_info), onClick = onInfo))
    if (state.playbackIssueReportsEnabled) add(MobilePlayerMenuItem(stringResource(R.string.player_report_issue), onClick = onReport))
}

/** How far the video is, as a thin line along its lower edge while its buttons are away. */
@Composable
internal fun MobileThinProgress(viewModel: PlayerViewModel, modifier: Modifier) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    if (timeline.isLive || timeline.duration <= 0L) return
    ThinLine((timeline.currentPosition.toFloat() / timeline.duration).coerceIn(0f, 1f), modifier)
}

@Composable
private fun ThinLine(share: Float, modifier: Modifier) {
    Box(modifier.fillMaxWidth().height(LINE).background(Color.White.copy(alpha = 0.3f))) { // theme-check: ok: over video
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(NuvioTheme.colors.Secondary))
    }
}

/**
 * The small window's buttons on a phone: a large Play in the middle, full screen and Close in its top corners. A
 * finger moves it, so the remote's Move isn't among them. They go away by themselves.
 */
@Composable
internal fun BoxScope.MobilePipControls(playing: Boolean, onPlayPause: () -> Unit, onExpand: () -> Unit, onClose: () -> Unit, onGone: () -> Unit) {
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(playing) { delay(PIP_BUTTONS_MS); gone() }
    Box(Modifier.matchParentSize().background(NuvioTheme.colors.VideoControlsScrim.copy(alpha = 0.5f)))
    OverButton(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.pip_full_screen), onExpand, Modifier.align(Alignment.TopStart))
    OverButton(Icons.Default.Close, stringResource(R.string.pip_close), onClose, Modifier.align(Alignment.TopEnd))
    MobilePlayerButton(
        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
        onPlayPause, Modifier.align(Alignment.Center)
    )
}

/** The small window's own line; [share] is null when there is no end to be on the way to. */
@Composable
internal fun BoxScope.MobilePipProgress(share: Float?) {
    if (share != null) ThinLine(share.coerceIn(0f, 1f), Modifier.align(Alignment.BottomStart))
}

/** Autoplay, as the YouTube app has it: a small switch whose knob shows Play or Pause. */
@Composable
private fun AutoplaySwitch(on: Boolean, onToggle: () -> Unit) {
    val name = stringResource(R.string.nutube_settings_autoplay_next_video)
    val knob by animateDpAsState(if (on) SWITCH_WIDTH - SWITCH_KNOB else 0.dp, label = "autoplay") // theme-check: ok: not shown
    Box(
        Modifier.size(NuvioTheme.spacing.xxxl).clip(CircleShape).toggleable(on, role = Role.Switch) { onToggle() }.semantics { contentDescription = name },
        Alignment.Center
    ) {
        Box(Modifier.size(SWITCH_WIDTH, SWITCH_KNOB), Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(SWITCH_KNOB * 0.7f).background(Color.White.copy(alpha = if (on) 0.6f else 0.35f), CircleShape)) // theme-check: ok: white over video
            Box(Modifier.offset(x = knob).size(SWITCH_KNOB).background(if (on) Color.White else Color.LightGray, CircleShape), Alignment.Center) { // theme-check: ok: white over video
                Icon(if (on) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null, tint = Color.Black, modifier = Modifier.size(SWITCH_KNOB * 0.7f)) // theme-check: ok: on the white knob
            }
        }
    }
}

@Composable
private fun SkipPlace(button: @Composable () -> Unit) = Box(Modifier.size(NuvioTheme.spacing.xxxl), Alignment.Center) { button() }

/** A plain white button over the picture, big enough for a finger. */
@Composable
private fun OverButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, size: Dp = NuvioTheme.spacing.xxxl) {
    Box(modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Icon(icon, contentDescription = label, tint = if (on) NuvioTheme.colors.Secondary else Color.White, modifier = Modifier.size(size / 2)) // theme-check: ok: white over video
    }
}

private val PLAY_SIZE = 64.dp
private val SWITCH_WIDTH = 34.dp
private val SWITCH_KNOB = 20.dp
/** Beside Back's arrow (MobilePlayerButtons), and level with it. */
private val BACK_ROOM = 66.dp
private val TOP_EDGE = 6.dp
private val LINE = 3.dp
private const val PIP_BUTTONS_MS = 3_500L
