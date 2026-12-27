package com.nuvio.tv.youtube

import com.nuvio.tv.livetv.ondemand.CatalogDownloadSource
import com.nuvio.tv.livetv.ondemand.VideoStreamPart
import kotlinx.coroutines.delay

/** New links for a nuTube video that is being downloaded, when YouTube refuses the ones it has (HTTP 403). */
internal object NuTubeDownloadLinks {
    /** How often one download gets new links before it gives up. */
    const val MAX_RENEWALS = 2
    private const val AGAIN_MS = 10_000L

    /**
     * [old]'s video in the same quality with links that work now, or null when nuTube isn't open or has none. Links refused
     * before their time are the client's fault, which is skipped from then on; ones that ran out are nobody's.
     */
    suspend fun renew(old: CatalogDownloadSource.YouTube, nowMs: Long = System.currentTimeMillis()): CatalogDownloadSource.YouTube? {
        if (!expired(old.video.url, nowMs)) NuTubeStreamRefresh.refuse(old.client)
        // YouTube not answering in time is no reason to give the download up: asked once more.
        val choices = NuTubeStreamRefresh.downloadChoices(old.videoId)
            ?: run { delay(AGAIN_MS); NuTubeStreamRefresh.downloadChoices(old.videoId) }
        return choices?.firstOrNull { it.height == old.height }?.source
    }

    /** YouTube writes the time a link runs out in it ("expire=1766772000", in seconds). */
    fun expired(url: String, nowMs: Long): Boolean =
        Regex("[?&/]expire[=/](\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull()?.let { it * 1_000L <= nowMs } == true

    /** Whether what was downloaded of [old] goes on with [new]: the same file, as far as its size says. */
    fun sameFile(old: VideoStreamPart, new: VideoStreamPart): Boolean = old.bytes > 0 && old.bytes == new.bytes
}
