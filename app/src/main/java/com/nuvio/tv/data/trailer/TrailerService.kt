package com.nuvio.tv.data.trailer

import android.util.Log
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.player.TrailerVideoPolicy
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbVideoResult
import com.nuvio.tv.data.remote.api.TrailerApi
import java.time.Clock
import java.net.URI
import java.time.Instant
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val TAG = "TrailerService"
private const val TMDB_TRAILER_FALLBACK_LANGUAGE = "en-US"
private val YOUTUBE_SOURCE_CACHE_TTL: Duration = Duration.ofHours(3)
private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
private const val MAX_YOUTUBE_CANDIDATES = 3

// Top level so the lambda doesn't capture the TrailerService instance from its constructor call.
private fun trailerHeightCap(trailerSettingsDataStore: TrailerSettingsDataStore): suspend () -> Int = {
    val allow4k = runCatching { trailerSettingsDataStore.settings.first().allow4k }.getOrDefault(true)
    TrailerVideoPolicy.maxTrailerVideoHeight(allow4k)
}

@Singleton
class TrailerService(
    private val trailerApi: TrailerApi,
    private val tmdbApi: TmdbApi,
    private val inAppYouTubeExtractor: InAppYouTubeExtractor,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore,
    private val tmdbService: TmdbService,
    private val clock: Clock = Clock.systemUTC(),
    private val maxTrailerVideoHeight: suspend () -> Int = { Int.MAX_VALUE },
    private val oneTubeFallback: OneTubeTrailerFallback? = null,
) {
    @Inject
    constructor(
        trailerApi: TrailerApi,
        tmdbApi: TmdbApi,
        inAppYouTubeExtractor: InAppYouTubeExtractor,
        tmdbSettingsDataStore: TmdbSettingsDataStore,
        tmdbService: TmdbService,
        trailerSettingsDataStore: TrailerSettingsDataStore,
        oneTubeFallback: OneTubeTrailerFallback,
    ) : this(
        trailerApi = trailerApi,
        tmdbApi = tmdbApi,
        inAppYouTubeExtractor = inAppYouTubeExtractor,
        tmdbSettingsDataStore = tmdbSettingsDataStore,
        tmdbService = tmdbService,
        clock = Clock.systemUTC(),
        maxTrailerVideoHeight = trailerHeightCap(trailerSettingsDataStore),
        oneTubeFallback = oneTubeFallback,
    )

    // Cache: "title|year|tmdbId|type|maxHeight" -> trailer playback source (NEGATIVE_CACHE sentinel for misses).
    // The height is part of the key so toggling 4K trailers takes effect without a restart.
    private val cache = ConcurrentHashMap<String, TrailerPlaybackSource>()
    private val NEGATIVE_CACHE = TrailerPlaybackSource(videoUrl = "")
    // Time-bound cache: youtubeVideoId -> resolved playback source (success-only)
    private val youtubeSourceCache = ConcurrentHashMap<String, CachedTrailerPlaybackSource>()
    // Extractions running right now, by the same key as youtubeSourceCache
    private val inFlightYoutubeSources = ConcurrentHashMap<String, CompletableDeferred<TrailerPlaybackSource?>>()

    /**
     * True while YouTube is refusing requests. A missing trailer then says nothing about the
     * title, so callers should not remember it as "no trailer".
     */
    fun isRateLimited(): Boolean = inAppYouTubeExtractor.isRateLimited()

    /**
     * Search for a trailer by title, year, tmdbId, and type.
     * Returns the trailer playback source (video URL + optional separate audio URL) or null.
     */
    suspend fun getTrailerPlaybackSource(
        title: String,
        year: String? = null,
        tmdbId: String? = null,
        type: String? = null,
        ignoreUseTrailersGate: Boolean = false,
        appLanguage: String? = null
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        if (!AppFeaturePolicy.youTubeTrailerPlaybackEnabled) return@withContext null
        // Read the TMDB settings once and reuse for both the "Disable Trailers"
        // gate and the trailer language lookup below. The gate respects the
        // user's "Disable Trailers in TMDB Enrichment" toggle: the TMDB path
        // below is the only trailer source surfaced through this function,
        // so when the toggle is off we return no trailer at all rather than
        // silently falling through to TMDB's /videos endpoint. See #1647.
        // Post-play recommendations bypass this gate because they have no
        // meta-addon trailer to fall back on.
        val tmdbSettings = runCatching { tmdbSettingsDataStore.settings.first() }.getOrNull()
        if (!ignoreUseTrailersGate && tmdbSettings?.useTrailers != true) {
            Log.d(TAG, "Trailers disabled in TMDB enrichment settings; skipping lookup")
            return@withContext null
        }
        val tmdbLanguage = notflixTrailerLanguage(appLanguage, tmdbSettings?.language)

        val cacheKey = "$title|$year|$tmdbId|$type|$tmdbLanguage|${appLanguage != null}|${maxTrailerVideoHeight()}"

        cache[cacheKey]?.let { cached ->
            val hit = cached !== NEGATIVE_CACHE
            Log.d(TAG, "Cache hit for $cacheKey: $hit")
            return@withContext if (hit) cached else null
        }

        try {
            Log.d(TAG, "Searching trailer: title=$title, year=$year, tmdbId=$tmdbId, type=$type")

            // TMDB-first path. Gated on `useTrailers` above so the
            // user's toggle in TMDB enrichment settings is honored.
            val tmdbSource = getTrailerPlaybackSourceFromTmdbId(
                tmdbId = tmdbId,
                type = type,
                title = title,
                year = year,
                languageOverride = tmdbLanguage,
                requirePreferredLanguage = appLanguage != null
            )
            if (tmdbSource != null) {
                cache[cacheKey] = tmdbSource
                return@withContext tmdbSource
            }
            Log.w(TAG, "TMDB path exhausted; no YouTube trailer key resolved for backend /trailer fallback")
            // Only cache negative result if tmdbId was available — if null, enrichment
            // may not have completed yet and a retry with tmdbId could succeed. A miss while
            // YouTube is rate limiting says nothing about the title, so it isn't cached either.
            if (tmdbId != null && !inAppYouTubeExtractor.isRateLimited()) {
                cache[cacheKey] = NEGATIVE_CACHE
            }
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The detail screen cancels the previous trailer job every time it starts a new
            // one, so this is routine. Swallowing it returned null, which the caller cannot
            // tell apart from "this title has no trailer" -- it wrote that null over a URL a
            // later job had already resolved, and the NEGATIVE_CACHE line above pinned the
            // miss for the rest of the process, so the trailer button stayed gone.
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching trailer for $title: ${e.message}", e)
            null
        }
    }

    /**
     * Search for a trailer and return its primary video URL for existing call sites.
     */
    suspend fun getTrailerUrl(
        title: String,
        year: String? = null,
        tmdbId: String? = null,
        type: String? = null
    ): String? {
        return getTrailerPlaybackSource(
            title = title,
            year = year,
            tmdbId = tmdbId,
            type = type
        )?.videoUrl
    }

    suspend fun getExternalTrailerUrl(
        tmdbId: String?,
        type: String?,
        appLanguage: String? = null
    ): String? = withContext(Dispatchers.IO) {
        // Parse the id first so an invalid/null tmdbId short-circuits without
        // touching the settings DataStore at all.
        val numericTmdbId = tmdbId?.toIntOrNull() ?: return@withContext null
        // Read settings once and use for both the "Disable Trailers" gate and
        // the trailer language. See #1647 for the gate rationale.
        val tmdbSettings = runCatching { tmdbSettingsDataStore.settings.first() }.getOrNull()
        if (tmdbSettings?.useTrailers != true) {
            return@withContext null
        }
        val mediaType = normalizeTmdbMediaType(type)
        val tmdbLanguage = notflixTrailerLanguage(appLanguage, tmdbSettings.language)
        trailerCandidates(numericTmdbId, mediaType, tmdbLanguage, requirePreferredLanguage = appLanguage != null)
            .firstOrNull()
            ?.key
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { "https://www.youtube.com/watch?v=$it" }
    }

    /**
     * TMDB-first resolution using /movie/{id}/videos or /tv/{id}/videos.
     */
    suspend fun getTrailerPlaybackSourceFromTmdbId(
        tmdbId: String?,
        type: String?,
        title: String? = null,
        year: String? = null,
        languageOverride: String? = null,
        requirePreferredLanguage: Boolean = false
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        val numericTmdbId = tmdbId?.toIntOrNull() ?: return@withContext null
        val mediaType = normalizeTmdbMediaType(type)
        val tmdbLanguage = languageOverride ?: getPreferredTmdbTrailerLanguage()
        Log.d(
            TAG,
            "TMDB trailer lookup start: tmdbId=$numericTmdbId type=${mediaType ?: "unknown"} language=$tmdbLanguage"
        )

        val candidates = trailerCandidates(numericTmdbId, mediaType, tmdbLanguage, requirePreferredLanguage)
        Log.d(TAG, "TMDB candidate count: ${candidates.size}")

        // Big titles list a dozen trailers and teasers. When the best few all fail, the rest
        // almost always fail the same way, and trying them only adds YouTube requests.
        for (candidate in candidates.take(MAX_YOUTUBE_CANDIDATES)) {
            if (inAppYouTubeExtractor.isRateLimited()) {
                Log.w(TAG, "YouTube is rate limiting, not trying the remaining TMDB candidates")
                break
            }
            val key = candidate.key?.trim().orEmpty()
            if (key.isBlank()) continue
            Log.d(
                TAG,
                "TMDB selected candidate: type=${candidate.type.orEmpty()} " +
                    "official=${candidate.official == true} key=${obfuscateYoutubeKey(key)}"
            )

            val youtubeUrl = "https://www.youtube.com/watch?v=$key"
            val source = getTrailerPlaybackSourceFromYouTubeUrl(
                youtubeUrl = youtubeUrl,
                title = title,
                year = year
            )
            if (source != null) {
                return@withContext source
            }

            Log.d(
                TAG,
                "TMDB candidate extraction failed, trying next: key=${obfuscateYoutubeKey(key)}"
            )
        }

        null
    }

    private suspend fun trailerCandidates(
        id: Int,
        type: String?,
        language: String,
        requirePreferredLanguage: Boolean
    ): List<TmdbVideoResult> {
        if (requirePreferredLanguage) return findNotflixTrailerCandidates(language) { locale ->
            when (type) {
                "movie" -> fetchTmdbMovieVideosOnce(id, locale)
                "tv" -> fetchTmdbTvVideosOnce(id, locale)
                else -> fetchTmdbMovieVideosOnce(id, locale) + fetchTmdbTvVideosOnce(id, locale)
            }
        }
        val results = when (type) {
            "movie" -> fetchTmdbMovieVideos(id, language)
            "tv" -> fetchTmdbTvVideos(id, language)
            else -> fetchTmdbMovieVideos(id, language) + fetchTmdbTvVideos(id, language)
        }
        return rankTmdbVideoCandidates(results, preferredLanguageCode = language)
    }

    /**
     * Resolve a YouTube trailer URL to a playback source (prefers in-app extraction).
     */
    suspend fun getTrailerPlaybackSourceFromYouTubeUrl(
        youtubeUrl: String,
        title: String? = null,
        year: String? = null
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        if (!AppFeaturePolicy.youTubeTrailerPlaybackEnabled) return@withContext null
        try {
            val maxHeight = maxTrailerVideoHeight()
            val youtubeKey = extractYouTubeVideoId(youtubeUrl)
            // Same video, different source per height cap, so the cap is part of the cache key.
            val sourceCacheKey = youtubeKey?.takeIf { it.isNotBlank() }?.let { "$it|$maxHeight" }
                ?: return@withContext resolveYouTubeSource(youtubeUrl, null, maxHeight, title, year)

            getValidCachedYoutubeSource(sourceCacheKey)?.let { cached ->
                Log.d(TAG, "YouTube cache hit for key=${obfuscateYoutubeKey(youtubeKey.orEmpty())}")
                return@withContext cached.copy(youtubeKey = youtubeKey)
            }

            resolveYouTubeSourceOnce(sourceCacheKey) {
                // Re-check: another caller may have just finished this video.
                getValidCachedYoutubeSource(sourceCacheKey)
                    ?: resolveYouTubeSource(youtubeUrl, sourceCacheKey, maxHeight, title, year)
            }?.copy(youtubeKey = youtubeKey)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error getting trailer from YouTube: ${e.message}", e)
            null
        }
    }

    /**
     * The home hero, the focused card and the detail screen can all ask for the same video at
     * once. Only one of them runs [resolve]; the others wait for its result. The work stays in
     * the first caller's coroutine, so cancelling it still stops the requests; a waiting caller
     * then takes the work over.
     */
    private suspend fun resolveYouTubeSourceOnce(
        sourceCacheKey: String,
        resolve: suspend () -> TrailerPlaybackSource?
    ): TrailerPlaybackSource? {
        while (true) {
            val pending = CompletableDeferred<TrailerPlaybackSource?>()
            val inFlight = inFlightYoutubeSources.putIfAbsent(sourceCacheKey, pending)
            if (inFlight == null) {
                try {
                    return resolve().also { pending.complete(it) }
                } catch (e: Throwable) {
                    pending.completeExceptionally(e)
                    throw e
                } finally {
                    inFlightYoutubeSources.remove(sourceCacheKey, pending)
                }
            }
            try {
                return inFlight.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Rethrows if this caller was cancelled; otherwise the one doing the work was.
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private suspend fun resolveYouTubeSource(
        youtubeUrl: String,
        sourceCacheKey: String?,
        maxHeight: Int,
        title: String?,
        year: String?
    ): TrailerPlaybackSource? {
        Log.d(TAG, "Attempting in-app YouTube extraction for ${summarizeUrl(youtubeUrl)}")
        val localSource = inAppYouTubeExtractor.extractPlaybackSource(youtubeUrl, maxHeight)
        if (localSource != null) {
            if (sourceCacheKey != null) {
                youtubeSourceCache[sourceCacheKey] = CachedTrailerPlaybackSource(
                    playbackSource = localSource,
                    cachedAt = Instant.now(clock),
                    expiresAt = extractUrlExpireInstant(localSource)
                )
            }
            Log.d(
                TAG,
                "Using in-app YouTube source for ${summarizeUrl(youtubeUrl)} " +
                    "(audioPresent=${!localSource.audioUrl.isNullOrBlank()})"
            )
            return localSource
        }

        // In-app extraction failed. The backend resolver comes next, and OneTube's lookup is the last
        // resort after it.
        Log.w(TAG, "In-app extraction failed, trying backend resolver for ${summarizeUrl(youtubeUrl)}")
        val fallbackSource = resolveBackendSource(youtubeUrl, title, year)
            ?: resolveOneTubeSource(youtubeUrl)
            ?: return null
        if (sourceCacheKey != null) {
            youtubeSourceCache[sourceCacheKey] = CachedTrailerPlaybackSource(
                playbackSource = fallbackSource,
                cachedAt = Instant.now(clock),
                expiresAt = extractUrlExpireInstant(fallbackSource)
            )
        }
        return fallbackSource
    }

    /** The backend resolver's trailer, or null when it's unreachable or has none. */
    private suspend fun resolveBackendSource(
        youtubeUrl: String,
        title: String?,
        year: String?
    ): TrailerPlaybackSource? {
        val response = try {
            trailerApi.getTrailer(youtubeUrl = youtubeUrl, title = title, year = year)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Backend trailer resolver unreachable (${e.javaClass.simpleName}) for ${summarizeUrl(youtubeUrl)}")
            return null
        }
        if (!response.isSuccessful) {
            Log.w(TAG, "Backend trailer fallback failed (${response.code()}) for ${summarizeUrl(youtubeUrl)}")
            return null
        }
        val fallbackUrl = response.body()?.url ?: return null
        if (!isValidUrl(fallbackUrl)) return null
        Log.d(TAG, "Using backend fallback source for ${summarizeUrl(youtubeUrl)}")
        return TrailerPlaybackSource(videoUrl = fallbackUrl)
    }

    /** OneTube's YouTube lookup, the last resort after the backend. */
    private suspend fun resolveOneTubeSource(youtubeUrl: String): TrailerPlaybackSource? {
        val fallback = oneTubeFallback ?: return null
        val videoId = extractYouTubeVideoId(youtubeUrl) ?: return null
        val source = try {
            fallback.resolve(videoId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "OneTube fallback failed (${e.javaClass.simpleName}) for ${summarizeUrl(youtubeUrl)}")
            null
        }
        if (source != null) Log.d(TAG, "Using OneTube fallback source for ${summarizeUrl(youtubeUrl)}")
        return source
    }

    /**
     * Compatibility method for existing callers expecting a single URL.
     */
    suspend fun getTrailerFromYouTubeUrl(
        youtubeUrl: String,
        title: String? = null,
        year: String? = null
    ): String? {
        return getTrailerPlaybackSourceFromYouTubeUrl(
            youtubeUrl = youtubeUrl,
            title = title,
            year = year
        )?.videoUrl
    }

    /**
     * Searches YouTube for a short recap of [seasonNumber] of [showTitle] and resolves
     * it through the in-app extractor so the user can watch it inside the trailer overlay.
     */
    suspend fun getSeasonRecapPlaybackSource(
        showTitle: String,
        seasonNumber: Int,
        language: String? = null
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        if (showTitle.isBlank() || seasonNumber <= 0) return@withContext null
        val isSpanish = language?.startsWith("es", ignoreCase = true) == true
        val queries = if (isSpanish) {
            listOf(
                "$showTitle resumen temporada $seasonNumber",
                "$showTitle season $seasonNumber recap"
            )
        } else {
            listOf("$showTitle season $seasonNumber recap")
        }
        val videoIdRegex = Regex("\"videoId\":\"([a-zA-Z0-9_-]{11})\"")
        for (query in queries) {
            val videoId = runCatching {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                val conn = (java.net.URL("https://www.youtube.com/results?search_query=$encoded")
                    .openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 4_000
                    readTimeout = 4_500
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                    )
                    setRequestProperty("Accept-Language", if (isSpanish) "es-ES,es;q=0.9" else "en-US,en;q=0.9")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val html = conn.inputStream.bufferedReader().use { reader ->
                        val buf = CharArray(128 * 1024)
                        val read = reader.read(buf)
                        if (read > 0) String(buf, 0, read) else ""
                    }
                    videoIdRegex.find(html)?.groupValues?.getOrNull(1)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (!videoId.isNullOrBlank()) {
                val source = getTrailerPlaybackSourceFromYouTubeUrl(
                    youtubeUrl = "https://www.youtube.com/watch?v=$videoId",
                    title = "$showTitle S$seasonNumber Recap"
                )
                if (source != null) return@withContext source
            }
        }
        null
    }

    private suspend fun fetchTmdbMovieVideos(tmdbId: Int, preferredLanguage: String): List<TmdbVideoResult> {
        val localized = fetchTmdbMovieVideosOnce(tmdbId, preferredLanguage)
        if (localized.isNotEmpty() || preferredLanguage.equals(TMDB_TRAILER_FALLBACK_LANGUAGE, ignoreCase = true)) {
            return localized
        }
        Log.d(TAG, "TMDB movie videos localized miss for $tmdbId ($preferredLanguage), retrying $TMDB_TRAILER_FALLBACK_LANGUAGE")
        return fetchTmdbMovieVideosOnce(tmdbId, TMDB_TRAILER_FALLBACK_LANGUAGE)
    }

    private suspend fun fetchTmdbTvVideos(tmdbId: Int, preferredLanguage: String): List<TmdbVideoResult> {
        val localized = fetchTmdbTvVideosOnce(tmdbId, preferredLanguage)
        if (localized.isNotEmpty() || preferredLanguage.equals(TMDB_TRAILER_FALLBACK_LANGUAGE, ignoreCase = true)) {
            return localized
        }
        Log.d(TAG, "TMDB tv videos localized miss for $tmdbId ($preferredLanguage), retrying $TMDB_TRAILER_FALLBACK_LANGUAGE")
        return fetchTmdbTvVideosOnce(tmdbId, TMDB_TRAILER_FALLBACK_LANGUAGE)
    }

    private suspend fun fetchTmdbMovieVideosOnce(tmdbId: Int, language: String): List<TmdbVideoResult> {
        val apiKey = tmdbService.apiKey().takeIf { it.isNotBlank() } ?: return emptyList()
        return try {
            val response = tmdbApi.getMovieVideos(
                movieId = tmdbId,
                apiKey = apiKey,
                language = language
            )
            if (!response.isSuccessful) {
                Log.w(TAG, "TMDB movie videos request failed ($tmdbId/$language): ${response.code()}")
                emptyList()
            } else {
                response.body()?.results.orEmpty()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TMDB movie videos error ($tmdbId/$language): ${e.message}")
            emptyList()
        }
    }

    private suspend fun fetchTmdbTvVideosOnce(tmdbId: Int, language: String): List<TmdbVideoResult> {
        val apiKey = tmdbService.apiKey().takeIf { it.isNotBlank() } ?: return emptyList()
        return try {
            val response = tmdbApi.getTvVideos(
                tvId = tmdbId,
                apiKey = apiKey,
                language = language
            )
            if (!response.isSuccessful) {
                Log.w(TAG, "TMDB tv videos request failed ($tmdbId/$language): ${response.code()}")
                emptyList()
            } else {
                response.body()?.results.orEmpty()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TMDB tv videos error ($tmdbId/$language): ${e.message}")
            emptyList()
        }
    }

    private suspend fun getPreferredTmdbTrailerLanguage(): String {
        val rawLanguage = runCatching { tmdbSettingsDataStore.settings.first().language }.getOrNull()
        return normalizeTmdbTrailerLanguage(rawLanguage)
    }

    private fun isValidUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.startsWith("http://") || url.startsWith("https://")
    }

    private fun summarizeUrl(url: String): String {
        return runCatching {
            val uri = URI(url)
            val host = uri.host ?: "unknown-host"
            val path = uri.path ?: "/"
            "$host$path"
        }.getOrDefault(url.take(80))
    }

    private fun obfuscateYoutubeKey(key: String): String {
        if (key.length <= 4) return "****"
        return "***${key.takeLast(4)}"
    }

    private fun getValidCachedYoutubeSource(youtubeKey: String): TrailerPlaybackSource? {
        val cached = youtubeSourceCache[youtubeKey] ?: return null
        val now = Instant.now(clock)

        // Use URL expire timestamp if available, otherwise fall back to TTL
        val expired = cached.expiresAt?.let { now.isAfter(it) }
            ?: (Duration.between(cached.cachedAt, now) > YOUTUBE_SOURCE_CACHE_TTL)

        if (!expired) {
            return cached.playbackSource
        }

        youtubeSourceCache.remove(youtubeKey, cached)
        return null
    }

    fun clearCache() {
        cache.clear()
        youtubeSourceCache.clear()
    }

    /**
     * Extracts the YouTube URL expiration timestamp from the `/expire/EPOCH/` path segment.
     */
    private fun extractUrlExpireInstant(source: TrailerPlaybackSource): Instant? {
        val url = source.videoUrl
        val expireRegex = Regex("/expire/(\\d+)/")
        val match = expireRegex.find(url) ?: return null
        val epoch = match.groupValues[1].toLongOrNull() ?: return null
        return Instant.ofEpochSecond(epoch)
    }

    private fun extractYouTubeVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.matches(YOUTUBE_VIDEO_ID_REGEX)) return trimmed

        return runCatching {
            val uri = URI(trimmed)
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: return@runCatching null
            when {
                host == "youtu.be" -> {
                    val id = uri.path?.trim('/')?.substringBefore('/')?.trim().orEmpty()
                    id.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                }

                host == "youtube.com" || host.endsWith(".youtube.com") -> {
                    val path = uri.path.orEmpty()
                    val query = uri.rawQuery.orEmpty()

                    if (path.startsWith("/watch")) {
                        query.split("&")
                            .asSequence()
                            .mapNotNull { entry ->
                                val index = entry.indexOf('=')
                                if (index <= 0) return@mapNotNull null
                                val key = entry.substring(0, index)
                                val value = entry.substring(index + 1)
                                if (key == "v") value else null
                            }
                            .firstOrNull { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                    } else {
                        val segments = path.trim('/').split("/")
                        val candidate = when (segments.firstOrNull()?.lowercase()) {
                            "embed", "shorts", "live" -> segments.getOrNull(1)
                            else -> null
                        }
                        candidate?.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                    }
                }

                else -> null
            }
        }.getOrNull()
    }

    private data class CachedTrailerPlaybackSource(
        val playbackSource: TrailerPlaybackSource,
        val cachedAt: Instant,
        val expiresAt: Instant? = null
    )
}

internal fun normalizeTmdbTrailerLanguage(language: String?): String {
    val normalized = language
        ?.trim()
        ?.replace('_', '-')
        ?.takeIf { it.isNotBlank() }
        ?: return TMDB_TRAILER_FALLBACK_LANGUAGE

    val formatted = if (normalized.contains('-')) {
        val parts = normalized.split("-", limit = 2)
        val locale = parts[0].lowercase()
        val region = parts.getOrNull(1)?.uppercase()?.takeIf { it.isNotBlank() }
        if (region != null) "$locale-$region" else locale
    } else {
        normalized.lowercase()
    }

    if (formatted == "en") return TMDB_TRAILER_FALLBACK_LANGUAGE

    // Map codes unsupported by TMDB to their closest equivalent
    return when (formatted) {
        "es-419" -> "es-MX"
        else -> formatted
    }
}

/**
 * The app language decides the trailer language; the TMDB language setting only adds its region
 * when it is the same language (app "Español" + TMDB "es-MX" gives Latin American trailers).
 */
internal fun notflixTrailerLanguage(appLanguage: String?, tmdbLanguage: String?): String {
    val app = appLanguage?.let(::normalizeTmdbTrailerLanguage) ?: return normalizeTmdbTrailerLanguage(tmdbLanguage)
    val tmdb = normalizeTmdbTrailerLanguage(tmdbLanguage)
    return if (!app.contains('-') && tmdb.substringBefore('-') == app && tmdb.contains('-')) tmdb else app
}

private val LATIN_AMERICAN_REGIONS = setOf(
    "MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU", "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR", "US", "419"
)

/** 0: the preferred region, 1: Latin American Spanish when that is the preference, 2: anything else. */
internal fun regionRank(iso31661: String?, preferredLanguageCode: String): Int {
    val region = preferredLanguageCode.substringAfter('-', "").uppercase().takeIf { it.isNotEmpty() } ?: return 2
    val candidate = iso31661?.trim()?.uppercase() ?: return 2
    return when {
        candidate == region -> 0
        preferredLanguageCode.startsWith("es", ignoreCase = true) && region in LATIN_AMERICAN_REGIONS &&
            candidate in LATIN_AMERICAN_REGIONS -> 1
        else -> 2
    }
}

internal fun normalizeTmdbMediaType(type: String?): String? {
    return when (type?.lowercase()) {
        "movie", "film" -> "movie"
        "tv", "series", "show", "tvshow" -> "tv"
        else -> null
    }
}

internal suspend fun findNotflixTrailerCandidates(
    language: String,
    fetch: suspend (String) -> List<TmdbVideoResult>
): List<TmdbVideoResult> {
    val locale = normalizeTmdbTrailerLanguage(language)
    val base = locale.substringBefore('-')
    val locales = if (base == "es") {
        listOf(locale.takeUnless { it == "es" } ?: "es-ES", "es-ES", "es-MX", "es")
    } else listOf(locale, base)
    for (candidate in locales.distinct()) {
        val videos = rankTmdbVideoCandidates(
            fetch(candidate).filter { matchesNotflixTrailerLanguage(it.iso6391, locale) },
            preferredLanguageCode = locale
        )
        if (videos.isNotEmpty()) return videos
    }
    // Fallback to English TMDB trailers if no trailer exists in the app's language.
    if (base != "en") {
        val enVideos = rankTmdbVideoCandidates(
            // A video with no language could be in any language: only real English trailers.
            fetch(TMDB_TRAILER_FALLBACK_LANGUAGE).filter { matchesNotflixTrailerLanguage(it.iso6391, TMDB_TRAILER_FALLBACK_LANGUAGE) },
            preferredLanguageCode = TMDB_TRAILER_FALLBACK_LANGUAGE
        )
        if (enVideos.isNotEmpty()) return enVideos
    }
    return emptyList()
}

internal fun matchesNotflixTrailerLanguage(candidate: String?, appLanguage: String): Boolean {
    val code = candidate?.trim()?.substringBefore('-')?.substringBefore('_')?.lowercase() ?: return false
    val preferred = normalizeTmdbTrailerLanguage(appLanguage).substringBefore('-')
    return code == preferred || (preferred == "es" && code in setOf("spa", "esp"))
}

/**
 * Ranks candidates for the user's chosen TMDB trailer language first (e.g. "en-US",
 * "fr-FR"), falling back to English as a safety net when nothing matches that
 * language, and only then to whatever else is available.
 */
internal fun rankTmdbVideoCandidates(
    results: List<TmdbVideoResult>,
    preferredLanguageCode: String = TMDB_TRAILER_FALLBACK_LANGUAGE
): List<TmdbVideoResult> {
    val preferredLanguage = preferredLanguageCode.substringBefore('-').lowercase()

    fun languageRank(iso6391: String?): Int {
        val lang = iso6391?.trim()?.lowercase()
        return when {
            lang == preferredLanguage -> 0
            lang == "en" -> 1
            else -> 2
        }
    }

    return results
        .asSequence()
        .filter { (it.site ?: "").equals("YouTube", ignoreCase = true) }
        .filter { !it.key.isNullOrBlank() }
        .filter {
            val normalizedType = it.type?.trim()?.lowercase()
            normalizedType == "trailer" || normalizedType == "teaser"
        }
        .distinctBy { it.key }
        .sortedWith(
            compareBy<TmdbVideoResult> { languageRank(it.iso6391) }
                // Same language from another country (Castilian vs Latin American Spanish) comes last.
                .thenBy { if (languageRank(it.iso6391) == 0) regionRank(it.iso31661, preferredLanguageCode) else 2 }
                .thenBy { videoTypePriority(it.type) }
                .thenBy { if (it.official == true) 0 else 1 }
                .thenByDescending { it.size ?: 0 }
                .thenByDescending { parsePublishedAtEpoch(it.publishedAt) }
        )
        .toList()
}

private fun videoTypePriority(type: String?): Int {
    return when (type?.trim()?.lowercase()) {
        "trailer" -> 0
        "teaser" -> 1
        else -> 2
    }
}

private fun parsePublishedAtEpoch(value: String?): Long {
    if (value.isNullOrBlank()) return Long.MIN_VALUE
    return runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(Long.MIN_VALUE)
}
