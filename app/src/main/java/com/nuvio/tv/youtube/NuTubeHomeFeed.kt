package com.nuvio.tv.youtube

import android.content.Context
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import java.util.concurrent.ConcurrentHashMap

/** A video for a nuTube row on Nuvio's Home screen. */
data class NuTubeHomeVideo(
    val videoId: String,
    val title: String,
    val channel: String?,
    /** Views and upload time, as YouTube words them. */
    val details: String?,
    val thumbnail: String?,
    val isLive: Boolean
)

/**
 * What nuTube rows on Nuvio's Home screen show (added from Reorder Home Catalogs): your recommendations, the
 * newest from your subscriptions, your history or one of YouTube's topic feeds (Live, Music, Gaming, News, Sports), read straight from the YouTube engine. Kept for a while, so Home coming back
 * doesn't ask YouTube again. Shorts, hidden channels and hidden words are left out, as on the nuTube page.
 */
object NuTubeHomeFeed {
    const val RECOMMENDED = "home"
    const val SUBSCRIPTIONS = "subscriptions"
    const val HISTORY = "history"
    const val LIVE = "live"
    const val MUSIC = "music"
    const val GAMING = "gaming"
    const val NEWS = "news"
    const val SPORTS = "sports"
    private const val FRESH_MS = 30 * 60 * 1000L
    private const val MAX_VIDEOS = 30

    private val cache = ConcurrentHashMap<String, Pair<Long, List<NuTubeHomeVideo>>>()

    /** The cached row for [source], if any (shown at once while a fresh one loads). */
    fun cached(source: String): List<NuTubeHomeVideo> = cache[source]?.second.orEmpty()

    /** The row for [source]. Blocking (network); call off the main thread. Empty when signed out or on failure. */
    fun load(context: Context, source: String): List<NuTubeHomeVideo> {
        cache[source]?.takeIf { System.currentTimeMillis() - it.first < FRESH_MS }?.let { return it.second }
        val videos = runCatching {
            val engine = YouTubeAccountScopes.engine(context, AccountScope.ONETUBE)
            if ((source == SUBSCRIPTIONS || source == HISTORY) && !engine.signInService.isSigned) return@runCatching emptyList()
            val content = engine.contentService
            val items = when (source) {
                SUBSCRIPTIONS -> content.subscriptionsObserve.blockingFirst()?.mediaItems.orEmpty()
                HISTORY -> content.historyObserve.blockingFirst()?.mediaItems.orEmpty()
                LIVE -> content.liveObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
                MUSIC -> content.musicObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
                GAMING -> content.gamingObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
                NEWS -> content.newsObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
                SPORTS -> content.sportsObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
                else -> content.homeObserve.blockingFirst().orEmpty().flatMap { it.mediaItems.orEmpty() }
            }
            val hiddenChannels = YouTubeSettings.hiddenChannels(context).mapTo(HashSet()) { it.first }
            val words = YouTubeSettings.hiddenKeywords(context).map { it.lowercase() }
            items.mapNotNull { toVideo(it, hiddenChannels, words) }.distinctBy { it.videoId }.take(MAX_VIDEOS)
        }.getOrDefault(emptyList())
        if (videos.isNotEmpty()) cache[source] = System.currentTimeMillis() to videos
        return videos.ifEmpty { cached(source) }
    }

    private fun toVideo(i: MediaItem, hiddenChannels: Set<String>, words: List<String>): NuTubeHomeVideo? {
        val id = i.videoId ?: return null
        if (i.type == MediaItem.TYPE_CHANNEL || i.type == MediaItem.TYPE_PLAYLIST || i.isShorts) return null
        if (i.channelId != null && i.channelId in hiddenChannels) return null
        if (words.isNotEmpty()) {
            val text = "${i.title.orEmpty()} ${i.author.orEmpty()}".lowercase()
            if (words.any { it in text }) return null
        }
        return NuTubeHomeVideo(
            videoId = id,
            title = i.title.orEmpty(),
            channel = i.author,
            details = i.secondTitle?.toString()?.takeIf { it.isNotBlank() && it != i.author },
            thumbnail = i.cardImageUrl,
            isLive = i.isLive
        )
    }
}
