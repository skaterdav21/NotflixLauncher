package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.idLike
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.nuvio.tv.livetv.calendar.CalendarRepository.AiringToday
import com.nuvio.tv.livetv.calendar.CalendarRepository.Candidate
import com.nuvio.tv.livetv.calendar.CalendarRepository.Seen
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.compare
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.isAhead
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.nuvioRelease
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tvmazeKey
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale

/** TVmaze's id from what's kept on the TV only (no network). */
internal fun CalendarRepository.cachedTvmazeId(c: Candidate): Int? {
    val key = c.imdb ?: c.tmdb?.let { "tmdb:$it" } ?: return null
    if (tvmIdMemo.containsKey(key)) return tvmIdMemo[key]
    return sources.knownTvmazeId(c.imdb, c.tmdb).also { if (it != null) tvmIdMemo[key] = it }
}
internal fun CalendarRepository.stale(d: CalendarSources.ShowData): Boolean {
    val age = System.currentTimeMillis() - d.fetchedAt
    val ended = d.show.status.equals("Ended", ignoreCase = true)
    // An episode out in the next day or so: checked more often (times and dates move).
    val soon = d.episodes.any { e ->
        val t = e.airMs ?: e.airDate?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: return@any false
        kotlin.math.abs(t - System.currentTimeMillis()) < 36 * CalendarSources.HOUR
    }
    return when {
        ended -> age > 7 * CalendarSources.DAY
        soon -> age > 3 * CalendarSources.HOUR
        // Shows between seasons: once a day (Arc's weekly check made returning shows show up days late).
        else -> age > 20 * CalendarSources.HOUR
    }
}
internal fun CalendarRepository.episodesOf(
    c: Candidate,
    d: CalendarSources.ShowData,
    seen: Seen?,
    s: LiveTvSettings,
    from: LocalDate,
    to: LocalDate
): List<CalendarEntry> {
    val now = System.currentTimeMillis()
    val eps = d.episodes.filter { e -> e.airDate != null && !e.airDate.isBefore(from) && !e.airDate.isAfter(to) }
        .sortedWith(compareBy<CalendarSources.Episode> { it.season }.thenBy { it.number })
    if (eps.isEmpty()) return emptyList()
    val lastSeason = d.episodes.maxOfOrNull { it.season }
    val ended = d.show.status.equals("Ended", ignoreCase = true)
    // Several episodes out at once (a streaming season) make one entry.
    val groups = ArrayList<MutableList<CalendarSources.Episode>>()
    for (e in eps) {
        val g = groups.lastOrNull()
        val prev = g?.last()
        if (prev != null && prev.season == e.season && prev.airDate == e.airDate && prev.number + 1 == e.number &&
            (prev.airMs == e.airMs || d.show.streaming)
        ) g.add(e) else groups += mutableListOf(e)
    }
    val contentId = c.imdb ?: d.show.imdb ?: c.id
    return groups.map { g ->
        val e = g.first()
        val last = g.last()
        val tags = ArrayList<CalendarTag>()
        when {
            e.number == 1 && e.season == 1 -> tags += CalendarTag.SERIES_PREMIERE
            e.number == 1 -> tags += CalendarTag.SEASON_PREMIERE
        }
        val total = last.seasonEpisodes
        if (total != null && last.number >= total && !(e.number == 1 && g.size == 1 && total > 1)) {
            tags += if (ended && last.season == lastSeason) CalendarTag.SERIES_FINALE else CalendarTag.SEASON_FINALE
        }
        // West Coast: the delayed airing's time (see CalendarAirTimes).
        val local = CalendarAirTimes.local(e.airMs, d.show.zone, d.show.airTime, d.show.streaming)
        val aired = (local ?: e.airDate!!.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()) <= now
        val pos = e.season to e.number
        val watched = seen != null && (pos in seen.watched || (seen.furthest != null && compare(pos, seen.furthest) < 0))
        val fresh = aired && !watched && !e.airDate!!.isBefore(LocalDate.now().minusDays(1))
        if (fresh) tags.add(0, CalendarTag.NEW)
        // Ahead of where you are: no title or picture (the next one you'd watch is fine).
        val spoiler = s.calendarHideSpoilers && seen?.furthest != null && !watched && isAhead(pos, seen.furthest)
        CalendarEntry(
            key = "ep|$contentId|${e.season}|${e.number}",
            kind = CalendarKind.EPISODE,
            contentId = contentId,
            type = "series",
            title = c.name.takeUnless { idLike(it, c.id) } ?: d.show.name,
            poster = c.poster ?: d.show.image,
            background = c.background ?: d.show.backdrop ?: sources.knownBackdrop(contentId),
            addonBaseUrl = c.addonBaseUrl,
            season = e.season,
            episode = e.number,
            lastEpisode = last.number.takeIf { g.size > 1 },
            episodeTitle = if (g.size > 1) null else e.name,
            episodeImage = e.image,
            description = e.summary.takeIf { g.size == 1 },
            airMs = local,
            listedAirMs = e.airMs,
            plainAirMs = local,
            day = local?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() } ?: e.airDate!!,
            network = d.show.network,
            streaming = d.show.streaming || e.airMs == null,
            tags = tags,
            reasons = c.reasons.toSet(),
            watched = watched,
            spoiler = spoiler,
            runtimeMin = e.runtime
        )
    }
}
/**
 * A show's episodes from Nuvio's Calendar (dates from your add-ons): only the day (and the time,
 * when the add-on gives one), the episode's name and picture.
 */
