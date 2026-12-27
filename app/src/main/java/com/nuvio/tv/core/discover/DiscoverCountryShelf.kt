package com.nuvio.tv.core.discover

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.ratinglimit.ratingLimitGateOrNull
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.TmdbCollectionFilters
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class DiscoverCountryRow(val code: String) { TOP("top"), CINEMA("cinema"), MADE("made") }

/** A row with fewer titles than this for the country is not shown. */
const val DISCOVER_COUNTRY_FEWEST = 10
const val DISCOVER_COUNTRY_TOP_SIZE = 10
const val DISCOVER_COUNTRY_ROW_MOST = 20
internal const val DISCOVER_COUNTRY_TOP_YEARS = 2L
internal const val DISCOVER_COUNTRY_CINEMA_WEEKS = 6L
internal const val DISCOVER_COUNTRY_KEPT_MS = 24L * 60 * 60 * 1000
internal const val DISCOVER_COUNTRY_RETRY_MS = 15L * 60 * 1000
private const val KEPT_ENTRIES = 4
private const val FLATRATE = "flatrate"
private const val THEATRICAL = "2|3"
private val THEATRICAL_TYPES = setOf(2, 3)
private const val POPULAR = "popularity.desc"
private const val SERIES_PEOPLE_MEAN = "10763,10764,10766,10767"
private const val HORROR = "27"
private const val DATES_AT_ONCE = 3

/** A title as TMDB gave it for a row, with what the row is ordered and labelled by. */
@JsonClass(generateAdapter = true)
data class DiscoverCountryCandidate(val pick: DiscoverPick, val popularity: Double = 0.0, val opened: String? = null)

/** A title as the row shows it. */
data class DiscoverCountryTitle(val pick: DiscoverPick, val rank: Int? = null, val watched: Boolean = false, val opened: String? = null)

/** What TMDB is asked for one row. Region and release type narrow cinema films to the country's own opening dates. */
internal data class DiscoverCountryQuery(
    val movie: TmdbCollectionFilters?,
    val tv: TmdbCollectionFilters?,
    val monetization: String? = null,
    val region: String? = null,
    val releaseType: String? = null,
    val openedFrom: String? = null,
    val openedTo: String? = null
)

private fun TmdbCollectionFilters.family(movie: Boolean, country: String): TmdbCollectionFilters {
    val (ratingCountry, rating) = discoverFamilyRating(if (movie) DiscoverSide.MOVIE else DiscoverSide.SERIES, country)
    val leftOut = (withoutGenres.orEmpty().split(',') + HORROR).filter { it.isNotBlank() }.distinct().joinToString(",")
    return copy(certificationCountry = ratingCountry, certificationLte = rating, withoutGenres = leftOut)
}

internal fun discoverCountryQuery(row: DiscoverCountryRow, country: String, today: LocalDate, family: Boolean): DiscoverCountryQuery {
    val code = country.uppercase(Locale.ROOT)
    return when (row) {
        DiscoverCountryRow.TOP -> {
            val from = today.minusYears(DISCOVER_COUNTRY_TOP_YEARS).toString()
            val movie = TmdbCollectionFilters(watchRegion = code, releaseDateGte = from, releaseDateLte = today.toString())
            val tv = TmdbCollectionFilters(watchRegion = code, releaseDateGte = from, releaseDateLte = today.toString(), withoutGenres = SERIES_PEOPLE_MEAN)
            DiscoverCountryQuery(
                movie = if (family) movie.family(true, code) else movie,
                tv = if (family) tv.family(false, code) else tv,
                monetization = FLATRATE
            )
        }
        DiscoverCountryRow.CINEMA -> {
            val movie = TmdbCollectionFilters()
            DiscoverCountryQuery(
                movie = if (family) movie.family(true, code) else movie,
                tv = null,
                region = code,
                releaseType = THEATRICAL,
                openedFrom = today.minusWeeks(DISCOVER_COUNTRY_CINEMA_WEEKS).toString(),
                openedTo = today.toString()
            )
        }
        DiscoverCountryRow.MADE -> {
            val slice = DiscoverAnswers(family = family, tunes = setOf(DiscoverTune.FROM_COUNTRY)).slice(today, code)
            DiscoverCountryQuery(movie = slice.movie, tv = slice.tv)
        }
    }
}

/** Films and series in one list, most popular first; a title in both pages counts once. */
internal fun discoverCountryMerge(movies: List<DiscoverCountryCandidate>, series: List<DiscoverCountryCandidate>): List<DiscoverCountryCandidate> =
    (movies + series).distinctBy { it.pick.key }.sortedByDescending { it.popularity }

