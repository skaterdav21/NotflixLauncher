package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.screens.player.PlayerControlsProgressBarHost
import com.nuvio.tv.ui.screens.player.PlayerControlsTimeTextHost
import com.nuvio.tv.ui.screens.player.PlayerEvent
import com.nuvio.tv.ui.screens.player.PlayerUiState
import com.nuvio.tv.ui.screens.player.PlayerViewModel
import com.nuvio.tv.ui.screens.player.PostPlayMode
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.NuTubeUpright

/*
 * A film, show, On Demand title or recording on an upright phone: its picture at the top, as a nuTube video has
 * (NuTubeUpright.kt), with these buttons over it and this page under it.
 */

/** Over the small picture: Play with ten seconds back and on beside it, the time, full screen and the seek bar. */
@Composable
internal fun MobileFilmControls(state: PlayerUiState, player: PlayerViewModel, playFocus: FocusRequester, barFocus: FocusRequester, onStay: () -> Unit) {
    val playing = state.isPlaying || state.isExoBufferingWithPlayIntent
    fun send(event: PlayerEvent) { player.onEvent(event); onStay() }
    Box(Modifier.fillMaxSize().background(NuvioTheme.colors.VideoControlsScrim.copy(alpha = 0.5f))) {
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(NuvioTheme.spacing.xl), Alignment.CenterVertically) {
            if (!state.isLive) MobilePlayerButton(Icons.Default.Replay10, stringResource(R.string.button_mapper_rewind), { send(PlayerEvent.OnSeekBy(-SKIP_MS)) }, Modifier)
            MobilePlayerButton(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                { send(PlayerEvent.OnPlayPause) }, Modifier, size = 64.dp
            )
            if (!state.isLive) MobilePlayerButton(Icons.Default.Forward10, stringResource(R.string.button_mapper_fast_forward), { send(PlayerEvent.OnSeekBy(SKIP_MS)) }, Modifier)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = NuvioTheme.spacing.md)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlayerControlsTimeTextHost(player)
                Spacer(Modifier.weight(1f))
                MobilePlayerButton(Icons.Default.Fullscreen, stringResource(R.string.nutube_full_screen), { NuTubeUpright.toggleFullScreen(true) }, Modifier)
            }
            if (!state.isLive) PlayerControlsProgressBarHost(
                viewModel = player, chapters = state.chapters, showChapterTitle = false, focusRequester = barFocus,
                downFocusRequester = playFocus, onFocused = onStay, onClick = { send(PlayerEvent.OnPlayPause) }
            )
        }
    }
}

/** Under the picture: what is playing and what it is about, and the player's lists. Those need the whole screen, so they open there. */
@Composable
internal fun MobileFilmPage(player: PlayerViewModel) {
    val state by player.uiState.collectAsState()
    val after by player.postPlayRecommendationUiState.collectAsState()
    val context = LocalContext.current
    val needsRoom = state.needsWholeScreen() || after.isVisible
    LaunchedEffect(needsRoom) { if (needsRoom) NuTubeUpright.sideways = true }
    val edge = NuvioTheme.spacing.lg
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(vertical = edge),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Column(Modifier.padding(horizontal = edge), Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            val series = state.currentSeason != null && state.currentEpisode != null
            Text(if (series) state.contentName ?: state.title else state.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary)
            val line = if (series) listOfNotNull("S${state.currentSeason} E${state.currentEpisode}", state.currentEpisodeTitle) else listOfNotNull(state.releaseYear) // theme-check: ok: a number
            if (line.isNotEmpty()) Text(line.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = edge), Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            NuvioActionButton(stringResource(R.string.pip_title), { PhoneFilmWindow.shrink(context, player) })
            if (state.currentSeason != null) NuvioActionButton(stringResource(R.string.cd_episodes), { player.onEvent(PlayerEvent.OnShowEpisodesPanel) })
            NuvioActionButton(stringResource(R.string.cd_sources), { player.onEvent(PlayerEvent.OnShowSourcesPanel) })
            NuvioActionButton(stringResource(R.string.cd_subtitles), { player.onEvent(PlayerEvent.OnShowSubtitleOverlay) })
            NuvioActionButton(stringResource(R.string.cd_audio_tracks), { player.onEvent(PlayerEvent.OnShowAudioOverlay) })
        }
        state.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, Modifier.padding(horizontal = edge), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }
    }
}

/** What stands in the middle of a video while it loads, made smaller where the picture is too low for it (an upright phone). */
@Composable
internal fun SmallPictureRoom(content: @Composable BoxScope.() -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val share = (maxHeight / LOADING_HEIGHT).coerceAtMost(1f)
    CompositionLocalProvider(LocalDensity provides Density(density.density * share, density.fontScale)) {
        Box(Modifier.fillMaxSize(), Alignment.Center, content = content)
    }
}

/** A list, a question or a problem that the small picture has no room for. */
internal fun PlayerUiState.needsWholeScreen(): Boolean =
    showAudioOverlay || showSubtitleOverlay || showSubtitleStylePanel || showSubtitleDelayOverlay || showSubtitleTimingDialog ||
        showChaptersPanel || showStreamInfoOverlay || showEpisodesPanel || showSourcesPanel || showSpeedDialog || showZoomDialog ||
        showDiscTitlesDialog || error != null || postPlayMode is PostPlayMode.StillWatching

private const val SKIP_MS = 10_000L
/** The logo and the line under it. */
private val LOADING_HEIGHT = 300.dp
