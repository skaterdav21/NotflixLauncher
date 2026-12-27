package com.nuvio.tv.youtube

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.compose.AsyncImage

/**
 * A live nuTube video in the small window. Music's background player, which has the sound of any other video there
 * ([NuTubeBackground]), can't play a live one, so the window plays its picture and its sound itself.
 */
object NuTubeLiveWindow {
    /** The live video in the window, or null. */
    var videoId by mutableStateOf<String?>(null)
        private set
    /** Wanted playing: the window's Play and Pause, and Android taking the sound away for something else. */
    var playing by mutableStateOf(false)
        internal set

    fun toggle() { playing = !playing }

    internal fun open(id: String, plays: Boolean) { videoId = id; playing = plays }
    internal fun close() { videoId = null; playing = false }

    /** What [url] is, as the player can't always tell from its address. */
    internal fun mimeOf(url: String): String? = when {
        ".m3u8" in url || "/hls_" in url -> MimeTypes.APPLICATION_M3U8
        ".mpd" in url || "/dash/" in url -> MimeTypes.APPLICATION_MPD
        else -> null
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NuTubeLivePicture(videoId: String) {
    val context = LocalContext.current
    var drawn by remember(videoId) { mutableStateOf(false) }
    var shape by remember(videoId) { mutableStateOf(16f / 9f) }
    var failed by remember(videoId) { mutableStateOf(0) }
    val player = remember(videoId) {
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        ExoPlayer.Builder(context.applicationContext).setAudioAttributes(sound, true).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(854, 480).build()
        }
    }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { drawn = true }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height
            }
            // Something else took the sound for good: the window shows it as paused.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) NuTubeLiveWindow.playing = false
            }
            override fun onPlayerError(error: PlaybackException) { failed++ }
        })
        onDispose { player.release() }
    }
    LaunchedEffect(player, failed) {
        // Fell too far behind the broadcast, or its links ran out: once more from now, then with new links.
        if (failed > MAX_TRIES) return@LaunchedEffect
        val playable = (if (failed > 1) NuTubeStreamRefresh.refresh(videoId) else NuTubeStreamRefresh.lookup(videoId)?.getOrNull())
            ?: return@LaunchedEffect
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(playable.headers)
        player.setMediaSource(
            DefaultMediaSourceFactory(http).createMediaSource(
                MediaItem.Builder().setUri(playable.url).setMimeType(NuTubeLiveWindow.mimeOf(playable.url)).build()
            )
        )
        player.prepare()
    }
    // Paused for a while, it goes on from what is live now, not from where it stood.
    LaunchedEffect(player, NuTubeLiveWindow.playing) {
        if (NuTubeLiveWindow.playing && drawn) player.seekToDefaultPosition()
        player.playWhenReady = NuTubeLiveWindow.playing
    }
    // The window is not on screen: nothing is left to say where the sound comes from.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.playWhenReady = false }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { player.playWhenReady = NuTubeLiveWindow.playing }

    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { // theme-check: ok: behind a video
        AndroidView(
            factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
            modifier = Modifier.aspectRatio(shape, matchHeightConstraintsFirst = shape < 16f / 9f)
        )
    }
    LaunchedEffect(drawn) { if (drawn) NuTubeHandoff.frameDone(videoId) }
    if (drawn) return
    val last = NuTubeHandoff.frameFor(videoId)
    if (last != null) Image(last, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().background(Color.Black)) // theme-check: ok: behind a video
    else AsyncImage("https://i.ytimg.com/vi/$videoId/hqdefault.jpg", contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

private const val MAX_TRIES = 3
