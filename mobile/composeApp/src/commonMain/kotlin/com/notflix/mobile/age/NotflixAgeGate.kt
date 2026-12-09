package com.notflix.mobile.age

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Result of one lookup. A missing rating is cached only when "no rating" is itself the answer. */
data class AgeRatingLookup(val level: AgeLevel?, val cacheable: Boolean)

fun interface AgeRatingSource {
    suspend fun lookup(apiType: String, id: String): AgeRatingLookup
}

/**
 * Resolves the rating a catalog does not carry (port of the TV's `AgeRatingResolver`): at most 10
 * requests at once, one per title, results kept for the session.
 * shortcut: ratings found are kept on disk with no expiry; add one if ratings change after release.
 */
class AgeRatingResolver(private val source: AgeRatingSource) {
    private val _ratings = MutableStateFlow<Map<String, AgeLevel?>>(emptyMap())
    val ratings: StateFlow<Map<String, AgeLevel?>> = _ratings.asStateFlow()

    private val semaphore = Semaphore(10)
    private val lock = Mutex()
    private val inFlight = mutableMapOf<String, CompletableDeferred<AgeLevel?>>()

    fun seed(key: String, level: AgeLevel?) {
        _ratings.update { if (it.containsKey(key)) it else it + (key to level) }
    }

    fun known(key: String): AgeLevel? = _ratings.value[key]

    fun contains(key: String): Boolean = _ratings.value.containsKey(key)

    /** The title's own rating wins; otherwise one lookup, shared by every caller. */
    suspend fun resolve(apiType: String, id: String, ownRating: String? = null): AgeLevel? {
        ageLevelOf(ownRating)?.let { return it }
        val key = ageRatingKey(apiType, id)
        _ratings.value.let { if (it.containsKey(key)) return it[key] }
        val mine = CompletableDeferred<AgeLevel?>()
        val existing = lock.withLock { inFlight[key] ?: run { inFlight[key] = mine; null } }
        if (existing != null) return existing.await()
        return try {
            val result = semaphore.withPermit {
                val lookup = source.lookup(apiType, id)
                if (lookup.cacheable) _ratings.update { it + (key to lookup.level) }
                lookup.level
            }
            mine.complete(result)
            result
        } catch (cancelled: CancellationException) {
            mine.complete(null)
            throw cancelled
        } catch (failed: Exception) {
            // A failed lookup is not cached: the next attempt asks again.
            mine.complete(null)
            null
        } finally {
            withContext(NonCancellable) {
                lock.withLock { inFlight.remove(key) }
            }
        }
    }
}

/** The profile's limit and the ratings known so far. */
data class AgeGateSnapshot(val limit: AgeLevel?, val ratings: Map<String, AgeLevel?> = emptyMap()) {
    fun ratingOf(apiType: String, id: String, ownRating: String?): AgeLevel? =
        ageLevelOf(ownRating) ?: ratings[ageRatingKey(apiType, id)]

    /** No limit lets everything through; with a limit only known ratings inside it pass. */
    fun allows(apiType: String, id: String, ownRating: String?): Boolean =
        isAllowed(limit, ratingOf(apiType, id, ownRating))
}

/** A stored value that is corrupt or unknown is never read as "no limit": it applies TP. */
fun ageLimitFromStored(raw: String?): AgeLevel? {
    if (raw == null) return null
    return AgeLevel.entries.firstOrNull { it.name == raw } ?: AgeLevel.TP
}

/** Age limit per profile, on this device only. Key `level`, values the names of [AgeLevel]. */
object NotflixAgeLimit {
    const val KEY = "level"
    private const val PENDING_SYNC = "age_limit_pending_sync"
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun limit(profileId: Int = ProfileRepository.activeProfileId): AgeLevel? =
        runCatching { NotflixProfileStorage.load(profileId, KEY) }
            .fold(onSuccess = ::ageLimitFromStored, onFailure = { AgeLevel.TP })

