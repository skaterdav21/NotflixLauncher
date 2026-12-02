package com.notflix.mobile.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.age.AgeLevel
import com.notflix.mobile.age.NotflixAgeRatings
import com.notflix.mobile.age.displayRating
import com.notflix.mobile.streams.NotflixProfileContext
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionFilters
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSort
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_kids_row_adventures
import nuvio.composeapp.generated.resources.extras_kids_row_bedtime
import nuvio.composeapp.generated.resources.extras_kids_row_comedy
import nuvio.composeapp.generated.resources.extras_kids_row_fantasy
import nuvio.composeapp.generated.resources.extras_kids_row_new_releases
import nuvio.composeapp.generated.resources.notflix_kids_folder_animated_series
import nuvio.composeapp.generated.resources.notflix_kids_folder_family_series
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_animated_movies
import nuvio.composeapp.generated.resources.notflix_tv_home_folder_family_movies
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class KidsHomeRow(
    val id: String,
    val label: StringResource,
    val media: TmdbCollectionMediaType,
    val genre: String,
    val fallbackGenre: String,
    val withoutGenres: String? = "27,53,80,10752",
    val sortBy: String = TmdbCollectionSort.POPULAR_DESC.value,
    val voteCountGte: Int? = 20,
    val runtimeGte: Int? = null,
    val runtimeLte: Int? = null,
    val releaseDateGte: String? = null,
) {
    AnimatedMovies("kids-animacion", Res.string.notflix_tv_home_folder_animated_movies, TmdbCollectionMediaType.MOVIE, "16", "Animation", voteCountGte = 25),
    FamilyMovies("kids-familia", Res.string.notflix_tv_home_folder_family_movies, TmdbCollectionMediaType.MOVIE, "10751", "Family", voteCountGte = 25),
    AdventuresMovies("kids-aventuras", Res.string.extras_kids_row_adventures, TmdbCollectionMediaType.MOVIE, "10751,12", "Adventure", voteCountGte = 20),
    ComedyMovies("kids-comedia", Res.string.extras_kids_row_comedy, TmdbCollectionMediaType.MOVIE, "10751,35", "Comedy", voteCountGte = 20),
    FantasyMovies("kids-fantasia", Res.string.extras_kids_row_fantasy, TmdbCollectionMediaType.MOVIE, "10751,14", "Fantasy", voteCountGte = 20),
    NewReleasesMovies("kids-estrenos", Res.string.extras_kids_row_new_releases, TmdbCollectionMediaType.MOVIE, "16|10751", "Animation", voteCountGte = 10, releaseDateGte = "2024-01-01"),
    BedtimeShortMovies("kids-cortas-dormir", Res.string.extras_kids_row_bedtime, TmdbCollectionMediaType.MOVIE, "16|10751", "Family", sortBy = TmdbCollectionSort.VOTE_AVERAGE_DESC.value, voteCountGte = 25, runtimeGte = 40, runtimeLte = 95),
    AnimatedSeries("kids-series-animacion", Res.string.notflix_kids_folder_animated_series, TmdbCollectionMediaType.TV, "16", "Animation", withoutGenres = "80,18,10768", voteCountGte = null),
    FamilySeries("kids-series-familia", Res.string.notflix_kids_folder_family_series, TmdbCollectionMediaType.TV, "10762", "Family", withoutGenres = null, voteCountGte = null);

    val movie get() = media == TmdbCollectionMediaType.MOVIE
    fun source(broad: Boolean, usFallback: Boolean = false) = CollectionSource(
        provider = "tmdb",
        tmdbSourceType = "discover",
        mediaType = media.value,
        sortBy = sortBy,
        filters = TmdbCollectionFilters(
            withGenres = if (this == AnimatedSeries && !broad) "16,10762" else genre,
            withoutGenres = withoutGenres,
            certificationCountry = when {
                !movie || broad -> null
                usFallback -> "US"
                else -> "ES"
            },
            certification = when {
                !movie || broad -> null
                usFallback -> "G"
                else -> "A|Ai"
            },
            voteCountGte = voteCountGte,
            runtimeGte = runtimeGte,
            runtimeLte = runtimeLte,
            releaseDateGte = releaseDateGte,
        ),
    )
}

private object NotflixKidsRowMemory {
    var cacheKey: String? = null
    var sections: List<HomeCatalogSection>? = null
}

/** Same transient rows as Kids on TV. Home applies its existing age and hidden-title filters. */
@Composable
internal fun rememberNotflixKidsRows(context: NotflixProfileContext): List<HomeCatalogSection>? {
    val options = rememberNotflixPosterOptions()
    val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
    val titles = KidsHomeRow.entries.map { stringResource(it.label) }
    val memoryKey = "${context.profileId}:${options.tmdbEnabled}:${options.language}"
    val cachedInitial = androidx.compose.runtime.remember(memoryKey) {
        if (NotflixKidsRowMemory.cacheKey == memoryKey) NotflixKidsRowMemory.sections else null
    }
    val rows by key(context.profileId, options.tmdbEnabled, options.language, titles, addons.addons) {
        produceState<List<HomeCatalogSection>?>(cachedInitial) {
            if (cachedInitial != null && cachedInitial.size >= KidsHomeRow.entries.size) {
                return@produceState
            }
            coroutineScope {
                KidsHomeRow.entries.forEachIndexed { index, row ->
                    launch {
                        val type = if (row.movie) "movie" else "series"
                        val target = CatalogTarget.Kids(row.id, type)
                        loadKidsPreview(
                            loadPage = { cursor ->
                                try {
                                    fetchKidsCatalogPage(target, cursor, addons.addons, languageOverride = options.language)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    CatalogPage(emptyList(), 0, null)
                                }
                            },
                            publish = { items ->
                                if (context.isCurrent()) {
                                    val section = HomeCatalogSection(row.id, titles[index], "", "", target, items)
                                    val updated = (value.orEmpty().filterNot { it.key == row.id } + section)
                                        .sortedBy { candidate -> KidsHomeRow.entries.indexOfFirst { it.id == candidate.key } }
                                    value = updated
                                    NotflixKidsRowMemory.cacheKey = memoryKey
                                    NotflixKidsRowMemory.sections = updated
                                }
                            },
                        )
                    }
                }
            }
            if (context.isCurrent() && value == null) value = emptyList()
        }
    }
    return rows
}

