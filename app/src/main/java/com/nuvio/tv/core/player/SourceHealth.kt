package com.nuvio.tv.core.player

import android.os.SystemClock
import com.nuvio.tv.data.local.BadStreamLinks
import com.nuvio.tv.domain.model.Stream
import java.util.concurrent.ConcurrentHashMap

/**
 * Sources that turned out dead or kept stopping a short while ago. They rest: Best quality, Best Match and the other
 * automatic picks take another one while there is one. Not a mark: the list still shows them, and it is forgotten
 * after [REST_MS] or when Nuvio closes, since a busy server is often fine again later.
 */
object SourceHealth {
    internal const val REST_MS = 2 * 60 * 60_000L

    private val restingUntil = ConcurrentHashMap<String, Long>()

    /** For tests. */
    internal var now: () -> Long = { SystemClock.elapsedRealtime() }

    fun rest(stream: Stream) = rest(BadStreamLinks.identityKeys(stream))

    fun rest(keys: Collection<String>) {
        val until = now() + REST_MS
        keys.forEach { if (it.isNotBlank()) restingUntil[it] = until }
    }

    fun isResting(stream: Stream): Boolean {
        if (restingUntil.isEmpty()) return false
        val time = now()
        return BadStreamLinks.identityKeys(stream).any { (restingUntil[it] ?: 0L) > time }
    }

    /** [streams] without the resting ones, or all of them when nothing else is left. */
    fun rested(streams: List<Stream>): List<Stream> =
        if (restingUntil.isEmpty()) streams else streams.filterNot(::isResting).ifEmpty { streams }

    /** The server's answer says the video isn't there, whoever asks: not found, gone, or the server itself is broken. */
    fun isDeadAnswer(code: Int): Boolean = code == 404 || code == 410 || code == 451 || code in 500..599

    internal fun clear() = restingUntil.clear()
}