    /** Null removes the limit (the key disappears: absent means no limit). */
    fun set(level: AgeLevel?, profileId: Int = ProfileRepository.activeProfileId) {
        write(level, profileId, markPending = true)
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    internal fun applyFromSync(profileId: Int, level: AgeLevel?) = write(level, profileId, markPending = false)

    internal fun hasPendingSync(profileId: Int): Boolean =
        NotflixProfileStorage.loadBoolean(profileId, PENDING_SYNC) == true

    internal fun acknowledgeSync(profileId: Int) {
        NotflixProfileStorage.remove(profileId, PENDING_SYNC)
    }

    private fun write(level: AgeLevel?, profileId: Int, markPending: Boolean) {
        runCatching {
            if (level == null) NotflixProfileStorage.remove(profileId, KEY)
            else NotflixProfileStorage.save(profileId, KEY, level.name)
            if (markPending) NotflixProfileStorage.saveBoolean(profileId, PENDING_SYNC, true)
        }
        _revision.update { it + 1 }
    }
}

/** Lookups for titles whose catalog entry has no rating, through the title's own detail (add-on or TMDB). */
object NotflixAgeRatings {
    private const val PERSISTENT_CACHE_PROFILE_ID = 0
    private const val PERSISTENT_KEY_PREFIX = "age_cert_v1_"

    private fun loadPersisted(key: String): Pair<Boolean, AgeLevel?> {
        val raw = runCatching {
            NotflixProfileStorage.load(PERSISTENT_CACHE_PROFILE_ID, "$PERSISTENT_KEY_PREFIX$key")
        }.getOrNull() ?: return false to null
        // Only real ratings are kept on disk: "no rating yet" is asked again in a later session,
        // or a kids profile would hide that title for good once it gets one.
        val level = AgeLevel.entries.firstOrNull { it.name == raw } ?: return false to null
        return true to level
    }

    private fun savePersisted(key: String, level: AgeLevel?) {
        if (level == null) return
        runCatching {
            NotflixProfileStorage.save(PERSISTENT_CACHE_PROFILE_ID, "$PERSISTENT_KEY_PREFIX$key", level.name)
        }
    }

    private val resolver = AgeRatingResolver { type, id ->
        val cacheKey = ageRatingKey(type, id)
        val (hit, persisted) = loadPersisted(cacheKey)
        if (hit) {
            return@AgeRatingResolver AgeRatingLookup(persisted, cacheable = true)
        }
        val tmdbId = id.takeIf { it.startsWith("tmdb:") }?.substringAfter(':')?.toIntOrNull()
        val media = when (type) {
            "movie" -> com.nuvio.app.features.tmdb.TmdbEntityMediaType.MOVIE
            "series" -> com.nuvio.app.features.tmdb.TmdbEntityMediaType.TV
            else -> null
        }
        val certification = if (tmdbId != null && media != null) {
            com.nuvio.app.features.tmdb.TmdbMetadataService.fetchAgeCertification(tmdbId, media)
        } else null
        if (certification != null) {
            val level = ageLevelOf(certification.rating)
            savePersisted(cacheKey, level)
            return@AgeRatingResolver AgeRatingLookup(level, cacheable = true)
        }
        val details = MetaDetailsRepository.fetch(type, id)
        // Only a fetched answer is cached; a failed fetch (null) is asked again next time.
        val level = ageLevelOf(details?.ageRating)
        if (details != null) savePersisted(cacheKey, level)
        AgeRatingLookup(level, cacheable = details != null)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Titles already asked for. Every answer redraws the rows and calls prefetch again; without this each
    // pending title would get a new task each time.
    private val requested = MutableStateFlow(emptySet<String>())

    private fun claim(key: String): Boolean {
        var added = false
        requested.update { asked -> added = key !in asked; asked + key }
        return added
    }

    val ratings: StateFlow<Map<String, AgeLevel?>> get() = resolver.ratings

    suspend fun resolve(item: MetaPreview): AgeLevel? = resolver.resolve(item.type, item.id, item.ageRating)

    /** A title's rating by id; the player shows it when IMDb has no parents guide (promoter, 28-11). */
    suspend fun resolve(type: String, id: String): AgeLevel? = resolver.resolve(type, id)

    /** Starts the lookups in the background; the rows refresh when the answers arrive. Without a limit nothing is asked. */
    fun prefetch(items: List<MetaPreview>, limit: AgeLevel?) {
        if (limit == null) return
        items.asSequence()
            .filter { ageLevelOf(it.ageRating) == null }
            .distinctBy { ageRatingKey(it.type, it.id) }
            .filter { !resolver.contains(ageRatingKey(it.type, it.id)) && claim(ageRatingKey(it.type, it.id)) }
            .toList()
            .forEach { item ->
                scope.launch {
                    resolver.resolve(item.type, item.id, item.ageRating)
                    // A failed lookup is not cached: let a later prefetch ask again.
                    val key = ageRatingKey(item.type, item.id)
                    if (!resolver.contains(key)) requested.update { it - key }
                }
            }
    }
}