internal fun CalendarRepository.nuvioEpisodesOf(
    c: Candidate,
    series: com.nuvio.tv.domain.model.CalendarSeries,
    seen: Seen?,
    s: LiveTvSettings,
    from: LocalDate,
    to: LocalDate
): List<CalendarEntry> {
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    return series.episodes.mapNotNull { e ->
        val (day, airMs) = nuvioRelease(e.released, zone) ?: return@mapNotNull null
        if (day.isBefore(from) || day.isAfter(to) || e.season <= 0) return@mapNotNull null
        val tags = ArrayList<CalendarTag>()
        when {
            e.episode == 1 && e.season == 1 -> tags += CalendarTag.SERIES_PREMIERE
            e.episode == 1 -> tags += CalendarTag.SEASON_PREMIERE
        }
        val aired = (airMs ?: day.atStartOfDay(zone).toInstant().toEpochMilli()) <= now
        val pos = e.season to e.episode
        val watched = seen != null && (pos in seen.watched || (seen.furthest != null && compare(pos, seen.furthest) < 0))
        if (aired && !watched && !day.isBefore(LocalDate.now().minusDays(1))) tags.add(0, CalendarTag.NEW)
        val spoiler = s.calendarHideSpoilers && seen?.furthest != null && !watched && isAhead(pos, seen.furthest)
        val contentId = c.imdb ?: series.contentId
        CalendarEntry(
            key = "ep|$contentId|${e.season}|${e.episode}",
            kind = CalendarKind.EPISODE,
            contentId = contentId,
            type = "series",
            title = c.name.takeUnless { idLike(it, c.id) } ?: series.name.takeUnless { idLike(it, series.contentId) } ?: c.name,
            poster = c.poster ?: series.poster,
            background = c.background ?: series.background ?: sources.knownBackdrop(contentId),
            addonBaseUrl = c.addonBaseUrl,
            season = e.season,
            episode = e.episode,
            episodeTitle = e.title,
            episodeImage = e.thumbnail,
            airMs = airMs,
            listedAirMs = airMs,
            plainAirMs = airMs,
            day = day,
            streaming = airMs == null,
            tags = tags,
            reasons = c.reasons.toSet(),
            watched = watched,
            spoiler = spoiler
        )
    }.distinctBy { it.key }
}
internal fun CalendarRepository.moviesOf(
    m: Candidate,
    dates: CalendarSources.MovieDates,
    seen: Seen?,
    from: LocalDate,
    to: LocalDate
): List<CalendarEntry> {
    val out = ArrayList<CalendarEntry>()
    val contentId = m.imdb ?: m.id
    val watched = seen?.watched?.contains(0 to 0) == true
    fun fmt(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern(datePattern("MMMd")))
    fun entry(day: LocalDate, tag: CalendarTag, note: String?) = CalendarEntry(
        key = "mv|$contentId|$tag", kind = CalendarKind.MOVIE, contentId = contentId, type = "movie",
        title = m.name.ifBlank { dates.title ?: "" }, poster = m.poster ?: dates.poster, background = m.background ?: dates.backdrop,
        description = dates.overview,
        addonBaseUrl = m.addonBaseUrl, day = day, tags = listOf(tag), note = note, reasons = m.reasons.toSet(),
        watched = watched
    )
    val home = dates.digital
    dates.theater?.takeIf { !it.isBefore(from) && !it.isAfter(to) }?.let { t ->
        out += entry(t, CalendarTag.IN_THEATERS, home?.let { text(R.string.iptv_calendar_at_home_date, fmt(it)) } ?: text(R.string.iptv_calendar_not_out_yet))
    }
    home?.takeIf { !it.isBefore(from) && !it.isAfter(to) }?.let { h ->
        out += entry(h, CalendarTag.AT_HOME, dates.theater?.let { text(R.string.iptv_calendar_in_theaters_date, fmt(it)) })
    }
    if (home == null) dates.disc?.takeIf { !it.isBefore(from) && !it.isAfter(to) }?.let { b ->
        out += entry(b, CalendarTag.ON_DISC, dates.theater?.let { text(R.string.iptv_calendar_in_theaters_date, fmt(it)) })
    }
    return out
}

