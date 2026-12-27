package com.nuvio.tv.core.player

import com.nuvio.tv.domain.model.Stream

/**
 * A link that is just a video file on some website: it plays as soon as it is opened. A debrid link that doesn't say
 * whether it is ready may play a "downloading" clip instead, so anything that hints at a debrid service or a torrent
 * isn't one.
 */
internal object PlainWebLink {
    fun isOne(stream: Stream): Boolean {
        val url = stream.getStreamUrl() ?: return false
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return false
        if (stream.clientResolve != null || stream.debridCacheStatus != null || stream.debridResolved) return false
        if (stream.isUsenet() || stream.serverTarget != null || stream.getEffectiveInfoHash() != null) return false
        val said = listOfNotNull(stream.addonName, stream.name, stream.title, stream.description, stream.behaviorHints?.bingeGroup, url)
        return said.none { SERVICE.containsMatchIn(it) || TAG.containsMatchIn(it) || HASH.containsMatchIn(it) }
    }

    private val SERVICE = Regex(
        "debrid|premiumize|torbox|offcloud|put\\.?io|seedr|pikpak|stremthru|torrent|torrentio|comet|mediafusion|jackett|aiostreams|usenet|nzb",
        RegexOption.IGNORE_CASE
    )
    /** "[RD+]", "[TB download]", "[PM ...]" */
    private val TAG = Regex("""\[(RD|AD|PM|DL|TB|OC|ED|PP|PKP|SR|ST|DR)\b[^\]]{0,12}]""")
    /** A torrent's hash in the address. */
    private val HASH = Regex("(?<![0-9a-fA-F])[0-9a-fA-F]{40}(?![0-9a-fA-F])")
}