private const val KIDS_PREVIEW_TARGET = 30
private const val KIDS_PREVIEW_MAX_PAGES = 4
private const val BROAD_DISCOVER = 1_000
private const val ADDON_CATALOG = 10_000

internal suspend fun loadKidsPreview(
    loadPage: suspend (Int) -> CatalogPage,
    publish: (List<MetaPreview>) -> Unit,
) {
    var cursor = 0
    var items = emptyList<MetaPreview>()
    repeat(KIDS_PREVIEW_MAX_PAGES) {
        val page = loadPage(cursor)
        val merged = (items + page.items).distinctBy(MetaPreview::stableKey)
        if (merged.size > items.size) {
            items = merged.take(KIDS_PREVIEW_TARGET)
            publish(items)
        }
        if (items.size >= KIDS_PREVIEW_TARGET) return
        cursor = page.nextSkip?.takeIf { it > cursor } ?: return
    }
}

/** The same age-checked data feeds the preview rows and the full grid. */
internal suspend fun fetchKidsCatalogPage(
    target: CatalogTarget.Kids,
    cursor: Int,
    addons: List<ManagedAddon> = AddonRepository.uiState.value.addons,
    languageOverride: String? = null,
): CatalogPage {
    val row = KidsHomeRow.entries.first { it.id == target.rowId }
    val hasBroadDiscover = row.movie || row == KidsHomeRow.AnimatedSeries
    val addonTarget = NotflixHomeCollection.catalogTarget(
        NotflixHomeCollection.folder(row.id, "", target.contentType, "top", row.fallbackGenre), addons,
    )
    val addonCursor = if (addonTarget != null) ADDON_CATALOG else null
    val tmdbAvailable = TmdbSettingsRepository.snapshot().enabled
    val resolvedLanguage = languageOverride?.takeIf { it.isNotBlank() }
        ?: com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage.value
            .takeIf { it != com.nuvio.app.features.settings.AppLanguage.DEVICE }
            ?.code
    val page = if (tmdbAvailable && cursor < ADDON_CATALOG) {
        val broad = cursor >= BROAD_DISCOVER
        val sourcePage = if (broad) cursor - BROAD_DISCOVER + 1 else cursor.coerceAtLeast(1)
        val result = try {
            if (row.movie && !broad && sourcePage == 1) {
                coroutineScope {
                    val esDeferred = async { runCatching { TmdbCollectionSourceResolver.resolve(row.source(false, usFallback = false), 1, resolvedLanguage) }.getOrNull() }
                    val usDeferred = async { runCatching { TmdbCollectionSourceResolver.resolve(row.source(false, usFallback = true), 1, resolvedLanguage) }.getOrNull() }
                    val es = esDeferred.await()
                    val us = usDeferred.await()
                    val merged = (es?.items.orEmpty() + us?.items.orEmpty()).distinctBy(MetaPreview::stableKey)
                    CatalogPage(
                        items = merged,
                        rawItemCount = merged.size,
                        nextSkip = es?.nextSkip ?: us?.nextSkip,
                    )
                }
            } else {
                TmdbCollectionSourceResolver.resolve(row.source(broad), sourcePage, resolvedLanguage)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val next = result?.nextSkip?.takeIf { it > sourcePage }
            ?.let { if (broad) BROAD_DISCOVER + it - 1 else it }
            ?: if (!broad && hasBroadDiscover) BROAD_DISCOVER else addonCursor
        CatalogPage(result?.items.orEmpty(), result?.rawItemCount ?: 0, next)
    } else if (addonTarget != null) {
        val skip = (cursor - ADDON_CATALOG).coerceAtLeast(0)
        val result = fetchCatalogPage(
            manifestUrl = addonTarget.manifestUrl,
            type = addonTarget.contentType,
            catalogId = addonTarget.catalogId,
            genre = addonTarget.genre,
            skip = skip.takeIf { it > 0 },
        )
        result.copy(nextSkip = result.nextSkip?.takeIf { addonTarget.supportsPagination && it > skip }?.plus(ADDON_CATALOG))
    } else {
        CatalogPage(emptyList(), 0, null)
    }
    val candidates = if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
        page.items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
    } else page.items
    return page.copy(items = verifiedKidsItems(candidates, NotflixAgeRatings::resolve).map { item ->
        item.copy(genres = item.genres.ifEmpty { listOf(row.fallbackGenre) })
    })
}

internal suspend fun verifiedKidsItems(
    items: List<MetaPreview>,
    resolveRating: suspend (MetaPreview) -> AgeLevel?,
): List<MetaPreview> = coroutineScope {
        items.distinctBy(MetaPreview::stableKey).map { item ->
            async {
                if (resolveRating(item) != AgeLevel.TP) return@async null
                item.copy(ageRating = AgeLevel.TP.displayRating())
            }
        }.awaitAll().filterNotNull()
}
