package com.nuvio.tv.core.player

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import com.nuvio.tv.livetv.data.MemoryPressure
import com.nuvio.tv.livetv.data.PlaybackMemory
import com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import com.nuvio.tv.ui.screens.player.RedirectPinningDataSource
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/**
 * Load Before Play: while a title's page is open, the first seconds of the video Play would start are read into
 * memory (its header, its index and the picture from where you left off), over the player's own connection. The
 * player gets those bytes first and goes on over the network from there ([EarlyVideoSource]).
 *
 * One video at a time. Dropped when the page closes, another video plays, or memory runs short.
 */
@OptIn(UnstableApi::class)
internal object EarlyVideo {
    /** How much is read: [ms] of video, never more than [bytes]. */
    data class Amount(val ms: Long, val bytes: Long)

    private class Held(val url: String, val headers: Map<String, String>, val startMs: Long, val network: DataSource.Factory, room: Long) {
        val bytes = EarlyVideoBytes(room)
        var loading: Job? = null
        var used = false
    }

    private const val TAG = "EarlyVideo"
    private const val KEEP_AFTER_LEAVING_MS = 20_000L
    private const val KEEP_AFTER_USE_MS = 30_000L
    private const val KEEP_UNUSED_MS = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var held: Held? = null
    private var dropping: Job? = null
    private var watching = false

    /**
     * Starts reading [url] from [startMs], in place of whatever was held. Does nothing where it shouldn't (see
     * [amountFor]). [onDead] is called when the server says the video isn't there.
     */
    fun load(context: Context, url: String, rawHeaders: Map<String, String>?, filename: String?, startMs: Long, onDead: () -> Unit = {}) {
        val app = context.applicationContext
        val headers = PlayerMediaSourceFactory.sanitizeHeaders(rawHeaders)
        if (!suits(url, filename)) return drop()
        val amount = amountFor(app) ?: return drop()
        synchronized(this) {
            held?.let { if (!it.used && it.url == url && it.headers == headers && it.startMs == startMs) { dropLater(KEEP_UNUSED_MS); return } }
            drop()
            Held(url, headers, startMs, RedirectPinningDataSource.Factory(
                PlayerPlaybackNetworking.createDataSourceFactory(app, headers), url, headers), amount.bytes
            ).also { video ->
                held = video
                watchMemory()
                dropLater(KEEP_UNUSED_MS)
                video.loading = scope.launch(Dispatchers.IO) { fill(video, amount, onDead) }
            }
        }
    }

    private suspend fun fill(video: Held, amount: Amount, onDead: () -> Unit) {
        val began = SystemClock.elapsedRealtime()
        val loadedMs = runCatching { runInterruptible { read(video, amount) } }
        Log.i(TAG, "read ${video.bytes.size() shr 10} KB, ${loadedMs.getOrNull() ?: "part"} ms of video from ${video.startMs} " +
            "in ${SystemClock.elapsedRealtime() - began} ms${loadedMs.exceptionOrNull()?.let { " (${it.javaClass.simpleName})" }.orEmpty()}")
        val answer = generateSequence(loadedMs.exceptionOrNull()) { it.cause }.take(8)
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        if (answer != null && SourceHealth.isDeadAnswer(answer)) onDead()
    }

    /** The page is no longer in front: either Play was pressed, and the player takes it in a moment, or it isn't needed. */
    @Synchronized
    fun leave() {
        if (held?.used == false) dropLater(KEEP_AFTER_LEAVING_MS)
    }

    @Synchronized
    fun drop() {
        dropping?.cancel()
        held?.loading?.cancel()
        held = null
    }

    /** The same connection the early bytes came over (it knows where the link leads), or null when there are none for [url]. */
    @Synchronized
    fun networkFor(url: String, headers: Map<String, String>): DataSource.Factory? = matching(url, headers)?.network

