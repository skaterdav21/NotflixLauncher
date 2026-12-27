package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import com.nuvio.tv.livetv.calendar.CalendarRepository.Candidate
import com.nuvio.tv.livetv.calendar.CalendarRepository.LiveTitle
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.isSeries
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tmdbOf
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tvmazeOf
import androidx.annotation.StringRes

internal fun CalendarRepository.liveKey(p: EpgProgram, ch: com.nuvio.tv.livetv.model.LiveChannel?): String =
    com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(p, ch).lowercase() + "|" + (p.year ?: "")
/** Already worked out (no waiting): null when not known yet. */
fun CalendarRepository.knownLiveTitle(p: EpgProgram, ch: com.nuvio.tv.livetv.model.LiveChannel?): Pair<LiveTitle?, Boolean> {
    val m = liveMemo[liveKey(p, ch)] ?: return null to false
    return m.first to true
}
/**
 * Works out what the guide's show is, by its name on TMDB (the guide's own hints, like an
 * episode number or "Movie", help). A long show the guide calls a movie counts as a movie even
 * when TMDB doesn't know it (its airing can still go on the Calendar).
 */
suspend fun CalendarRepository.liveTitle(p: EpgProgram, ch: com.nuvio.tv.livetv.model.LiveChannel?): LiveTitle? {
    val key = liveKey(p, ch)
    liveMemo[key]?.let { (v, at) -> if (v != null || System.currentTimeMillis() - at < 6 * CalendarSources.HOUR) return v }
    val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(p, ch)
    val hintKind = when (hint?.kind) {
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.MOVIE -> "movie"
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES -> "series"
        else -> null
    }
    val query = com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(p, ch)
    val hit = runCatching { sources.findTitle(query, hintKind, hint?.strong == true, p.year) }.getOrNull()
    val clean = com.nuvio.tv.livetv.ui.titleMarks(p.title).title
    val title = when {
        hit != null -> LiveTitle(hit.kind, if (hit.kind == "series") (hit.imdb ?: "tmdb:${hit.tmdbId}") else null, hit.name, hit.imdb, hit.poster)
        hintKind == "movie" -> LiveTitle("movie", null, clean, null, null)
        else -> null
    }
    liveMemo[key] = title to System.currentTimeMillis()
    return title
}
/** Whether the bell is on for this show (the show followed) or this movie's airing. */
fun CalendarRepository.isLiveBellOn(t: LiveTitle, p: EpgProgram, ch: com.nuvio.tv.livetv.model.LiveChannel?): Boolean = when (t.kind) {
    "series" -> t.followId != null && (isFollowed(t.followId) || (t.imdb != null && isFollowed(t.imdb)))
    else -> ch != null && follows.value.any { it.id == CalendarFollow.airingId(ch.key, p.startMs) }
}
/** Rings or un-rings the bell from Live TV. Returns a message to show. */
suspend fun CalendarRepository.toggleLiveBell(t: LiveTitle, p: EpgProgram, ch: com.nuvio.tv.livetv.model.LiveChannel?): String {
    if (t.kind == "series") {
        val id = t.followId ?: return text(R.string.iptv_calendar_cant_find_to_follow, t.name)
        val existing = follows.value.firstOrNull { it.id == id || (t.imdb != null && (it.id == t.imdb || it.imdbId == t.imdb)) }
        val on = toggleFollow(existing ?: CalendarFollow(id = id, type = "series", name = t.name, poster = t.poster, imdbId = t.imdb))
        return if (on) text(R.string.iptv_calendar_bell_on_notice, t.name) else text(R.string.iptv_calendar_bell_off_notice, t.name)
    }
    if (ch == null) return text(R.string.iptv_calendar_cant_tell_channel)
    if (p.stopMs <= System.currentTimeMillis()) return text(R.string.iptv_calendar_movie_aired)
    val id = CalendarFollow.airingId(ch.key, p.startMs)
    val existing = follows.value.firstOrNull { it.id == id }
    val on = toggleFollow(existing ?: CalendarFollow(
        id = id, type = CalendarFollow.TYPE_AIRING, name = t.name, poster = t.poster, imdbId = t.imdb,
        channelKey = ch.key, channelName = ch.name, startMs = p.startMs, stopMs = p.stopMs
    ))
    return if (on) text(R.string.iptv_calendar_on_calendar, t.name, ch.name) else text(R.string.iptv_calendar_off_calendar, t.name)
}

// ------------------------------------------------------------------ show pages
/**
 * A show's next episode (and when its coming ones air) for its details page. Uses what the
 * Calendar already knows; otherwise looks the show up (kept for later).
 */
