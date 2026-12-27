package com.nuvio.tv.youtube

import android.os.SystemClock
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.compose.AsyncImage
import com.nuvio.tv.music.InAppMusic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** What the window's picture does next to come together with the sound. */
internal enum class PictureStep { WAIT, JUMP, GO }

/** So far apart nobody sees it; from [APART_MS] on, a picture that plays is brought together again. */
private const val TOGETHER_MS = 400L
private const val APART_MS = 1_000L

/** How far ahead of the sound the picture jumps. After a jump that came too late: as far as that one took ([nextLead]). */
internal const val FIRST_LEAD_MS = 1_000L
internal const val MOST_LEAD_MS = 4_000L

/** The last jump was ready after [took] ms: the next one goes that far ahead, and a little more. */
internal fun nextLead(took: Long): Long = (took + 500L).coerceIn(FIRST_LEAD_MS, MOST_LEAD_MS)

/**
 * The picture stands ready at [picture], the sound is at [sound]. It waits there for the sound to arrive and then goes.
 * It used to chase the sound instead: each jump took longer than the sound needed to get away again, so the window
 * showed a still for six seconds.
 */
internal fun pictureStep(sound: Long, picture: Long, soundPlays: Boolean): PictureStep {
    val ahead = picture - sound
    return when {
        !soundPlays -> if (ahead in -TOGETHER_MS..TOGETHER_MS) PictureStep.GO else PictureStep.JUMP
        ahead < -TOGETHER_MS -> PictureStep.JUMP
        ahead <= FRAME_MS -> PictureStep.GO
        // The sound was sent back to an earlier place.
        ahead > MOST_LEAD_MS * 2 -> PictureStep.JUMP
        else -> PictureStep.WAIT
    }
}

private const val FRAME_MS = 60L

/**
 * [videoId]'s picture for the picture-in-picture window ([com.nuvio.tv.launcher.PipWindowHost]), kept at the
 * background sound's position. The sound stays with the background player ([NuTubeBackground]), which keeps Now
 * Playing, the remote's play/pause and the saved position as they are; this is a muted picture that follows it.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NuTubeWindowPicture(videoId: String) {
    if (NuTubeLiveWindow.videoId == videoId) { NuTubeLivePicture(videoId); return }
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
    var drawn by remember(videoId) { mutableStateOf(false) }
    var shape by remember(videoId) { mutableStateOf(16f / 9f) }
    // Its picture runs with the sound: until then the still covers it.
    var together by remember(videoId) { mutableStateOf(false) }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn = true }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height
            }
        })
        onDispose { player.release() }
    }
    LaunchedEffect(player) {
        val playable = NuTubeStreamRefresh.lookup(videoId)?.getOrNull() ?: return@LaunchedEffect
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(playable.headers)
        player.setMediaSource(
            DefaultMediaSourceFactory(http).createMediaSource(
                MediaItem.Builder().setUri(playable.url).setMimeType(MimeTypes.APPLICATION_MPD).build()
            )
        )
        var lead = FIRST_LEAD_MS
        // The sound isn't there yet when the window opens: it starts where the video stopped.
        val from = InAppMusic.currentPositionMs().takeIf { it > 0L } ?: NuTubeBackground.startedAt(videoId)
        var jumped = SystemClock.elapsedRealtime()
        player.seekTo(from + lead)
        player.prepare()
        // Runs beside the sound: until then it stands still, waiting for it.
        var beside = false
        // Follow the sound: play and pause with it at once.
        launch { InAppMusic.state.collect { player.playWhenReady = beside && it.isPlaying } }
        while (isActive) {
            val sound = InAppMusic.currentPositionMs()
            val playing = InAppMusic.state.value.isPlaying
            if (sound <= 0L || player.playbackState != Player.STATE_READY) {
                delay(50L)
                continue
            }
            if (jumped > 0L) {
                lead = nextLead(SystemClock.elapsedRealtime() - jumped)
                jumped = 0L
            }
            if (beside) {
                if (abs(sound - player.currentPosition) <= APART_MS) {
                    delay(1_000L)
                    continue
                }
                beside = false
                player.playWhenReady = false
            }
            when (pictureStep(sound, player.currentPosition, playing)) {
                PictureStep.WAIT -> delay(50L)
                PictureStep.JUMP -> {
                    player.seekTo(if (playing) sound + lead else sound)
                    jumped = SystemClock.elapsedRealtime()
                    delay(50L)
                }
                PictureStep.GO -> {
                    beside = true
                    player.playWhenReady = playing
                    if (drawn) together = true else {
                        // Its first picture is a moment away.
                        withTimeoutOrNull(1_000L) { snapshotFlow { drawn }.first { it } }
                        together = true
                    }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { // theme-check: ok: behind a video
        AndroidView(
            factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
            modifier = Modifier.aspectRatio(shape, matchHeightConstraintsFirst = shape < 16f / 9f)
        )
    }
    // The video's still until its picture is there, instead of an empty window: the last one the player showed, when the
    // video came from there (NuTubeHandoff).
    LaunchedEffect(together) { if (together) NuTubeHandoff.frameDone(videoId) }
    if (together) return
    val last = NuTubeHandoff.frameFor(videoId)
    if (last != null) Image(last, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().background(Color.Black)) // theme-check: ok: behind a video
    else AsyncImage("https://i.ytimg.com/vi/$videoId/hqdefault.jpg", contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}
