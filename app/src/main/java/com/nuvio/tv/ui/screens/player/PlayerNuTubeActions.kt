package com.nuvio.tv.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileRowScroll
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus

/** nuTube's More Actions: the player's action row slid open. Only one player is on screen, so one place holds it. */
internal object NuTubeMoreActions {
    var open by mutableStateOf(false)
        private set
    internal val arrow = FocusRequester()

    fun toggle() { open = !open }
    fun reset() { open = false }

    /** Back: puts the extra buttons away, with the highlight on the arrow. False when they weren't showing. */
    fun close(): Boolean {
        if (!open) return false
        arrow.tryRequestFocus()
        open = false
        return true
    }
}

/**
 * nuTube's buttons above the seek bar. Order (owner, Dec 23): a playlist's Previous and Next, channel, like, dislike,
 * comments, subscribe, then the rest; what's used less slides out of the More Actions arrow at the end, as in the row below.
 */
@Composable
internal fun PlayerNuTubeActions(
    live: Boolean,
    actionsFocusRequester: FocusRequester,
    down: FocusRequester,
    onShowSpeedDialog: () -> Unit,
    onShowYouTubeRecommendations: () -> Unit,
    onShowYouTubeDescription: () -> Unit,
    youtubeSubscribed: Boolean,
    onYouTubeSubscribe: (() -> Unit)?,
    youtubeLiked: Boolean,
    youtubeDisliked: Boolean,
    onYouTubeLike: (() -> Unit)?,
    onYouTubeDislike: (() -> Unit)?,
    onYouTubeComments: (() -> Unit)?,
    onYouTubeDownload: (() -> Unit)?,
    onYouTubeChannel: (() -> Unit)?,
    onYouTubeHideChannel: (() -> Unit)?,
    youtubeChannelHidden: Boolean,
    youtubeChannelImage: String?,
    onYouTubeChat: (() -> Unit)?,
    youtubeChatOn: Boolean,
    onYouTubeLoop: (() -> Unit)?,
    onYouTubeCarryOn: ((com.nuvio.tv.youtube.NuTubeBackground.CarryOn) -> Unit)?,
    youtubeRepeat: com.nuvio.tv.youtube.NuTubeRepeat,
    onYouTubeQuality: (() -> Unit)?,
    onYouTubePrevious: (() -> Unit)?,
    onYouTubeNext: (() -> Unit)?,
    onResetHideTimer: () -> Unit,
) {
    val underVideo = com.nuvio.tv.youtube.LocalNuTubeUpright.current // Phone: the page under an upright video has these buttons
    val more = NuTubeMoreActions
    // The controls went away, or another video came on: closed again.
    DisposableEffect(Unit) { onDispose { more.reset() } }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalControlLabelAbove provides true) {
        Row(
            modifier = Modifier.fillMaxWidth().mobileRowScroll(), // Phone: the buttons past the edge scroll into view
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            onYouTubePrevious?.let { previous ->
                ControlButton(Icons.Default.SkipPrevious, contentDescription = stringResource(R.string.nutube_label_previous), onClick = previous, downFocusRequester = down, onFocused = onResetHideTimer)
            }
            onYouTubeNext?.let { next ->
                ControlButton(Icons.Default.SkipNext, contentDescription = stringResource(R.string.nutube_label_next), onClick = next, downFocusRequester = down, onFocused = onResetHideTimer)
            }
            if (!underVideo) onYouTubeChannel?.let { channel ->
                ControlButton(
                    icon = Icons.Default.AccountCircle,
                    avatarUrl = youtubeChannelImage,
                    contentDescription = stringResource(R.string.nutube_label_channel),
                    onClick = channel,
                    // Hold OK hides the channel from the nuTube page (it moved here from the side menu).
                    onLongClick = onYouTubeHideChannel,
                    downFocusRequester = down, onFocused = onResetHideTimer
                )
            }
            if (!underVideo) onYouTubeLike?.let { like ->
                ControlButton(
                    icon = Icons.Default.ThumbUp,
                    contentDescription = if (youtubeLiked) stringResource(R.string.nutube_label_unlike) else stringResource(R.string.nutube_label_like),
                    onClick = like,
                    focusRequester = actionsFocusRequester,
                    downFocusRequester = down,
                    onFocused = onResetHideTimer,
                    contentColor = if (youtubeLiked) NuvioTheme.colors.Secondary else Color.White // theme-check: ok: white icons over video
                )
            }
            if (!underVideo) onYouTubeDislike?.let { dislike ->
                ControlButton(
                    icon = Icons.Default.ThumbDown,
                    contentDescription = if (youtubeDisliked) stringResource(R.string.nutube_label_undislike) else stringResource(R.string.nutube_label_dislike),
                    onClick = dislike,
                    downFocusRequester = down,
                    onFocused = onResetHideTimer,
                    contentColor = if (youtubeDisliked) NuvioTheme.colors.Secondary else Color.White // theme-check: ok: white icons over video
                )
            }
            if (!underVideo) onYouTubeComments?.let { comments ->
                ControlButton(
                    icon = Icons.Default.Forum,
                    contentDescription = stringResource(R.string.nutube_label_comments),
                    onClick = comments,
                    downFocusRequester = down,
                    onFocused = onResetHideTimer
                )
            }
            if (!underVideo) onYouTubeSubscribe?.let { subscribe ->
                ControlButton(
                    icon = if (youtubeSubscribed) Icons.Default.NotificationsActive else Icons.Default.PersonAdd,
                    contentDescription = if (youtubeSubscribed) stringResource(R.string.nutube_label_subscribed) else stringResource(R.string.nutube_label_subscribe),
                    onClick = subscribe, downFocusRequester = down, onFocused = onResetHideTimer
                )
            }
            if (!live) {
                ControlButton(
                    icon = Icons.Default.Speed,
                    contentDescription = stringResource(R.string.cd_playback_speed),
                    onClick = onShowSpeedDialog, downFocusRequester = down, onFocused = onResetHideTimer
                )
            }
            // Background audio and picture-in-picture, chosen for this video as in SmartTube.
            onYouTubeCarryOn?.let { carryOn ->
                if (!live) ControlButton( // A live one has only the window (NuTubeLiveWindow)
                    icon = Icons.Default.Headphones,
                    contentDescription = stringResource(R.string.nutube_label_background_audio),
                    onClick = { carryOn(com.nuvio.tv.youtube.NuTubeBackground.CarryOn.AUDIO) },
                    downFocusRequester = down, onFocused = onResetHideTimer
                )
                ControlButton(
                    icon = Icons.Default.PictureInPictureAlt,
                    contentDescription = stringResource(R.string.pip_title),
                    onClick = { carryOn(com.nuvio.tv.youtube.NuTubeBackground.CarryOn.WINDOW) },
                    downFocusRequester = down, onFocused = onResetHideTimer
                )
            }
            onYouTubeChat?.let { chat ->
                ControlButton(
                    icon = Icons.Default.Forum,
                    contentDescription = if (youtubeChatOn) stringResource(R.string.nutube_label_chat_hide) else stringResource(R.string.nutube_label_chat_show),
                    onClick = chat, downFocusRequester = down, onFocused = onResetHideTimer,
                    contentColor = if (youtubeChatOn) NuvioTheme.colors.Secondary else Color.White // theme-check: ok: white icons over video
                )
            }
            AnimatedVisibility(
                visible = more.open,
                modifier = Modifier.focusProperties { if (!more.open) canFocus = false },
                enter = slideInHorizontally(tween(NuvioMotion.tokens.durations.fast)) { it / 2 } + fadeIn(tween(NuvioMotion.tokens.durations.fast)),
                exit = slideOutHorizontally(tween(160)) { it / 2 } + fadeOut(tween(160))
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    onYouTubeQuality?.let { quality ->
                        ControlButton(
                            icon = Icons.Default.HighQuality,
                            contentDescription = stringResource(R.string.nutube_quality),
                            onClick = quality, downFocusRequester = down, onFocused = onResetHideTimer
                        )
                    }
                    if (!underVideo && YouTubePageScrollUi.ENABLED) {
                        ControlButton(
                            Icons.Default.Explore, contentDescription = stringResource(R.string.nutube_label_related),
                            onClick = onShowYouTubeRecommendations,
                            downFocusRequester = down,
                            onFocused = onResetHideTimer
                        )
                    }
                    if (!underVideo) {
                        ControlButton(
                            Icons.AutoMirrored.Filled.Notes, contentDescription = stringResource(R.string.library_list_description_label),
                            onClick = onShowYouTubeDescription, downFocusRequester = down, onFocused = onResetHideTimer
                        )
                    }
                    if (!live) onYouTubeDownload?.let { download ->
                        ControlButton(
                            icon = Icons.Default.Download,
                            contentDescription = stringResource(R.string.nutube_download),
                            onClick = download, downFocusRequester = down, onFocused = onResetHideTimer
                        )
                    }
                    onYouTubeLoop?.let { loop ->
                        // Steps through Play Next, Repeat This Video and Stop After This Video, as SmartTube's does.
                        ControlButton(
                            icon = when (youtubeRepeat) {
                                com.nuvio.tv.youtube.NuTubeRepeat.NEXT -> Icons.Default.Repeat
                                com.nuvio.tv.youtube.NuTubeRepeat.ONE -> Icons.Default.RepeatOne
                                com.nuvio.tv.youtube.NuTubeRepeat.STOP -> Icons.Default.StopCircle
                            },
                            contentDescription = stringResource(
                                when (youtubeRepeat) {
                                    com.nuvio.tv.youtube.NuTubeRepeat.NEXT -> R.string.nutube_repeat_next
                                    com.nuvio.tv.youtube.NuTubeRepeat.ONE -> R.string.nutube_repeat_one
                                    com.nuvio.tv.youtube.NuTubeRepeat.STOP -> R.string.nutube_repeat_stop
                                }
                            ),
                            onClick = loop, downFocusRequester = down, onFocused = onResetHideTimer,
                            contentColor = if (youtubeRepeat == com.nuvio.tv.youtube.NuTubeRepeat.NEXT) Color.White else NuvioTheme.colors.Secondary // theme-check: ok: white icons over video
                        )
                    }
                    onYouTubeHideChannel?.let { hide ->
                        ControlButton(
                            // Crossed-out eye while hidden; open eye when shown. Press again to toggle.
                            icon = if (youtubeChannelHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (youtubeChannelHidden) stringResource(R.string.nutube_label_channel_show) else stringResource(R.string.nutube_label_channel_hide),
                            onClick = hide,
                            downFocusRequester = down,
                            onFocused = onResetHideTimer
                        )
                    }
                }
            }
            ControlButton(
                icon = if (more.open) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(if (more.open) R.string.cd_close_more_actions else R.string.cd_more_actions),
                onClick = more::toggle,
                focusRequester = more.arrow, downFocusRequester = down, onFocused = onResetHideTimer
            )
        }
    }
}