// ------------------------------------------------------------------ Airing Today
/** Every show with a new episode on [day] (TV in your country, and streaming). */
fun CalendarRepository.loadAiring(day: LocalDate = LocalDate.now(), force: Boolean = false) {
    if (!force && _airing.value.day == day && (_airing.value.loading || _airing.value.entries.isNotEmpty())) return
    _airing.value = AiringToday(day, _airing.value.entries.takeIf { _airing.value.day == day }.orEmpty(), loading = true)
    scope.launch {
        val s = settings.value
        val list = runCatching { sources.airingOn(day, s.calendarCountry.ifBlank { "US" }) }.getOrNull()
        if (list == null) {
            _airing.value = AiringToday(day, emptyList(), false, text(R.string.iptv_calendar_today_failed))
            return@launch
        }
        val followed = follows.value.flatMap { listOfNotNull(it.id, it.imdbId) }.toSet()
        val skipTypes = if (s.calendarSkipNewsTalk) setOf("News", "Talk Show", "Sports", "Panel Show") else emptySet()
        val hidden = hiddenShows.value.map { it.id }.toSet()
        // Shows TVmaze has no IMDb id for (many news shows) are kept, under their TVmaze id.
        val entries = list.filter { (show, _) -> show.type !in skipTypes && (show.imdb ?: tvmazeKey(show.id)) !in hidden }
            .groupBy { it.first.id }
            .mapNotNull { (_, eps) ->
                val (show, e) = eps.first()
                val lastNumber = eps.maxOf { it.second.number }
                val local = CalendarAirTimes.local(e.airMs, show.zone, show.airTime, show.streaming)
                val id = show.imdb ?: tvmazeKey(show.id)
                CalendarEntry(
                    key = "today|$id|${e.season}|${e.number}",
                    kind = CalendarKind.EPISODE,
                    contentId = id,
                    type = "series",
                    title = show.name,
                    poster = show.image,
                    background = show.backdrop ?: sources.knownBackdrop(id),
                    season = e.season,
                    episode = e.number,
                    lastEpisode = lastNumber.takeIf { eps.size > 1 && it > e.number },
                    episodeTitle = if (eps.size > 1) null else e.name,
                    episodeImage = e.image,
                    description = e.summary.takeIf { eps.size == 1 },
                    airMs = local,
                    listedAirMs = e.airMs,
                    plainAirMs = local,
                    day = local?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() } ?: e.airDate ?: day,
                    network = show.network,
                    streaming = show.streaming || e.airMs == null,
                    tags = buildList {
                        if (e.number == 1 && e.season == 1) add(CalendarTag.SERIES_PREMIERE)
                        else if (e.number == 1) add(CalendarTag.SEASON_PREMIERE)
                    },
                    reasons = if (id in followed) setOf(CalendarReason.AIRING_TODAY, CalendarReason.BELL) else setOf(CalendarReason.AIRING_TODAY),
                    runtimeMin = e.runtime
                )
            }
            .distinctBy { it.key }
            .sortedWith(compareBy<CalendarEntry> { it.streaming }.thenBy { it.airMs ?: Long.MAX_VALUE }.thenBy { it.title })
        _airing.value = AiringToday(day, withGuide(entries, s), false, null)
        // Then the wide pictures TMDB has for shows TVmaze only had a poster for, a few at a time.
        val missing = entries.filter { it.background == null && !sources.backdropLooked(it.contentId) }.map { it.contentId }.distinct()
        var found = 0
        for ((i, id) in missing.withIndex()) {
            if (runCatching { sources.showBackdrop(id) }.getOrNull() != null) found++
            if (found > 0 && (found % 8 == 0 || i == missing.lastIndex)) {
                val a = _airing.value
                if (a.day != day) break
                _airing.value = a.copy(entries = a.entries.map { e ->
                    if (e.background == null) sources.knownBackdrop(e.contentId)?.let { e.copy(background = it) } ?: e else e
                })
            }
        }
        if (missing.isNotEmpty()) sources.saveBackdrops()
    }
}

// ------------------------------------------------------------------ the guide
