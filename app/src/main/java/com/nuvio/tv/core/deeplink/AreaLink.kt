package com.nuvio.tv.core.deeplink

import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import java.net.URLDecoder
import java.net.URLEncoder

/** A link into Music, Live TV, nuTube or search. Every link is listed in docs/LINKS.md. */
sealed interface AreaLink {
    enum class Area { MAIN, MUSIC, NUTUBE, LIVE_TV }

    /** Opens [area]'s search with the results for [query]. */
    data class Search(val area: Area, val query: String) : AreaLink

    /** Plays a playlist, by its id or its name. */
    data class MusicPlaylist(val id: String) : AreaLink
    data class MusicSong(val id: String) : AreaLink
    /** Plays what [words] name; carries on with your music when they are empty. */
    data class MusicPlay(val words: String) : AreaLink

    /** A channel (its key, number or name) or a launcher row's game; the Live TV page when it names neither. */
    data class LiveTv(val url: String) : AreaLink

    data class NuTubeVideo(val id: String) : AreaLink
    data class NuTubePlaylist(val id: String) : AreaLink
    data class NuTubeChannel(val id: String) : AreaLink

    companion object {
        /** The link in [url], or null when it is another kind (a title, an add-on). */
        fun parse(url: String): AreaLink? {
            // Taken apart by hand: links typed into an automation often hold spaces, which java.net.URI refuses.
            val link = url.trim()
            if (!link.startsWith(SCHEME, ignoreCase = true)) return null
            val address = link.substring(SCHEME.length).substringBefore('#')
            val parts = address.substringBefore('?').split('/').map { decode(it.replace("+", "%2B")).trim() }.filter { it.isNotEmpty() }
            val query = address.substringAfter('?', "").split('&')
                .firstOrNull { it.startsWith("q=", ignoreCase = true) }?.let { decode(it.substring(2)).trim() }.orEmpty()
            val host = parts.firstOrNull()?.lowercase()
            val kind = parts.getOrNull(1)?.lowercase()
            val id = parts.drop(2).joinToString("/")
            fun search(area: Area) = Search(area, query).takeIf { query.isNotEmpty() }
            return when (host) {
                "search" -> search(Area.MAIN)
                "music" -> when (kind) {
                    "search" -> search(Area.MUSIC)
                    "play" -> MusicPlay(query)
                    "playlist" -> MusicPlaylist(id).takeIf { id.isNotEmpty() }
                    "song" -> MusicSong(id).takeIf { id.isNotEmpty() }
                    else -> null
                }
                "nutube" -> when (kind) {
                    "search" -> search(Area.NUTUBE)
                    "video" -> NuTubeVideo(id).takeIf { id.isNotEmpty() }
                    "playlist" -> NuTubePlaylist(id).takeIf { id.isNotEmpty() }
                    "channel" -> NuTubeChannel(id).takeIf { id.isNotEmpty() }
                    else -> null
                }
                "livetv" -> if (kind == "search") search(Area.LIVE_TV) else LiveTv(link.replace(" ", "%20"))
                else -> null
            }
        }

        /** The link a search (or "play …") sent by another app stands for, or null for any other intent. */
        fun of(intent: Intent?): String? {
            val words = intent?.getStringExtra(SearchManager.QUERY)?.trim().orEmpty()
            return when (intent?.action) {
                Intent.ACTION_SEARCH -> if (words.isEmpty()) null else "${SCHEME}search?q=${encode(words)}"
                MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> "${SCHEME}music/play?q=${encode(words)}"
                else -> null
            }
        }

        private const val SCHEME = "nuvio://"
        private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
        private fun decode(value: String) = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }
}