/**
 * What a row may hold before the rating limit looks at it. The Top 10 is a chart: it keeps what the profile has seen
 * and leaves out only what it was told never to show (Not for me, left-out genres and languages). The other rows leave
 * out everything Discover does.
 */
internal fun discoverCountryCandidates(
    row: DiscoverCountryRow,
    candidates: List<DiscoverCountryCandidate>,
    neverShow: DiscoverExclusions,
    discoverLeavesOut: DiscoverExclusions
): List<DiscoverCountryCandidate> {
    val out = if (row == DiscoverCountryRow.TOP) neverShow else discoverLeavesOut
    return candidates.filterNot { out.blocks(it.pick) }
}

/** The row as shown: the Top 10 numbered and its watched titles marked, and nothing at all when too few are left. */
internal fun discoverCountryShown(row: DiscoverCountryRow, fitting: List<DiscoverCountryCandidate>, watched: DiscoverExclusions): List<DiscoverCountryTitle> {
    val most = if (row == DiscoverCountryRow.TOP) DISCOVER_COUNTRY_TOP_SIZE else DISCOVER_COUNTRY_ROW_MOST
    val kept = fitting.take(most)
    if (kept.size < DISCOVER_COUNTRY_FEWEST) return emptyList()
    return kept.mapIndexed { index, candidate ->
        if (row == DiscoverCountryRow.TOP) DiscoverCountryTitle(candidate.pick, rank = index + 1, watched = watched.blocks(candidate.pick))
        else DiscoverCountryTitle(candidate.pick, opened = candidate.opened)
    }
}

/** One row from what TMDB gave: Discover's leave-outs, then the profile's rating limit, then the row's own rules. */
internal suspend fun discoverCountryRowFor(
    row: DiscoverCountryRow,
    candidates: List<DiscoverCountryCandidate>,
    neverShow: DiscoverExclusions,
    discoverLeavesOut: DiscoverExclusions,
    watched: DiscoverExclusions,
    limit: DiscoverLimit?
): List<DiscoverCountryTitle> {
    val allowed = discoverCountryCandidates(row, candidates, neverShow, discoverLeavesOut)
    val most = if (row == DiscoverCountryRow.TOP) DISCOVER_COUNTRY_TOP_SIZE else DISCOVER_COUNTRY_ROW_MOST
    val fitting = discoverKeepFitting(limit, allowed, most) { "tmdb:${it.pick.tmdbId}" to if (it.pick.tv) "series" else "movie" }
    return discoverCountryShown(row, fitting, watched)
}

/** The day a film opened in the country's cinemas: its earliest theatrical date there. */
internal fun discoverCountryOpened(dates: List<Pair<Int?, String?>>): String? =
    dates.filter { (type, date) -> type != null && type in THEATRICAL_TYPES && !date.isNullOrBlank() }
        .mapNotNull { it.second?.take(10) }
        .minOrNull()

internal fun discoverCountryKey(country: String, language: String, family: Boolean): String =
    "${country.uppercase(Locale.ROOT)}|$language|${if (family) "f" else "x"}"

internal fun discoverCountryKeptFresh(at: Long, now: Long): Boolean = now - at in 0 until DISCOVER_COUNTRY_KEPT_MS

/** One row as TMDB last gave it, and when. */
@JsonClass(generateAdapter = true)
data class DiscoverCountryKeptRow(val at: Long, val titles: List<DiscoverCountryCandidate>)

@JsonClass(generateAdapter = true)
data class DiscoverCountryKept(val rows: Map<String, DiscoverCountryKeptRow> = emptyMap()) {
    val newest: Long get() = rows.values.maxOfOrNull { it.at } ?: 0L
}

@JsonClass(generateAdapter = true)
data class DiscoverCountryKeptFile(val entries: Map<String, DiscoverCountryKept> = emptyMap())

/** One row saved under its key; the newest few keys stay, old rows included, so an offline day still has something. */
internal fun Map<String, DiscoverCountryKept>.withKeptRow(key: String, row: DiscoverCountryRow, kept: DiscoverCountryKeptRow): Map<String, DiscoverCountryKept> {
    val entry = (this[key] ?: DiscoverCountryKept()).let { it.copy(rows = it.rows + (row.code to kept)) }
    return (this + (key to entry)).entries.sortedByDescending { it.value.newest }.take(KEPT_ENTRIES).associate { it.key to it.value }
}

internal enum class DiscoverCountryFetch { KEPT, ASK, WAIT }