suspend fun CalendarRepository.showInfo(id: String, imdbId: String?, type: String): CalendarShowInfo? {
    if (!isSeries(type)) return null
    val imdb = imdbId ?: id.takeIf { it.startsWith("tt") }
    val memoKey = imdb ?: id
    infoMemo[memoKey]?.let { (at, v) -> if (System.currentTimeMillis() - at < 10 * 60_000L) return v }
    val info = runCatching {
        val tvmId = tvmazeOf(id) ?: sources.tvmazeId(imdb, tmdbOf(id)) ?: return@runCatching null
        var data = sources.cachedShow(tvmId)
        if (data == null || stale(data)) data = sources.fetchShow(tvmId) ?: data
        data ?: return@runCatching null
        val now = System.currentTimeMillis()
        fun whenOf(e: CalendarSources.Episode) = e.airMs ?: e.airDate?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        val upcoming = data.episodes.filter { (whenOf(it) ?: 0L) > now - 2 * CalendarSources.HOUR }
            .sortedWith(compareBy<CalendarSources.Episode> { it.season }.thenBy { it.number })
        val next = upcoming.firstOrNull { e -> (whenOf(e) ?: 0L) > now - (e.runtime ?: 30) * 60_000L }
        val candidate = Candidate(id, "series", data.show.name, data.show.image, null, imdb ?: data.show.imdb, tmdbOf(id), null,
            mutableSetOf(), null)
        val nextEntry = next?.let { n ->
            episodesOf(candidate, data.copy(episodes = data.episodes.filter { it.season == n.season && it.number >= n.number }),
                null, settings.value, LocalDate.now().minusDays(1), LocalDate.now().plusYears(2)).firstOrNull()
        }?.let { withGuide(listOf(it), settings.value).first() }
        val status = when {
            next != null -> null
            data.show.status.equals("Ended", true) -> text(R.string.iptv_calendar_status_ended)
            data.show.status.equals("To Be Determined", true) -> text(R.string.iptv_calendar_status_waiting)
            data.show.status.equals("Running", true) -> text(R.string.iptv_calendar_status_running)
            data.show.status.equals("In Development", true) -> text(R.string.iptv_calendar_status_in_development)
            else -> null
        }
        CalendarShowInfo(nextEntry, status, upcoming.mapNotNull { e -> whenOf(e)?.let { (e.season to e.number) to it } }.toMap())
    }.getOrNull()
    infoMemo[memoKey] = System.currentTimeMillis() to info
    return info
}
/** A movie's release dates (theaters, at home, disc), for its details page. */
internal suspend fun CalendarRepository.movieDates(id: String, imdbId: String?): CalendarSources.MovieDates? = runCatching {
    sources.movieDates(imdbId ?: id.takeIf { it.startsWith("tt") }, tmdbOf(id), settings.value.calendarCountry.ifBlank { "US" })
}.getOrNull()

// ------------------------------------------------------------------ Home
/** Home's new-episode cards and Upcoming row, from the Calendar. */
internal fun CalendarRepository.publishHome() {
    val s = settings.value
    val now = System.currentTimeMillis()
    val today = LocalDate.now()
    val entries = _state.value.entries.filter { it.kind == CalendarKind.EPISODE && it.contentId.startsWith("tt") }
    fun whenOf(e: CalendarEntry) = e.airMs ?: e.day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val released = if (!s.calendarNewEpisodeCards) emptyList() else entries
        .filter { it.followed && !it.watched && whenOf(it) <= now && !it.day.isBefore(today.minusDays(7)) }
        .groupBy { it.contentId }.map { (_, l) -> l.maxBy { whenOf(it) } }
    val upcoming = if (!s.calendarUpcomingRow) emptyList() else entries
        .filter { whenOf(it) > now && !it.day.isAfter(today.plusDays(7)) }
        .groupBy { it.contentId }.map { (_, l) -> l.minBy { whenOf(it) } }
    // Movies whose bell is rung, out to watch at home in the last two weeks (and not watched).
    val movies = if (!s.calendarNewEpisodeCards) emptyList() else _state.value.entries
        .filter { it.kind == CalendarKind.MOVIE && it.followed && CalendarTag.AT_HOME in it.tags && !it.watched &&
            !it.day.isAfter(today) && !it.day.isBefore(today.minusDays(14)) }
        .distinctBy { it.contentId }
    CalendarHomeFeed.publish(context.withAppLocale(), released, upcoming, movies)
}
