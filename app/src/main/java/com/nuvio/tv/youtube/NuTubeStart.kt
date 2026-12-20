package com.nuvio.tv.youtube

import kotlinx.coroutines.Deferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Opens the player the moment a nuTube video is picked, as SmartTube does, while its stream is still being looked up.
 *
 * The browse page starts the lookup and hands it over here, then opens the player with [address] in place of a
 * stream URL. The player shows its spinner and waits on [await] for the real links, so the page change, the player's
 * set-up and YouTube's answer overlap instead of following one another.
 */
object NuTubeStart {
    private const val SCHEME = "nutube:"
    private val pending = ConcurrentHashMap<String, Deferred<Result<YtPlayable>>>()

    /** The stand-in stream address the player is opened with. */
    fun address(videoId: String): String = SCHEME + videoId

    /** The video behind a stand-in address, or null for a real stream URL. */
    fun videoIdOf(url: String?): String? = url?.takeIf { it.startsWith(SCHEME) }?.removePrefix(SCHEME)?.takeIf { it.isNotBlank() }

    /** Hands [lookup] for [videoId] to the player that is about to open. */
    fun hand(videoId: String, lookup: Deferred<Result<YtPlayable>>) {
        pending[videoId] = lookup
    }

    /**
     * The links for [videoId]: the lookup handed over, or a new one when there is none (the app was restored onto
     * the player). Null when nothing could look it up.
     */
    suspend fun await(videoId: String): Result<YtPlayable>? =
        pending.remove(videoId)?.await() ?: OneTubeStreamRefresh.lookup(videoId)
}