/** A row kept today is used as it is; after a failed ask the row waits a while before TMDB is asked again. */
internal fun discoverCountryFetch(keptAt: Long?, failedAt: Long?, now: Long): DiscoverCountryFetch = when {
    keptAt != null && discoverCountryKeptFresh(keptAt, now) -> DiscoverCountryFetch.KEPT
    failedAt != null && now - failedAt in 0 until DISCOVER_COUNTRY_RETRY_MS -> DiscoverCountryFetch.WAIT
    else -> DiscoverCountryFetch.ASK
}

/** What TMDB gave, or, when it could not be reached, the last copy kept whatever its age; true when it failed. */
internal fun discoverCountryAfterAsk(fresh: List<DiscoverCountryCandidate>?, old: DiscoverCountryKeptRow?): Pair<List<DiscoverCountryCandidate>, Boolean> =
    if (fresh != null) fresh to false else old?.titles.orEmpty() to true

/** The rows and whether any of them could not be asked for, so a failure is not taken for an empty country. */
data class DiscoverCountryShelfResult(val rows: Map<DiscoverCountryRow, List<DiscoverCountryTitle>>, val failed: Boolean)

/** A failure that leaves nothing keeps the rows already on screen for the same country, so an open page stays open. */
internal fun discoverCountryNextRows(
    shown: Map<DiscoverCountryRow, List<DiscoverCountryTitle>>,
    shownCountry: String,
    result: DiscoverCountryShelfResult?,
    country: String
): Map<DiscoverCountryRow, List<DiscoverCountryTitle>> = when {
    result == null -> shown
    result.failed && result.rows.isEmpty() && shownCountry == country -> shown
    else -> result.rows
}

/**
 * The country's three rows from TMDB. Each row is asked for once a day per country, language and Family night, and
 * kept on disk; what the profile has seen and its rating limit are applied each time the rows are read.
 */
