package com.nuvio.tv.core.discover

import android.content.Context
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.data.remote.api.TmdbRecommendationResult
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.domain.model.DISCOVER_MIN_SEEDS
import com.nuvio.tv.domain.model.DISCOVER_POOL_VERSION
import com.nuvio.tv.domain.model.DiscoverBecause
import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverPool
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.DiscoverSeed
import com.nuvio.tv.domain.model.DiscoverSettings
import com.nuvio.tv.domain.model.discoverExclusionName
import com.nuvio.tv.domain.model.discoverHistorySignature
import com.nuvio.tv.domain.model.discoverNormalizedName
import com.nuvio.tv.domain.model.discoverRank
import com.nuvio.tv.domain.model.discoverSeeds
import com.nuvio.tv.domain.model.discoverShouldRefresh
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DiscoverEngine"
private const val MAX_CONCURRENT_REQUESTS = 2
private const val BECAUSE_ROWS = 2
private const val BECAUSE_ITEMS = 30
private const val GEM_ITEMS = 60
private const val TOP_UP_BELOW = 40
private const val TOP_UP_WEIGHT = 0.02
private const val GEM_MIN_VOTES = 150
private const val GEM_MIN_AVERAGE = 7.2
private const val POPULAR_MIN_VOTES = 500
private const val KIDS_TV_MIN_VOTES = 50
private const val KIDS_TOP_UP_PAGES = 4
private const val TASTE_ROW_ITEMS = 30
private const val CERTIFICATION_COUNTRY = "US"
private const val TV_LEFT_OUT = "10763,10764,10766,10767"
private const val KIDS_MOVIE_LEFT_OUT = "27,53,80,10752"
private const val KIDS_TV_LEFT_OUT = "$TV_LEFT_OUT,80,10768"
private const val MEMBER_POOL_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
private const val CHECK_EVERY_MS = 60L * 60 * 1000
private const val RATING_SETTLE_MS = 3_000L
private const val LIMIT_MARK = "|limit="

/** A profile's rating limit is part of what its picks were built for; profiles without one keep their old signature. */
internal fun discoverLimitSignature(history: String, limitCode: String): String =
    if (limitCode.isEmpty()) history else history + LIMIT_MARK + limitCode

internal fun discoverLimitChanged(pool: DiscoverPool?, limitCode: String): Boolean =
    pool != null && pool.historySignature.substringAfterLast(LIMIT_MARK, "") != limitCode

/** Background rebuilds are skipped while neither Home nor the Discover page ([discoverOn]) shows Discover picks. */
internal fun discoverPicksShown(settings: DiscoverSettings, discoverOn: Boolean): Boolean = with(settings) {
    discoverOn || pickedRow || genreRows || becauseRow || gemsRow || tilesRow || mixesRow
}

/** One lane for every Discover rebuild, so its many TMDB calls cannot fill the shared IO threads. */
internal val discoverBackground = Dispatchers.IO.limitedParallelism(8)

