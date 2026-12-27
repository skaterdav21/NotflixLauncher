package com.nuvio.tv.youtube

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Channels' round pictures, for the cards on a phone. YouTube's TV feeds, which the engine reads, leave them out, so
 * each comes from the details of one of the channel's videos, once, and is kept by the channel's name.
 */
internal object NuTubeChannelPictures {
    data class Channel(val id: String?, val picture: String?)

    private const val PREFS = "nutube_channel_pictures"
    private const val MAX = 400
    /** A card this long on screen asks for its channel's picture; one flung past doesn't. */
    private const val REST_MS = 500L

    private val known = mutableStateMapOf<String, Channel>()
    private val oneAtATime = Mutex()
    @Volatile private var loaded = false

    private fun key(name: String) = name.trim().lowercase()
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What is known of the channel called [name]; read while drawing, it redraws once the picture is found. */
    fun of(name: String): Channel? = known[key(name)]

    fun put(context: Context, name: String, id: String?, picture: String?) {
        if (name.isBlank()) return
        val channel = Channel(id, picture)
        if (known.put(key(name), channel) == channel || picture.isNullOrBlank()) return // Without a picture it is asked for again next time
        val saved = prefs(context)
        val edit = saved.edit()
        if (saved.all.size >= MAX) edit.clear()
        edit.putString(key(name), "${id.orEmpty()}\t$picture").apply()
    }

    private suspend fun load(context: Context) {
        if (loaded) return
        val saved = withContext(Dispatchers.IO) { prefs(context).all }
        saved.forEach { (name, value) ->
            val (id, picture) = (value as? String)?.split('\t', limit = 2)?.takeIf { it.size == 2 } ?: return@forEach
            if (name !in known) known[name] = Channel(id.ifBlank { null }, picture)
        }
        loaded = true
    }

    /** Finds the picture of [name], the channel of [item]. Leaving the screen cancels it. */
    suspend fun find(viewModel: YouTubeViewModel, item: YtItem, name: String) {
        load(viewModel.context)
        val videoId = item.videoId ?: return
        if (of(name) != null) return
        delay(REST_MS)
        oneAtATime.withLock {
            if (of(name) != null) return
            val details = withContext(Dispatchers.IO) { runCatching { viewModel.service.mediaItemService.getMetadata(videoId) }.getOrNull() }
            put(viewModel.context, name, details?.channelId ?: item.channelId, details?.authorImageUrl)
        }
    }
}