@Singleton
class DiscoverCountryShelfSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdbApi: TmdbApi,
    private val tmdbSettings: TmdbSettingsDataStore,
    private val finder: DiscoverPicksFinder,
    private val engine: DiscoverEngine,
    private val store: DiscoverStore
) {
    private val adapter = Moshi.Builder().build().adapter(DiscoverCountryKeptFile::class.java)
    private val file get() = File(context.filesDir, "discover/country_rows.json")
    private val lock = Mutex()
    @Volatile private var kept: Map<String, DiscoverCountryKept>? = null
    private val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun shelf(country: String, family: Boolean, today: LocalDate = LocalDate.now()): DiscoverCountryShelfResult {
        if (country.isBlank()) return DiscoverCountryShelfResult(emptyMap(), failed = false)
        val language = tmdbSettings.settings.first().language
        val (raw, failed) = rows(country, language, family, today)
        if (raw.values.all { it.isEmpty() }) return DiscoverCountryShelfResult(emptyMap(), failed)
        val discoverLeavesOut = finder.exclusions()
        val neverShow = DiscoverExclusions().withNotForMe(store.current())
        val watched = engine.watchedMarks()
        val limit = discoverRowLimit(ratingLimitGateOrNull(context), family)
        val shown = DiscoverCountryRow.entries.associateWith { row ->
            withContext(Dispatchers.Default) { discoverCountryRowFor(row, raw[row].orEmpty(), neverShow, discoverLeavesOut, watched, limit) }
        }.filterValues { it.isNotEmpty() }
        return DiscoverCountryShelfResult(shown, failed)
    }

    /** Each row on its own: kept today, asked for, or, when TMDB cannot be reached, the last copy whatever its age. */
    private suspend fun rows(country: String, language: String, family: Boolean, today: LocalDate): Pair<Map<DiscoverCountryRow, List<DiscoverCountryCandidate>>, Boolean> {
        val key = discoverCountryKey(country, language, family)
        val entry = restore()[key]
        val results = coroutineScope {
            DiscoverCountryRow.entries.map { row ->
                async {
                    val old = entry?.rows?.get(row.code)
                    val failKey = "$key|${row.code}"
                    when (discoverCountryFetch(old?.at, failedAt[failKey], System.currentTimeMillis())) {
                        DiscoverCountryFetch.KEPT -> Triple(row, old?.titles.orEmpty(), false)
                        DiscoverCountryFetch.WAIT -> Triple(row, old?.titles.orEmpty(), true)
                        DiscoverCountryFetch.ASK -> {
                            val fresh = fetch(row, country, language, family, today)
                            if (fresh != null) {
                                failedAt.remove(failKey)
                                save(key, row, DiscoverCountryKeptRow(System.currentTimeMillis(), fresh))
                            } else {
                                failedAt[failKey] = System.currentTimeMillis()
                            }
                            val (titles, failed) = discoverCountryAfterAsk(fresh, old)
                            Triple(row, titles, failed)
                        }
                    }
                }
            }.awaitAll()
        }
        return results.associate { it.first to it.second } to results.any { it.third }
    }

    private suspend fun restore(): Map<String, DiscoverCountryKept> {
        kept?.let { return it }
        return lock.withLock {
            kept ?: withContext(Dispatchers.IO) {
                runCatching { adapter.fromJson(file.readText())?.entries }.getOrNull().orEmpty()
            }.also { kept = it }
        }
    }

    private suspend fun save(key: String, row: DiscoverCountryRow, entry: DiscoverCountryKeptRow) = lock.withLock {
        val next = (kept ?: emptyMap()).withKeptRow(key, row, entry)
        kept = next
        withContext(Dispatchers.IO) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(adapter.toJson(DiscoverCountryKeptFile(next)))
            }
        }
    }

    /** One page of films and one of series, or null when TMDB could not be reached, so nothing half-made is kept. */
    private suspend fun fetch(row: DiscoverCountryRow, country: String, language: String, family: Boolean, today: LocalDate): List<DiscoverCountryCandidate>? {
        val query = discoverCountryQuery(row, country, today, family)
        val found = coroutineScope {
            val movies = query.movie?.let { f -> async { discover(f, false, query, language) } }
            val series = query.tv?.let { f -> async { discover(f, true, query, language) } }
            listOf(movies?.await(), series?.await())
        }
        if (query.movie != null && found[0] == null || query.tv != null && found[1] == null) return null
        val merged = discoverCountryMerge(found[0].orEmpty(), found[1].orEmpty())
        return if (row == DiscoverCountryRow.CINEMA) withOpeningDates(merged, country) else merged
    }

    private suspend fun withOpeningDates(films: List<DiscoverCountryCandidate>, country: String): List<DiscoverCountryCandidate> {
        val code = country.uppercase(Locale.ROOT)
        val gate = Semaphore(DATES_AT_ONCE)
        val key = BuildConfig.TMDB_API_KEY
        return coroutineScope {
            films.take(DISCOVER_COUNTRY_ROW_MOST).map { film ->
                async {
                    gate.withPermit {
                        val dates = runCatching { tmdbApi.getMovieReleaseDates(film.pick.tmdbId, key) }.getOrNull()?.body()?.results.orEmpty()
                            .firstOrNull { it.iso31661 == code }?.releaseDates.orEmpty()
                        film.copy(opened = discoverCountryOpened(dates.map { it.type to it.releaseDate }))
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun discover(f: TmdbCollectionFilters, tv: Boolean, query: DiscoverCountryQuery, language: String): List<DiscoverCountryCandidate>? {
        val key = BuildConfig.TMDB_API_KEY
        val response = runCatching {
            if (tv) tmdbApi.discoverTv(
                apiKey = key, language = language, sortBy = POPULAR,
                firstAirDateLte = f.releaseDateLte, firstAirDateGte = f.releaseDateGte,
                voteCountGte = f.voteCountGte, voteAverageGte = f.voteAverageGte,
                withGenres = f.withGenres, withoutGenres = f.withoutGenres,
                withOriginCountry = f.withOriginCountry, withOriginalLanguage = f.withOriginalLanguage,
                watchRegion = f.watchRegion, withWatchMonetizationTypes = query.monetization?.takeIf { f.watchRegion != null },
                certificationCountry = f.certificationCountry, certificationLte = f.certificationLte
            ) else tmdbApi.discoverCountryMovies(
                apiKey = key, language = language, sortBy = POPULAR,
                releaseDateLte = f.releaseDateLte, releaseDateGte = f.releaseDateGte,
                voteCountGte = f.voteCountGte, voteAverageGte = f.voteAverageGte,
                withGenres = f.withGenres, withoutGenres = f.withoutGenres,
                withOriginCountry = f.withOriginCountry, withOriginalLanguage = f.withOriginalLanguage,
                watchRegion = f.watchRegion, withWatchMonetizationTypes = query.monetization?.takeIf { f.watchRegion != null },
                certificationCountry = f.certificationCountry, certificationLte = f.certificationLte,
                region = query.region, withReleaseType = query.releaseType,
                regionalReleaseGte = query.openedFrom, regionalReleaseLte = query.openedTo
            )
        }.getOrNull()?.takeIf { it.isSuccessful } ?: return null
        return response.body()?.results.orEmpty().mapNotNull { it.toCandidate(tv) }
    }
}

internal fun TmdbDiscoverResult.toCandidate(tv: Boolean): DiscoverCountryCandidate? =
    toPick(tv)?.let { DiscoverCountryCandidate(it, popularity ?: 0.0) }
