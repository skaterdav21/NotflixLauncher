package com.nuvio.app.features.trailer

import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

actual object TrailerPlaybackResolver {
    private val extractor by lazy { InAppYouTubeExtractor() }
    private val mutex = Mutex()
    private val recent = linkedMapOf<String, Pair<Long, TrailerPlaybackSource>>()

    actual suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource? {
        if (youtubeUrl.isBlank()) return null
        return mutex.withLock {
            val now = WatchProgressClock.nowEpochMs()
            recent[youtubeUrl]?.takeIf { now - it.first in 0..300_000L }?.let { return@withLock it.second }
            val source = extractor.extractPlaybackSource(youtubeUrl) ?: return@withLock null
            recent[youtubeUrl] = WatchProgressClock.nowEpochMs() to source
            if (recent.size > 12) recent.remove(recent.keys.first())
            source
        }
    }

    actual suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String? {
        if (youtubeUrl.isBlank()) return null
        return extractor.extractSingleUrl(youtubeUrl)
    }
}
