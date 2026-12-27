package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.nuvio.tv.core.player.EarlyAutoPlay
import com.nuvio.tv.core.player.PlainWebLink
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** Opens a source the way the player would and reads a little of it, to see that it answers and how fast it is. */
@OptIn(UnstableApi::class)
internal object SourceSpeedTest {
    /** [bitsPerSecond] is null when too little came to tell (a playlist, say). */
    data class Result(val answers: Boolean, val bitsPerSecond: Long?)

    private const val READ_BYTES = 6L * 1024 * 1024
    private const val READ_MS = 2_500L
    private const val ENOUGH_TO_TELL = 512 * 1024L
    private const val GIVE_UP_MS = 7_000L
    private const val ANSWER_MS = 5_000L

    suspend fun test(context: Context, url: String, headers: Map<String, String>): Result = withTimeoutOrNull(GIVE_UP_MS) {
        try {
            runInterruptible(Dispatchers.IO) { read(PlayerPlaybackNetworking.createDataSourceFactory(context, headers).createDataSource(), url) }
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (_: Exception) {
            Result(answers = false, bitsPerSecond = null)
        }
    } ?: Result(answers = false, bitsPerSecond = null)

    /**
     * Whether [stream] certainly won't play: its server doesn't answer, refuses, or sends a web page ("file removed").
     * Only plain web links and ones marked as ready are asked; opening any other could start a debrid download.
     */
    suspend fun isDead(context: Context, stream: Stream): Boolean {
        if (!PlainWebLink.isOne(stream) && !(EarlyAutoPlay.isReady(stream) && stream.clientResolve == null)) return false
        val url = stream.getStreamUrl()?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return false
        if (Uri.parse(url).host.orEmpty().let { it == "localhost" || it.startsWith("127.") }) return false
        val headers = PlayerMediaSourceFactory.sanitizeHeaders(stream.behaviorHints?.proxyHeaders?.request)
        return withTimeoutOrNull(ANSWER_MS) {
            try {
                runInterruptible(Dispatchers.IO) { !answers(PlayerPlaybackNetworking.createDataSourceFactory(context, headers).createDataSource(), url) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                true
            }
        } ?: true
    }

    internal fun answers(source: DataSource, url: String): Boolean {
        try {
            source.open(DataSpec(Uri.parse(url)))
            val type = source.responseHeaders.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value?.firstOrNull()
            return type?.startsWith("text/html", ignoreCase = true) != true && source.read(ByteArray(1), 0, 1) == 1
        } finally {
            runCatching { source.close() }
        }
    }

    internal fun read(source: DataSource, url: String, now: () -> Long = SystemClock::elapsedRealtime): Result {
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(url)).setLength(C.LENGTH_UNSET.toLong()).build())
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            val began = now()
            while (total < READ_BYTES && now() - began < READ_MS) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                total += count
            }
            val took = (now() - began).coerceAtLeast(1)
            val slow = took >= READ_MS
            return Result(answers = total > 0, bitsPerSecond = if (total >= ENOUGH_TO_TELL || slow) total * 8_000 / took else null)
        } finally {
            runCatching { source.close() }
        }
    }

    /** How much faster than needed: 1 is just enough. Null when it can't be told. */
    fun headroom(result: Result, sizeBytes: Long?, durationMs: Long): Double? {
        val speed = result.bitsPerSecond ?: return null
        if (sizeBytes == null || sizeBytes <= 0 || durationMs <= 0) return null
        return speed.toDouble() * durationMs / (sizeBytes * 8_000.0)
    }
}
