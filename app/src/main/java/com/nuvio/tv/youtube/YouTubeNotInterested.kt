package com.nuvio.tv.youtube

import android.content.Context

/**
 * Videos you marked "Not interested", kept on this TV so they stay off nuTube's pages.
 *
 * YouTube's own "Not interested" needs a token that it leaves off some cards (live streams, many shelves), and the
 * menu used to answer those with "This card can't be removed." Now the card goes either way: YouTube is told when it
 * gave a token, and the video is kept here. The newest [MAX] are kept.
 */
internal object YouTubeNotInterested {
    private const val PREFS = "nutube_not_interested"
    private const val KEY_IDS = "video_ids"
    private const val MAX = 500

    @Volatile private var cache: LinkedHashSet<String>? = null

    private fun ids(context: Context): LinkedHashSet<String> = cache ?: synchronized(this) {
        cache ?: LinkedHashSet(
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .also { NuTubeOldNames.moveNotInterested(context.applicationContext, it, KEY_IDS) }
                .getString(KEY_IDS, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        ).also { cache = it }
    }

    fun contains(context: Context, videoId: String): Boolean = videoId in ids(context)

    fun add(context: Context, videoId: String) = synchronized(this) {
        val next = LinkedHashSet(ids(context)).apply { remove(videoId); add(videoId) }
        while (next.size > MAX) next.remove(next.first())
        cache = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_IDS, next.joinToString(",")).apply()
    }
}