/** Builds the picks on this box, about once a day, from what the profile watched and rated. */
@Singleton
class DiscoverEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdbApi: TmdbApi,
    private val tmdbService: TmdbService,
    private val tmdbSettings: TmdbSettingsDataStore,
    private val watchProgress: dagger.Lazy<WatchProgressRepository>,
    private val watchedItems: WatchedItemsPreferences,
    private val progressOf: dagger.Lazy<com.nuvio.tv.data.local.WatchProgressPreferences>,
    private val store: DiscoverStore,
    private val profileManager: ProfileManager,
    private val folderSupport: DiscoverFolderSupport,
    private val picksBuilder: DiscoverPicksBuilder,
    private val moodCheck: dagger.Lazy<DiscoverMoodCheck>,
    private val ratingLimits: dagger.Lazy<com.nuvio.tv.core.ratinglimit.RatingLimitGate>,
    private val aiTags: dagger.Lazy<DiscoverAiTags>,
    private val layout: dagger.Lazy<LayoutPreferenceDataStore>
) {
    private val adapter = Moshi.Builder().build().adapter(DiscoverPool::class.java)
    private val recapList = DiscoverAnimeRecapList(context, tmdbApi)
    private val refreshLock = Mutex()
    private val _pool = MutableStateFlow<DiscoverPool?>(null)
    val pool: StateFlow<DiscoverPool?> = _pool.asStateFlow()

    fun activeProfile(): Int = profileManager.activeProfileId.value

    @Volatile private var loadedProfile: Int? = null

    private fun file(profileId: Int) = File(context.filesDir, "discover/pool_$profileId.json")

    /** Reads the active profile's saved picks without the rebuild check, so Home's first load can show them. */
    suspend fun loadSaved() = withContext(Dispatchers.IO) { showSaved(null, currentOnly = true) }

    /** Swaps in each picked profile's saved picks at once, ahead of the first rebuild check. */
    suspend fun followSaved() {
        profileManager.activeProfileId.collect { profileId ->
            withContext(Dispatchers.IO) { showSaved(profileId, currentOnly = true) }
        }
    }

    /** [requested] null reads the active profile under the lock, so a switch cannot slip in between. */
    @Synchronized
    private fun showSaved(requested: Int?, currentOnly: Boolean = false) {
        val profileId = requested ?: activeProfile()
        if (loadedProfile == profileId) return
        val saved = runCatching { adapter.fromJson(file(profileId).readText()) }.getOrNull()
        if (currentOnly && saved != null && saved.version < DISCOVER_POOL_VERSION) {
            if (loadedProfile != null) {
                loadedProfile = null
                _pool.value = null
            }
            return
        }
        _pool.value = saved
        loadedProfile = profileId
    }

    /** Shows the active profile's picks on every switch and keeps them no older than a day while the app stays open. */
    suspend fun followProfiles(checkEveryMs: Long = CHECK_EVERY_MS) {
        profileManager.activeProfileId.collectLatest { profileId ->
            refreshLock.withLock { withContext(Dispatchers.IO) { showSaved(profileId) } }
            coroutineScope {
                launch {
                    store.profile.map { profile -> profile.ratings.values.sumOf { it.ratedAt } }.distinctUntilChanged().drop(1).collectLatest {
                        delay(RATING_SETTLE_MS)
                        refreshInBackground()
                    }
                }
                runCatching { ratingLimits.get() }.getOrNull()?.let { gate ->
                    gate.limitFor(profileId)
                    launch { gate.limits.map { it[profileId] }.distinctUntilChanged().drop(1).collectLatest { refreshInBackground() } }
                }
                while (true) {
                    refreshInBackground()
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                    moodCheck.get().runIfDue()
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                    aiTags.get().runIfDue()
                    delay(checkEveryMs)
                }
            }
        }
    }

    private suspend fun refreshInBackground() {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
        if (discoverPicksShown(store.current().settings, layout.get().discoverLocation.first() != DiscoverLocation.OFF)) refreshIfDue()
    }

    /** Drops what is held for a removed profile, or for every profile when [profileId] is null. */
    fun forget(profileId: Int?) {
        if (profileId == null || loadedProfile == profileId) {
            loadedProfile = null
            _pool.value = null
        }
    }

    suspend fun refreshIfDue(now: Long = System.currentTimeMillis()) = refreshLock.withLock {
        withContext(discoverBackground) {
            val profileId = profileManager.activeProfileId.value
            showSaved(profileId)
            val profile = store.current()
            val watched = watchProgress.get().tasteHistory.first()
            val started = watchProgress.get().allProgress.first()
            val signals = discoverSignals(watched, started, profile.ratings.values, now)
            val watching = discoverWatchingSeeds(started, signals)
            val seeds = discoverSignalSeeds(signals, watching)
            val limitCode = runCatching { ratingLimits.get().limitFor(profileId)?.code }.getOrNull().orEmpty()
            val signature = discoverLimitSignature(discoverHistorySignature(seeds, profile.settings.leaveOutGenres, profile.settings.leaveOutLanguages), limitCode)
            val limitChanged = discoverLimitChanged(_pool.value, limitCode)
            if (!limitChanged && !discoverShouldRefresh(_pool.value, signature, now)) return@withContext
            try {
                val built = build(seeds, profile, signature, now, signals = signals + watching.filter { it in seeds }, ageTitles = signals + watching, profileId = profileId)
                if (built.picked.isEmpty()) return@withContext
                val published = synchronized(this@DiscoverEngine) {
                    (profileManager.activeProfileId.value == profileId).also { if (it) _pool.value = built }
                }
                if (!published) return@withContext
                file(profileId).apply { parentFile?.mkdirs() }.writeText(adapter.toJson(built))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Picks not rebuilt: ${error.javaClass.simpleName}")
            }
        }
    }

    /** Another profile on this box: its saved picks, built once if it has none, and what it has seen. */
    suspend fun memberFor(profileId: Int, now: Long = System.currentTimeMillis()): DiscoverGroupMember = withContext(discoverBackground) {
        val profile = store.profileOf(profileId)
        val watched = watchedItems.getAllItems(profileId)
        val started = runCatching { progressOf.get().observeAllProgress(profileId).first() }.getOrDefault(emptyList())
        val exclusions = exclusionsOf(profile, watched, started)
        val saved = runCatching { adapter.fromJson(file(profileId).readText()) }.getOrNull()
        if (saved != null && saved.version >= DISCOVER_POOL_VERSION && now - saved.builtAt < MEMBER_POOL_MAX_AGE_MS) {
            return@withContext DiscoverGroupMember(saved, exclusions)
        }
        val finished = discoverSeeds(watched, profile.ratings.values)
        val watching = discoverWatchingSeeds(started, finished)
        val seeds = discoverSignalSeeds(finished, watching)
        if (seeds.isEmpty()) return@withContext DiscoverGroupMember(saved, exclusions)
        val built = try {
            build(seeds, profile, discoverHistorySignature(seeds, profile.settings.leaveOutGenres, profile.settings.leaveOutLanguages), now, exclusions, ageTitles = finished + watching, profileId = profileId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Member picks not built: ${error.javaClass.simpleName}")
            null
        }
        if (built != null && built.picked.isNotEmpty()) {
            runCatching { file(profileId).apply { parentFile?.mkdirs() }.writeText(adapter.toJson(built)) }
            DiscoverGroupMember(built, exclusions)
        } else {
            DiscoverGroupMember(saved, exclusions)
        }
    }

    private suspend fun build(
        seeds: List<DiscoverSeed>,
        profile: DiscoverProfile,
        signature: String,
        now: Long,
        known: DiscoverExclusions? = null,
        signals: List<DiscoverSeed> = seeds,
        ageTitles: List<DiscoverSeed> = signals,
        profileId: Int = profileManager.activeProfileId.value
    ): DiscoverPool {
        val language = tmdbSettings.settings.first().language
        val exclusions = known ?: exclusions(profile)
        val gate = Semaphore(MAX_CONCURRENT_REQUESTS)
        val read = try {
            picksBuilder.ageCeiling(ageTitles, now, profileId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "No age read: ${error.javaClass.simpleName}")
            null
        }
        val limit = runCatching { ratingLimits.get().limitFor(profileId)?.discoverCeiling }.getOrNull()
        val ceiling = listOfNotNull(read, limit).minOrNull()
        val resolved = coroutineScope {
            seeds.map { seed ->
                async { gate.withPermit { seed to recommendations(seed, language) } }
            }.awaitAll()
        }
        val blockedSeeds = resolved.filter { (seed, _) -> seed.finishedOrder != null || seed.weight < 0 }.mapNotNull { (seed, result) ->
            result?.first?.let { (if (seed.tv) "tv:" else "movie:") + it }
        }
        val full = exclusions.copy(tmdbKeys = exclusions.tmdbKeys + blockedSeeds)
        val results = resolved.map { (seed, result) -> seed to result?.second.orEmpty() }.toMutableList()

        val rated = HashSet<String>()
        var levels = if (ceiling == null) emptyMap() else picksBuilder.knownAgeLevels(now)
        fun fits(pick: DiscoverPick) = pick.key in rated || discoverWithinCeiling(pick, levels[pick.key], ceiling)

        val positive = seeds.count { it.weight > 0 }
        var picked = discoverRank(results, full)
        if (positive < DISCOVER_MIN_SEEDS || picked.count(::fits) < TOP_UP_BELOW) {
            val popular = if (ceiling == null) {
                discover(false, language, sortBy = "popularity.desc", votes = POPULAR_MIN_VOTES) +
                    discover(true, language, sortBy = "popularity.desc", votes = POPULAR_MIN_VOTES)
            } else {
                val found = ArrayList<DiscoverPick>()
                val suitable = picked.filter(::fits).mapTo(HashSet()) { it.key }
                var page = 1
                while (page <= KIDS_TOP_UP_PAGES && suitable.size < TOP_UP_BELOW) {
                    val films = discover(false, language, sortBy = "popularity.desc", votes = POPULAR_MIN_VOTES,
                        certification = discoverCertificationAtMost(ceiling), without = KIDS_MOVIE_LEFT_OUT, page = page)
                    rated += films.map { it.key }
                    val shows = discover(true, language, sortBy = "popularity.desc", votes = KIDS_TV_MIN_VOTES,
                        genres = discoverKidsTvGenres(ceiling), without = KIDS_TV_LEFT_OUT, page = page)
                    if (films.isEmpty() && shows.isEmpty()) break
                    found += films + shows
                    (films + shows).filterNot(full::blocks).filter(::fits).forEach { suitable += it.key }
                    page++
                }
                found
            }
            results += DiscoverSeed("", false, "", TOP_UP_WEIGHT, null) to popular
            picked = discoverRank(results, full).map { if (it.seedName.isNullOrBlank()) it.copy(seedName = null) else it }
        }

        val tasteGenres = picked.filter(::fits).take(50).flatMap { it.genres }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).joinToString("|") { it.key.toString() }
        val gemFilms = discover(false, language, "vote_average.desc", GEM_MIN_VOTES, DISCOVER_GEM_MAX_VOTES, GEM_MIN_AVERAGE, tasteGenres,
            certification = ceiling?.let(::discoverCertificationAtMost), without = if (ceiling == null) null else KIDS_MOVIE_LEFT_OUT)
        if (ceiling != null) rated += gemFilms.map { it.key }
        val gemSeries = if (ceiling == null) {
            discover(true, language, "vote_average.desc", GEM_MIN_VOTES / 2, DISCOVER_GEM_MAX_VOTES_TV, GEM_MIN_AVERAGE, tasteGenres)
        } else {
            discover(true, language, "vote_average.desc", GEM_MIN_VOTES / 2, DISCOVER_GEM_MAX_VOTES_TV, GEM_MIN_AVERAGE, discoverKidsTvGenres(ceiling), without = KIDS_TV_LEFT_OUT)
        }

        val improved = if (known != null) null else try {
            picksBuilder.improve(signals, profile.ratings.values, results, full, now, language, ceiling)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Picks kept simple: ${error.javaClass.simpleName}")
            null
        }
        if (ceiling != null) levels = picksBuilder.knownAgeLevels(now)

        val because = seeds.filter { it.weight > 0 && it.finishedOrder != null }
            .sortedBy { it.finishedOrder }
            .take(BECAUSE_ROWS)
            .mapNotNull { seed ->
                val own = results.firstOrNull { it.first.contentId == seed.contentId }?.second.orEmpty()
                val picks = own.filterNot(full::blocks).filter(::fits).take(BECAUSE_ITEMS)
                if (picks.isEmpty()) null else DiscoverBecause(seed.name, picks)
            }
        val gems = (gemFilms + gemSeries).filterNot(full::blocks).filter(::fits).take(GEM_ITEMS)
        val suitable = (improved?.picked?.takeIf { it.isNotEmpty() } ?: picked).filter(::fits)
        val rows = improved?.rows.orEmpty().map { row ->
            val kept = row.picks.filter(::fits)
            row.copy(picks = if (ceiling == null) kept else discoverTopUpRow(kept, suitable, row.genre, TASTE_ROW_ITEMS))
        }.filter { it.picks.size >= DISCOVER_TASTE_ROW_MIN_PICKS }

        return DiscoverPool(
            builtAt = now,
            historySignature = signature,
            picked = suitable,
            because = because,
            gems = gems,
            tasteRows = rows,
            newForYou = improved?.newForYou.orEmpty().filter(::fits),
            trendingForYou = improved?.trendingForYou.orEmpty().filter(::fits),
            version = DISCOVER_POOL_VERSION,
            popularLanguage = improved?.popularLanguage,
            popularInLanguage = improved?.popularInLanguage.orEmpty().filter(::fits)
        ).also { pool ->
            Log.i(TAG, "Built profile=$profileId ceiling=$ceiling picked=${pool.picked.size} because=${pool.because.size} " +
                "gems=${pool.gems.size} rows=${pool.tasteRows.size}/${improved?.rows?.size ?: 0} new=${pool.newForYou.size} trending=${pool.trendingForYou.size}")
        }
    }

    /** Forgets the picks; the next refresh builds them again from what is left. */
    suspend fun reset() = refreshLock.withLock {
        withContext(Dispatchers.IO) {
            runCatching { file(profileManager.activeProfileId.value).delete() }
            _pool.value = null
        }
    }

    /** Only what the profile has watched, so a chart that keeps those titles can mark them. */
    suspend fun watchedMarks(): DiscoverExclusions = withContext(Dispatchers.Default) {
        val watched = watchProgress.get().tasteHistory.first()
        DiscoverExclusions(
            names = watched.map { discoverExclusionName(it.title, it.releaseInfo) }.toSet(),
            tmdbKeys = watched.mapNotNull { item ->
                val tmdb = item.contentId.takeIf { it.startsWith("tmdb:") }?.removePrefix("tmdb:") ?: return@mapNotNull null
                (if (item.contentType.trim().lowercase() != "movie") "tv:" else "movie:") + tmdb
            }.toSet()
        )
    }

    suspend fun exclusions(profile: DiscoverProfile): DiscoverExclusions = withContext(Dispatchers.Default) {
        exclusionsOf(profile, watchProgress.get().tasteHistory.first(), watchProgress.get().allProgress.first())
    }

    private suspend fun exclusionsOf(
        profile: DiscoverProfile,
        watched: List<com.nuvio.tv.domain.model.WatchedItem>,
        started: List<com.nuvio.tv.domain.model.WatchProgress>
    ): DiscoverExclusions {
        val listed = folderSupport.listed()
        val names = watched.map { discoverExclusionName(it.title, it.releaseInfo) } +
            started.map { discoverNormalizedName(it.name) } +
            profile.ratings.values.filter { it.rating == com.nuvio.tv.domain.model.DiscoverRating.NOT_FOR_ME }.map { discoverNormalizedName(it.title.name) } +
            listed.names
        val listedKeys = listed.ids.filter { it.startsWith("tmdb:") }.flatMap { id ->
            val tmdb = id.removePrefix("tmdb:")
            listOf("movie:$tmdb", "tv:$tmdb")
        }
        val known = try {
            tmdbService.knownTmdbIdLookup()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
        val ids = discoverTmdbKeys(
            watched.map { it.contentId to it.contentType } + started.map { it.contentId to it.contentType } +
                profile.ratings.values.filter { it.rating == com.nuvio.tv.domain.model.DiscoverRating.NOT_FOR_ME }.map { it.title.id to it.title.type }
        ) { imdb, tv -> known?.invoke(imdb, if (tv) "tv" else "movie") }
        return DiscoverExclusions(names = names.toSet(), tmdbKeys = ids + listedKeys, genres = profile.settings.leaveOutGenres, languages = discoverLeaveOutLanguageCodes(profile.settings.leaveOutLanguages), recaps = recapList.keys())
    }

    private suspend fun recommendations(seed: DiscoverSeed, language: String): Pair<Int, List<DiscoverPick>>? {
        val media = if (seed.tv) "tv" else "movie"
        val id = runCatching { tmdbService.ensureTmdbId(seed.contentId, media)?.toIntOrNull() }.getOrNull() ?: return null
        val response = runCatching {
            if (seed.tv) tmdbApi.getTvRecommendations(id, BuildConfig.TMDB_API_KEY, language)
            else tmdbApi.getMovieRecommendations(id, BuildConfig.TMDB_API_KEY, language)
        }.getOrNull()?.body() ?: return id to emptyList()
        return id to response.results.orEmpty().mapNotNull { it.toPick(seed.tv) }
    }

    private suspend fun discover(
        tv: Boolean,
        language: String,
        sortBy: String,
        votes: Int,
        votesMax: Int? = null,
        average: Double? = null,
        genres: String? = null,
        certification: String? = null,
        without: String? = null,
        page: Int = 1
    ): List<DiscoverPick> {
        val body = runCatching {
            if (tv) tmdbApi.discoverTv(
                apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page, sortBy = sortBy, voteCountGte = votes,
                voteCountLte = votesMax, voteAverageGte = average, withGenres = genres?.ifBlank { null },
                withoutGenres = without ?: TV_LEFT_OUT
            ) else tmdbApi.discoverMovies(
                apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page, sortBy = sortBy, voteCountGte = votes,
                voteCountLte = votesMax, voteAverageGte = average, withGenres = genres?.ifBlank { null },
                withoutGenres = without, certificationCountry = certification?.let { CERTIFICATION_COUNTRY },
                certificationLte = certification
            )
        }.getOrNull()?.body()
        return body?.results.orEmpty().mapNotNull { it.toPick(tv) }
    }
}

/** The highest US film rating at or under an age ceiling. */
internal fun discoverCertificationAtMost(ceiling: Int): String = when {
    ceiling <= 0 -> "G"
    ceiling == 1 -> "PG"
    else -> "PG-13"
}

/** TV discover has no rating filter, so a ceiling picks kids shows, and family shows from PG up. */
internal fun discoverKidsTvGenres(ceiling: Int): String = if (ceiling <= 0) "10762" else "10762|10751"

private fun image(path: String?, size: String) = path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/$size$it" }

internal fun TmdbRecommendationResult.toPick(seedTv: Boolean): DiscoverPick? {
    val tv = when (mediaType?.trim()?.lowercase()) {
        "tv" -> true
        "movie" -> false
        else -> seedTv
    }
    return DiscoverPick(
        tmdbId = id,
        tv = tv,
        name = title?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: return null,
        poster = image(posterPath, "w342") ?: return null,
        backdrop = image(backdropPath, "w1280"),
        overview = overview?.takeIf { it.isNotBlank() },
        released = (if (tv) firstAirDate else releaseDate)?.takeIf { it.isNotBlank() },
        rating = voteAverage?.toFloat(),
        votes = voteCount,
        genres = genreIds.orEmpty(),
        language = originalLanguage
    )
}

internal fun TmdbDiscoverResult.toPick(tv: Boolean): DiscoverPick? = DiscoverPick(
    tmdbId = id,
    tv = tv,
    name = title?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: return null,
    poster = image(posterPath, "w342") ?: return null,
    backdrop = image(backdropPath, "w1280"),
    overview = overview?.takeIf { it.isNotBlank() },
    released = (if (tv) firstAirDate else releaseDate)?.takeIf { it.isNotBlank() },
    rating = voteAverage?.toFloat(),
    votes = voteCount,
    genres = genreIds.orEmpty(),
    language = originalLanguage,
    origin = originCountry.orEmpty()
)
