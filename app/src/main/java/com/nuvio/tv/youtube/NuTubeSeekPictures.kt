package com.nuvio.tv.youtube

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.asAndroidBitmap
import com.nuvio.tv.livetv.thumbs.SeekThumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The pictures over the seek bar for a nuTube video: YouTube's own (its storyboard), shown where Nuvio's seek
 * thumbnails go, so nothing has to be decoded on this device.
 */
internal class NuTubeSeekPictures private constructor(
    private val videoId: String,
    private val source: YouTubeStoryboardFrameSource
) : SeekThumbs.ReadyMade {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pictures = LruCache<Long, Bitmap>(24)
    private var job: Job? = null

    private fun slot(positionMs: Long) = positionMs / STEP_MS

    override fun frame(positionMs: Long): Bitmap? = pictures.get(slot(positionMs))

    override fun want(positionMs: Long) {
        val slot = slot(positionMs)
        if (pictures.get(slot) != null) return
        // Only where the seek is now matters; a sheet already being fetched is kept for the next picture.
        job?.cancel()
        job = scope.launch {
            val found = source.frameAt(positionMs, SeekThumbs.THUMB_W)?.asAndroidBitmap() ?: return@launch
            pictures.put(slot, found)
            SeekThumbs.pictureReady()
        }
    }

    override fun close() {
        scope.cancel()
        source.close()
        if (current === this) current = null
    }

    companion object {
        /** YouTube's pictures are 1 to 10 seconds apart, depending on the video's length. */
        private const val STEP_MS = 1_000L
        private var current: NuTubeSeekPictures? = null

        /** Uses [videoId]'s pictures for [owner]'s seek bar; asks YouTube for them if they didn't come with the video. */
        fun show(context: Context, owner: SeekThumbs.Owner, videoId: String) {
            if (current?.videoId == videoId) return
            val storyboard = YouTubeStoryboards.get(videoId)
            if (storyboard == null) {
                SeekThumbs.unsupported(owner, SeekThumbs.MSG_YOUTUBE)
                YouTubeStoryboards.ensure(videoId)
                return
            }
            val pictures = NuTubeSeekPictures(videoId, openYouTubeStoryboardFrameSource(context, storyboard, videoId))
            SeekThumbs.useReadyMade(owner, pictures)
            current = pictures
        }
    }
}
