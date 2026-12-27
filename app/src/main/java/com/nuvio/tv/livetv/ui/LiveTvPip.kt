package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.record.RecordingLaunch
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/**
 * A Live TV channel in the picture-in-picture window ([com.nuvio.tv.launcher.PipWindowHost]). It is the same shared
 * player ([LiveTvPlaybackController]) with its picture moved, so the channel never reconnects and the provider sees
 * one connection.
 */
object LiveTvPip {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _leaveRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Full screen gives way to Home (LauncherNavEffects navigates). */
    val leaveRequests: SharedFlow<Unit> = _leaveRequests.asSharedFlow()

    /** The Picture-in-Picture button in full screen: the channel plays on in the window, over Home. */
    fun start() {
        RecordingLaunch.clearReturn()
        SportsLaunch.clearReturn()
        _active.value = true
        _leaveRequests.tryEmit(Unit)
    }

    internal fun end() { _active.value = false }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LiveTvPipEntryPoint {
    fun liveTvPlayback(): LiveTvPlaybackController
    fun liveTvPreferences(): com.nuvio.tv.livetv.data.LiveTvPreferences
    fun profileManager(): ProfileManager
}

/** The channel in the window. */
internal class LiveTvPipSession(val entry: LiveTvPipEntryPoint, val state: LivePlaybackState) {
    fun togglePause() = entry.liveTvPlayback().togglePause()

    fun close() {
        entry.liveTvPlayback().stop()
        LiveTvPip.end()
    }
}

/**
 * The channel to show in the window, or null. Keeps the shared player alive while there is one, and ends when another
 * screen takes the picture (the guide, Sports' video window, the search preview) or the channel stops (the sleep
 * timer, a film opening). Another profile's channel never carries over.
 */
@Composable
internal fun rememberLiveTvPip(): LiveTvPipSession? {
    val active by LiveTvPip.active.collectAsState()
    if (!active) return null
    val context = LocalContext.current
    val entry = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, LiveTvPipEntryPoint::class.java)
    }
    val playback = entry.liveTvPlayback()
    val state by playback.state.collectAsState()
    // Full screen has let go of the picture.
    var ours by remember { mutableStateOf(false) }
    DisposableEffect(playback) {
        playback.attach()
        onDispose { playback.detach() }
    }
    LaunchedEffect(playback) {
        playback.attachments.first { it == 1 }
        ours = true
        playback.attachments.first { it > 1 }
        LiveTvPip.end()
    }
    LaunchedEffect(playback) {
        playback.state.first { it.channelKey == null }
        LiveTvPip.end()
    }
    LaunchedEffect(playback) {
        entry.profileManager().activeProfileId.drop(1).first()
        playback.stop()
        LiveTvPip.end()
    }
    return if (ours) LiveTvPipSession(entry, state) else null
}

/** The channel's picture, filling the window; what's wrong when it can't play. */
@Composable
internal fun BoxScope.LiveTvPipPicture(session: LiveTvPipSession) {
    val playback = session.entry.liveTvPlayback()
    val settings by session.entry.liveTvPreferences().settings.collectAsState(null)
    KeepScreenAwake((session.state.isPlaying || session.state.isBuffering) && !session.state.userPaused)
    // A texture, not a surface: it can sit over Home's own trailers and have round corners.
    LivePlayerSurface(
        player = playback.player,
        subtitleAppearance = settings?.subtitleAppearance ?: LiveSubtitleAppearance(),
        modifier = Modifier.fillMaxSize(),
        useSurfaceView = false,
        onAttached = { playback.onSurfaceAttached() }
    )
    session.state.error?.let { reason ->
        Text(
            reason,
            style = MaterialTheme.typography.bodySmall,
            color = NuvioTheme.colors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(NuvioTheme.spacing.md)
        )
    }
}
