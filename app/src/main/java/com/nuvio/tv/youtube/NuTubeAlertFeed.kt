package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem

/** What phone notifications (alerts/) read from nuTube. Blocking (network): call off the main thread. */
object NuTubeAlertFeed {
    data class Video(val id: String, val title: String, val channelId: String?, val channel: String?)

    private fun signedIn(context: Context) =
        YouTubeAccountScopes.engine(context, AccountScope.NUTUBE).takeIf { it.signInService.isSigned }

    /** The newest videos of the channels subscribed to, newest first; null when signed out or YouTube didn't answer. */
    fun newest(context: Context): List<Video>? = runCatching {
        val engine = signedIn(context) ?: return null
        val list = engine.contentService.subscriptionsObserve.blockingFirst()?.mediaItems ?: return null
        val hidden = YouTubeSettings.hiddenChannels(context).mapTo(HashSet()) { it.first }
        val words = YouTubeSettings.hiddenKeywords(context).map { it.lowercase() }
        list.mapNotNull { i -> video(i)?.takeIf { it.channelId !in hidden && words.none { w -> w in "${it.title} ${it.channel}".lowercase() } } }
            .distinctBy { it.id }
    }.onFailure { Log.w("NuTubeAlertFeed", "no subscriptions", it) }.getOrNull()

    private fun video(i: MediaItem): Video? {
        val id = i.videoId ?: return null
        if (i.type == MediaItem.TYPE_CHANNEL || i.type == MediaItem.TYPE_PLAYLIST || i.isShorts || i.isUpcoming) return null
        return Video(id, i.title.orEmpty(), i.channelId, i.author?.substringBefore(" • "))
    }

    /** The channels subscribed to, id to name, by name; null when signed out or YouTube didn't answer. */
    fun channels(context: Context): List<Pair<String, String>>? = runCatching {
        val engine = signedIn(context) ?: return null
        engine.contentService.subscribedChannelsByNameObserve.blockingFirst()?.mediaItems
            ?.mapNotNull { i -> i.channelId?.let { it to i.title.orEmpty() } }
            ?.filter { it.second.isNotBlank() }?.distinctBy { it.first }?.sortedBy { it.second.lowercase() }
    }.onFailure { Log.w("NuTubeAlertFeed", "no channels", it) }.getOrNull()
}
