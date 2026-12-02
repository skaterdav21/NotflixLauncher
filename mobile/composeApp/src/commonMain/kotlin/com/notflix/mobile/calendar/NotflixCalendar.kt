package com.notflix.mobile.calendar

import com.notflix.mobile.home.notflixLocalEpochDay
import com.notflix.mobile.streams.NotflixProfileContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The TV's calendar window: today included, today + 30 left out. */
const val CALENDAR_WINDOW_DAYS = 30

enum class CalendarSource { TRAKT, NUVIO }

/** One release, already normalised from Trakt or from Nuvio's upcoming episodes (the TV's `CalendarEntry`). */
data class CalendarEntry(
    val contentId: String,
    val seriesName: String,
    val poster: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    /** Local day (days since 1970-01-01). */
    val epochDay: Long,
    /** The instant, only when the release has a time. */
    val airEpochMs: Long?,
    val contentType: String = "series",
)

data class CalendarDay(val epochDay: Long, val entries: List<CalendarEntry>)

data class CalendarResult(val source: CalendarSource, val entries: List<CalendarEntry>, val traktFailed: Boolean = false)

/** Nuvio's upcoming episodes, given by the Home (the same data as «Airing this week», as on the TV). */
internal object NotflixCalendarState {
    var owner by mutableStateOf<NotflixProfileContext?>(null)
    val upcoming = MutableStateFlow<List<ContinueWatchingItem>>(emptyList())

    fun clear() {
        owner = null
        upcoming.value = emptyList()
    }
}

/**
 * The TV's `CalendarRepository`: Trakt when an account is connected; without one, or if Trakt fails,
 * Nuvio's upcoming episodes. Without a token Trakt is not called.
 */
object NotflixCalendar {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun upcoming(
        nuvioUpcoming: List<ContinueWatchingItem>,
        todayIsoDate: String,
        localDay: (Long) -> Long = ::notflixLocalEpochDay,
    ): CalendarResult {
        val nuvio = nuvioUpcoming.mapNotNull { it.toCalendarEntry(localDay) }
        if (!TraktAuthRepository.isAuthenticated.value) return CalendarResult(CalendarSource.NUVIO, nuvio)
        return try {
            val headers = TraktAuthRepository.authorizedHeaders() ?: return CalendarResult(CalendarSource.NUVIO, nuvio, traktFailed = true)
            val body = httpGetTextWithHeaders(
                "https://api.trakt.tv/calendars/my/shows/$todayIsoDate/$CALENDAR_WINDOW_DAYS?extended=full",
                headers,
            )
            val byId = nuvioUpcoming.associateBy { it.parentMetaId }
            CalendarResult(CalendarSource.TRAKT, json.decodeFromString<List<TraktCalendarShow>>(body).mapNotNull { it.toCalendarEntry(byId, localDay) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CalendarResult(CalendarSource.NUVIO, nuvio, traktFailed = true)
        }
    }
}

/** By local day, inside [today, today + days); by time and then by series. */
fun groupByLocalDay(entries: List<CalendarEntry>, today: Long, days: Int = CALENDAR_WINDOW_DAYS): List<CalendarDay> =
    entries.filter { it.epochDay >= today && it.epochDay < today + days }
        .groupBy { it.epochDay }
        .entries.sortedBy { it.key }
        .map { (day, list) ->
            CalendarDay(day, list.sortedWith(compareBy<CalendarEntry> { it.airEpochMs ?: (it.epochDay * 86_400_000L) }.thenBy { it.seriesName.lowercase() }))
        }

private val dateOnly = Regex("""\d{4}-\d{2}-\d{2}""")

/** Days since 1970-01-01 of an ISO date (Howard Hinnant's days-from-civil). */
internal fun epochDayOf(isoDate: String): Long? {
    if (!dateOnly.matches(isoDate)) return null
    var y = isoDate.substring(0, 4).toLong()
    val m = isoDate.substring(5, 7).toLong()
    val d = isoDate.substring(8, 10).toLong()
    if (m !in 1..12 || d !in 1..31) return null
    val leap = y % 4 == 0L && (y % 100 != 0L || y % 400 == 0L)
    val days = when (m) {
        2L -> if (leap) 29 else 28
        4L, 6L, 9L, 11L -> 30
        else -> 31
    }
    if (d > days) return null
    if (m <= 2) y -= 1
    val era = y.floorDiv(400)
    val yoe = y - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

/**
 * A Nuvio upcoming episode. A date without time stays that local day (not moved to the day before
 * west of UTC); a real instant is kept as it is (the TV's rule).
 */
internal fun ContinueWatchingItem.toCalendarEntry(localDay: (Long) -> Long): CalendarEntry? {
    if (!isNextUp) return null
    val id = parentMetaId.trim().takeIf { it.isNotEmpty() } ?: return null
    val raw = released?.trim().orEmpty()
    val day: Long
    val at: Long?
    val dateDay = epochDayOf(raw)
    if (dateDay != null) {
        day = dateDay
        at = null
    } else {
        val ms = parseReleaseDateToEpochMs(raw) ?: return null
        day = localDay(ms)
        at = ms.takeIf { raw.contains('T') }
    }
    return CalendarEntry(
        contentId = id,
        seriesName = title.trim().ifEmpty { id },
        poster = poster ?: imageUrl,
        season = seasonNumber,
        episode = episodeNumber,
        episodeTitle = episodeTitle?.trim()?.takeIf { it.isNotEmpty() },
        epochDay = day,
        airEpochMs = at,
        contentType = parentMetaType.ifBlank { "series" },
    )
}

/** A release of Trakt's «calendars/my/shows» (`first_aired` is an ISO instant in UTC). */
@Serializable
internal data class TraktCalendarShow(
    @SerialName("first_aired") val firstAired: String? = null,
    val episode: Episode? = null,
    val show: Show? = null,
) {
    @Serializable
    data class Episode(val season: Int? = null, val number: Int? = null, val title: String? = null)

    @Serializable
    data class Show(val title: String? = null, val ids: Ids? = null)

    @Serializable
    data class Ids(val trakt: Long? = null, val slug: String? = null, val imdb: String? = null, val tmdb: Int? = null)

    /** Poster from the matching Nuvio show; otherwise none (the TV then asks TMDB for it). */
    fun toCalendarEntry(nuvioById: Map<String, ContinueWatchingItem>, localDay: (Long) -> Long): CalendarEntry? {
        val aired = firstAired?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val ms = parseReleaseDateToEpochMs(aired) ?: return null
        val ids = show?.ids
        val imdb = ids?.imdb?.trim()?.takeIf { it.isNotEmpty() }
        val contentId = imdb
            ?: ids?.tmdb?.let { "tmdb:$it" }
            ?: ids?.trakt?.let { "trakt:$it" }
            ?: return null
        val match = imdb?.let { nuvioById[it] } ?: nuvioById[contentId]
        val name = show?.title?.trim()?.takeIf { it.isNotEmpty() } ?: match?.title ?: ids?.slug ?: contentId
        return CalendarEntry(
            contentId = contentId,
            seriesName = name,
            poster = match?.poster,
            season = episode?.season,
            episode = episode?.number,
            episodeTitle = episode?.title?.trim()?.takeIf { it.isNotEmpty() },
            epochDay = localDay(ms),
            airEpochMs = ms.takeIf { aired.contains('T') },
        )
    }
}
