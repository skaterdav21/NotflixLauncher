package com.notflix.mobile.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.nuvio.app.core.poster.CustomPosterFallbackInterceptor
import com.nuvio.app.core.poster.CustomPosterUrlResolver
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

internal data class NotflixPosterOptions(
    val language: String,
    val tmdbEnabled: Boolean,
    val useArtwork: Boolean,
    val explore: Boolean,
    /** A custom poster source (BetterPoster, RPDB…) is on for Home: TMDB must not cover it. */
    val customPosters: Boolean = false,
) {
    fun localizes(item: MetaPreview): Boolean =
        !(customPosters && !explore && item.hasCustomPoster()) && tmdbEnabled && useArtwork &&
            item.posterShape == PosterShape.Poster && (explore || !language.startsWith("en", ignoreCase = true))
}

/** The custom poster overlay keeps the catalog's poster in rawPosterUrl; only then is there one to keep. */
internal fun MetaPreview.hasCustomPoster(): Boolean =
    !rawPosterUrl.isNullOrBlank() && !poster.isNullOrBlank() && poster != rawPosterUrl

internal data class NotflixPosterArt(
    val url: String?,
    val fallbackUrl: String? = null,
    val rating: Double? = null,
    val pending: Boolean = false,
)

private const val POSTER_ARTWORK_TIMEOUT_MS = 1_200L

private data class PosterLookup(
    val artwork: TmdbMetadataService.LocalizedArtwork?,
    val pending: Boolean,
    val complete: Boolean,
)

@Composable
internal fun rememberNotflixPosterOptions(explore: Boolean = false): NotflixPosterOptions {
    val selectedAppLanguage by com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage
        .collectAsStateWithLifecycle()
    val language = if (selectedAppLanguage != com.nuvio.app.features.settings.AppLanguage.DEVICE) {
        selectedAppLanguage.code
    } else {
        Locale.current.toLanguageTag()
    }
    val settings by remember {
        TmdbSettingsRepository.snapshot()
        TmdbSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val posterPattern by remember {
        com.nuvio.app.core.poster.CustomPosterUrlRepository.ensureLoaded()
        com.nuvio.app.core.poster.CustomPosterUrlRepository.pattern
    }.collectAsStateWithLifecycle()
    val posterScreens by com.nuvio.app.core.poster.CustomPosterUrlRepository.enabledScreens.collectAsStateWithLifecycle()
    val customPosters = posterPattern.isNotBlank() && com.nuvio.app.core.poster.CustomPosterScreen.HOME in posterScreens
    return NotflixPosterOptions(language, settings.enabled, settings.useArtwork, explore, customPosters)
}

internal fun cleanExplorePosterUrl(item: MetaPreview): String? =
    sequenceOf(item.rawPosterUrl, item.poster).filterNotNull()
        .firstOrNull { it.isNotBlank() && !CustomPosterUrlResolver.isRatingPosterUrl(it) }

internal fun MetaPreview.notflixPosterRating(): Double? =
    imdbRating?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }

internal fun chooseNotflixPoster(
    catalogPoster: String?,
    localizedPoster: String?,
    otherTmdbPoster: String?,
    pending: Boolean,
): String? = if (pending) null else localizedPoster ?: catalogPoster ?: otherTmdbPoster

