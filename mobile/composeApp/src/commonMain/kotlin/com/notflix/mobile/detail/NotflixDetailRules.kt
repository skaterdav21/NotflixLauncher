package com.notflix.mobile.detail

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo

/** Tabs inside the Notflix detail screen, in the order they are shown. */
enum class NotflixDetailTab { EPISODES, SIMILAR, TRAILERS }

/** Pure rules of the Notflix detail screen, kept apart from Compose so they can be tested. */
object NotflixDetailRules {
    /** Only the tabs that have something to show; films never get "Episodios". */
    fun tabs(hasEpisodes: Boolean, hasSimilar: Boolean, hasTrailers: Boolean): List<NotflixDetailTab> = buildList {
        if (hasEpisodes) add(NotflixDetailTab.EPISODES)
        if (hasSimilar) add(NotflixDetailTab.SIMILAR)
        if (hasTrailers) add(NotflixDetailTab.TRAILERS)
    }

    /** A saved tab that no longer exists falls back to the first one. */
    fun selectedTab(saved: String?, available: List<NotflixDetailTab>): NotflixDetailTab? =
        available.firstOrNull { it.name == saved } ?: available.firstOrNull()

    /** Season shown first: the one being watched, else season 1, else the first there is. */
    fun initialSeason(seasons: List<Int>, preferred: Int?): Int? =
        preferred?.takeIf { it in seasons } ?: seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull()

    /** Seasons that count as such for the "3 temporadas" line: specials (season 0) are left out. */
    fun seasonCount(seasons: Collection<Int>): Int = seasons.count { it > 0 }

    /** First four digits of the release text: "2024", "2022–" and "2024-05-01" all give the year. */
    fun year(meta: MetaDetails): String? =
        meta.releaseInfo?.trim()?.take(4)?.takeIf { text -> text.length == 4 && text.all { it.isDigit() } }

    fun episodeTitle(video: MetaVideo): String {
        val number = video.episode
        val title = video.title.trim()
        return when {
            number != null && title.isNotEmpty() -> "$number. $title"
            number != null -> number.toString()
            else -> title
        }
    }

    /** Names for the "Reparto:" line. */
    fun castLine(meta: MetaDetails, limit: Int = 4): String? =
        meta.cast.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct().take(limit)
            .takeIf { it.isNotEmpty() }?.joinToString(", ")

    private fun names(values: List<String>, limit: Int): String? =
        values.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(limit)
            .takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** Names for the "Dirección:" line. */
    fun directorLine(meta: MetaDetails, limit: Int = 2): String? = names(meta.director, limit)

    /** Names for the "Creación:" line; only used when there is no director. */
    fun creatorLine(meta: MetaDetails, limit: Int = 2): String? =
        if (directorLine(meta) != null) null else names(meta.writer, limit)

    /** Text handed to the share sheet: the name and, when the title has an IMDb id, its page. */
    fun shareText(meta: MetaDetails): String {
        val imdb = listOfNotNull(meta.imdbId, meta.id).map { it.trim() }
            .firstOrNull { id -> id.startsWith("tt") && id.drop(2).isNotEmpty() && id.drop(2).all { it.isDigit() } }
        return if (imdb != null) "${meta.name} — https://www.imdb.com/title/$imdb/" else meta.name
    }

    /** Two panes (data left, tabs right) when the window is wider than tall and there are tabs. */
    fun useTwoPanes(widthDp: Float, heightDp: Float, tabCount: Int): Boolean = widthDp > heightDp && tabCount > 0
}
