package com.nuvio.tv.youtube

import android.content.Context
import android.view.TextureView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nuvio.tv.R
import com.nuvio.tv.music.MusicPlayer
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs

/**
 * nuTube's small window: while a video you left carries on in the background ([OneTubeBackground]), its picture shows
 * in a corner as you move around Nuvio. The sound stays with the background player, which keeps Now Playing, the
 * remote's play/pause and the saved position as they are; the window is a muted picture that follows it. OK on the
 * Now Playing card opens the video full screen again, and stopping it there closes the window.
 *
 * The window takes no focus, so the remote keeps working the page underneath. It hides over any player.
 */
object NuTubeMiniWindow {
    private const val PREFS = "onetube_background"
    private const val KEY_WINDOW = "small_window"

    /** Settings → nuTube → Show the Video in a Small Window (on by default; needs Keep Playing in the Background). */
    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WINDOW, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WINDOW, on).apply()
    }
}

/** Drawn once over Nuvio's screens (NuvioNavHost): the small window, when there is a video for it. */
@Composable
fun BoxScope.NuTubeMiniWindowHost() {
    val context = LocalContext.current
    val videoId by OneTubeBackground.videoId.collectAsState()
    val route by OneTubeBackground.route.collectAsState()
    val id = videoId ?: return
    if (route?.startsWith("player") == true || !NuTubeMiniWindow.enabled(context)) return
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(end = NuvioTheme.spacing.xl, bottom = NuvioTheme.spacing.xl)
            .width(384.dp)
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(NuvioTheme.radii.lg))
            .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(NuvioTheme.radii.lg))
    ) {
        MiniVideo(id)
    }
}

/** The muted picture of [videoId], kept at the background sound's position. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun MiniVideo(videoId: String) {
    val context = LocalContext.current
    val player = remember(videoId) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            volume = 0f
            // Picture only, at a small size: the sound comes from the background player.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoSize(854, 480)
                .build()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player) {
        val playable = OneTubeStreamRefresh.lookup(videoId)?.getOrNull() ?: return@LaunchedEffect
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(playable.headers)
        player.setMediaSource(
            DefaultMediaSourceFactory(http).createMediaSource(
                MediaItem.Builder().setUri(playable.url).setMimeType(MimeTypes.APPLICATION_MPD).build()
            )
        )
        player.seekTo(MusicPlayer.currentPositionMs())
        player.prepare()
        // Follow the sound: play and pause with it, and catch up when the two drift apart.
        while (isActive) {
            val sound = MusicPlayer.state.value
            player.playWhenReady = sound.isPlaying
            val drift = MusicPlayer.currentPositionMs() - player.currentPosition
            if (abs(drift) > 400L) player.seekTo(MusicPlayer.currentPositionMs())
            delay(1_000L)
        }
    }
    AndroidView(
        factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
        modifier = Modifier.fillMaxSize()
    )
}

/** Settings → nuTube: the switch for the small window, under Keep Playing in the Background. */
@Composable
fun NuTubeMiniWindowSettingRow() {
    val context = LocalContext.current
    var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(NuTubeMiniWindow.enabled(context)) }
    SettingsToggleRow(
        title = stringResource(R.string.onetube_mini_window_title),
        subtitle = stringResource(R.string.onetube_mini_window_sub),
        checked = on,
        onToggle = {
            on = !on
            NuTubeMiniWindow.setEnabled(context, on)
        }
    )
}