@Composable
internal fun rememberNotflixPoster(
    item: MetaPreview,
    options: NotflixPosterOptions,
    catalogPoster: String? = item.poster?.takeIf(String::isNotBlank) ?: item.rawPosterUrl?.takeIf(String::isNotBlank),
    showRating: Boolean = false,
    resolveArtwork: Boolean = true,
): NotflixPosterArt {
    val localize = resolveArtwork && options.localizes(item)
    val catalogRating = if (showRating) item.notflixPosterRating() else null
    val fetchRating = options.tmdbEnabled && item.posterShape == PosterShape.Poster &&
        showRating && catalogRating == null
    val active = LocalScreenActive.current
    val lookup by key(item.type, item.id, options.language, localize, fetchRating) {
        val cached = remember {
            if (localize || fetchRating) TmdbMetadataService.cachedLocalizedArtwork(item.id, item.type, options.language)
            else null
        }
        val complete = (!localize && !fetchRating) || (cached != null && (!fetchRating || cached.includesRating))
        produceState(PosterLookup(cached, localize && cached == null, complete), active) {
            if (active && !value.complete) {
                val previous = value.artwork
                val artwork = withTimeoutOrNull(POSTER_ARTWORK_TIMEOUT_MS) {
                    TmdbMetadataService.fetchLocalizedArtwork(item.id, item.type, options.language, includeRating = fetchRating)
                }
                // An upgrade made solely for the rating must not replace already selected artwork.
                val resolved = if (localize && previous != null && artwork != null) {
                    previous.copy(rating = artwork.rating, includesRating = artwork.includesRating)
                } else artwork ?: previous
                value = PosterLookup(resolved, pending = false, complete = true)
            }
        }
    }
    val cleanCatalog = if (options.explore) remember(item.poster, item.rawPosterUrl) { cleanExplorePosterUrl(item) }
    else catalogPoster
    val artwork = lookup.artwork?.takeIf { localize }
    val poster = chooseNotflixPoster(cleanCatalog, artwork?.localizedOrNeutralPoster, artwork?.poster, lookup.pending)
    return NotflixPosterArt(
        url = poster,
        // A custom poster (BetterPoster…) that fails, e.g. a title without an IMDb id, falls back to the catalog's own.
        fallbackUrl = (item.rawPosterUrl?.takeIf { it.isNotBlank() } ?: cleanCatalog)?.takeIf { poster != null && it != poster },
        rating = if (showRating) catalogRating ?: lookup.artwork?.rating else null,
        pending = lookup.pending,
    )
}

@Composable
internal fun rememberNotflixPosterRequest(
    poster: NotflixPosterArt,
    widthPx: Int? = null,
    heightPx: Int? = null,
): ImageRequest? {
    val context = LocalPlatformContext.current
    return remember(poster.url, poster.fallbackUrl, widthPx, heightPx, context) {
        poster.url?.let { url ->
            ImageRequest.Builder(context).data(url)
                .apply {
                    if (widthPx != null && heightPx != null && widthPx > 0 && heightPx > 0) {
                        size(widthPx, heightPx)
                        precision(coil3.size.Precision.INEXACT)
                    }
                    poster.fallbackUrl?.let {
                        memoryCacheKeyExtras(mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to it))
                    }
                }.build()
        }
    }
}

internal fun nearbyPosters(lastVisible: Int, itemCount: Int): IntRange =
    (lastVisible + 1) until minOf(lastVisible + 3, itemCount)

private val posterPrefetchSlots = Semaphore(3)

@Composable
internal fun PrefetchNotflixRowPosters(
    homeListState: LazyListState,
    state: LazyListState,
    items: List<MetaPreview>,
    options: NotflixPosterOptions,
    widthPx: Int = 360,
    heightPx: Int = 540,
) {
    val context = LocalPlatformContext.current
    if (!LocalScreenActive.current) return
    LaunchedEffect(homeListState, state, items, options, widthPx, heightPx, context) {
        val loader = SingletonImageLoader.get(context)
        val prefetched = mutableSetOf<String>()
        snapshotFlow {
            if (homeListState.isScrollInProgress || state.isScrollInProgress) null
            else state.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        }.collectLatest { lastVisible ->
            if (lastVisible == null) return@collectLatest
            delay(50)
            for (index in nearbyPosters(lastVisible, items.size)) {
                val item = items[index]
                posterPrefetchSlots.withPermit {
                    val artwork = if (options.localizes(item)) {
                        withTimeoutOrNull(POSTER_ARTWORK_TIMEOUT_MS) {
                            TmdbMetadataService.fetchLocalizedArtwork(item.id, item.type, options.language)
                        } ?: return@withPermit
                    } else null
                    val catalog = item.poster?.takeIf(String::isNotBlank) ?: item.rawPosterUrl?.takeIf(String::isNotBlank)
                    val url = chooseNotflixPoster(catalog, artwork?.localizedOrNeutralPoster, artwork?.poster, pending = false)
                    if (url != null && url !in prefetched) {
                        // Warm Coil's memory cache at the exact card bounds so scrolled-in cards paint on Frame 0.
                        val fallbackUrl = (item.rawPosterUrl?.takeIf { it.isNotBlank() } ?: catalog)?.takeIf { it != url }
                        val result = loader.execute(
                            ImageRequest.Builder(context).data(url)
                                .size(widthPx, heightPx)
                                .precision(coil3.size.Precision.INEXACT)
                                .apply {
                                    fallbackUrl?.let {
                                        memoryCacheKeyExtras(mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to it))
                                    }
                                }
                                .build(),
                        )
                        if (result is coil3.request.SuccessResult) prefetched.add(url)
                    }
                }
            }
        }
    }
}