    /** [network] with the early bytes in front of it. Another video starting lets go of them. */
    @Synchronized
    fun inFrontOf(network: DataSource.Factory, url: String, headers: Map<String, String>): DataSource.Factory {
        val mine = matching(url, headers)
        if (mine == null) { drop(); return network }
        // What is still on its way is the player's to read now.
        mine.loading?.cancel()
        mine.used = true
        dropLater(KEEP_AFTER_USE_MS)
        Log.i(TAG, "player starts with ${mine.bytes.size() shr 10} KB")
        return EarlyVideoSource.Factory(network, url, mine.bytes)
    }

    private fun matching(url: String, headers: Map<String, String>) = held?.takeIf { it.url == url && it.headers == headers }

    private fun dropLater(ms: Long) {
        dropping?.cancel()
        val which = held
        dropping = scope.launch { delay(ms); synchronized(this@EarlyVideo) { if (held === which) { held?.loading?.cancel(); held = null } } }
    }

    private fun watchMemory() {
        if (watching) return
        watching = true
        scope.launch { MemoryPressure.events.collect { drop() } }
    }

    /** Reads as the player does: header and index, then the pictures and sound from the place it will start at. */
    private fun read(video: Held, amount: Amount): Long {
        val extractor = MediaExtractorCompat(DefaultExtractorsFactory(), EarlyVideoRecorder.Factory(video.network, video.bytes))
        try {
            extractor.setDataSource(Uri.parse(video.url), 0L)
            var picture = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                if (MimeTypes.isVideo(mime) && picture < 0) picture = i
                if (MimeTypes.isVideo(mime) || MimeTypes.isAudio(mime)) extractor.selectTrack(i)
            }
            if (picture < 0) return 0L
            if (video.startMs > 0) extractor.seekTo(video.startMs * 1_000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
            // From where it starts, not from the key picture before it, which can be seconds earlier.
            val from = maxOf(extractor.sampleTime, video.startMs * 1_000)
            var reached = from
            while (extractor.sampleTrackIndex >= 0) {
                if (extractor.sampleTrackIndex == picture) reached = maxOf(reached, extractor.sampleTime)
                if (reached - from >= amount.ms * 1_000 || video.bytes.isFull() || !extractor.advance()) break
            }
            return (reached - from) / 1_000
        } finally {
            extractor.release()
        }
    }

    /** Whether [load] would read this one now. */
    fun wouldLoad(context: Context, url: String, filename: String?): Boolean =
        suits(url, filename) && amountFor(context.applicationContext) != null

    /** A plain video file on the internet: not a playlist, and not this device's own Usenet or torrent server. */
    internal fun suits(url: String, filename: String?): Boolean {
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host == "::1" || host.startsWith("127.")) return false
        return listOfNotNull(uri.path, filename).none { name ->
            PLAYLISTS.any { name.endsWith(it, ignoreCase = true) }
        }
    }

    /** Null: not now (mobile data, or memory is short). Devices with 2 GB or less read less. */
    private fun amountFor(context: Context): Amount? {
        val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (network == null || network.isActiveNetworkMetered) return null
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val ram = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val runtime = Runtime.getRuntime()
        return amount(
            memoryShort = ram.lowMemory || ram.availMem <= ram.threshold,
            smallDevice = PlaybackMemory.constrained(MemoryBudget.isLowRamTier, manager.isLowRamDevice, ram.totalMem, ram.availMem, ram.threshold),
            roomInApp = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        )
    }

    internal fun amount(memoryShort: Boolean, smallDevice: Boolean, roomInApp: Long): Amount? {
        val wanted = if (smallDevice) SMALL else FULL
        return when {
            memoryShort -> null
            roomInApp >= wanted.bytes * 3 -> wanted
            roomInApp >= SMALL.bytes * 3 -> SMALL
            else -> null
        }
    }

    internal val FULL = Amount(ms = 5_000, bytes = 30L shl 20)
    internal val SMALL = Amount(ms = 2_000, bytes = 8L shl 20)
    private val PLAYLISTS = listOf(".m3u8", ".m3u", ".mpd", ".ism", ".iso")
}
