package com.nuvio.tv.core.tmdb

import android.util.Log
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.RatingSource
import com.nuvio.tv.domain.model.TmdbSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "MetaPreviewEnricher"
private const val ENRICHMENT_CONCURRENCY = 4

@Singleton
class MetaPreviewEnricher @Inject constructor(
    private val tmdbService: TmdbService,
    private val tmdbMetadataService: TmdbMetadataService,
    private val mdbListRepository: MDBListRepository
) {
    suspend fun enrich(
        items: List<MetaPreview>,
        settings: TmdbSettings,
        mdbSettings: MDBListSettings? = null
    ): List<MetaPreview> = enrichMarked(items, settings, mdbSettings).map { it.first }

    /**
     * Notflix billboard: titles whose synopsis TMDB has in the app language go first; the ones left on the
     * English fallback only fill the carousel when fewer than [minTranslated] translated titles remain.
     */
    suspend fun enrichBillboard(
        items: List<MetaPreview>,
        settings: TmdbSettings,
        mdbSettings: MDBListSettings? = null,
        minTranslated: Int = 4
    ): List<MetaPreview> {
        val marked = enrichMarked(items, settings, mdbSettings)
        val translated = marked.filter { it.second }.map { it.first }
        return if (translated.size >= minTranslated || translated.size == marked.size) translated
        else translated + marked.filterNot { it.second }.map { it.first }
    }

    private suspend fun enrichMarked(
        items: List<MetaPreview>,
        settings: TmdbSettings,
        mdbSettings: MDBListSettings?
    ): List<Pair<MetaPreview, Boolean>> {
        if (items.isEmpty()) return emptyList()
        val mdbEnabled = mdbSettings != null &&
            mdbListRepository.isAvailable(mdbSettings) &&
            mdbSettings.showOnHero

        return coroutineScope {
            val semaphore = Semaphore(ENRICHMENT_CONCURRENCY)
            items.map { item ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            enrichItem(item, settings, mdbSettings.takeIf { mdbEnabled })
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Enrichment failed for ${item.id}: ${e.message}")
                            item to true
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun enrichItem(
        item: MetaPreview,
        settings: TmdbSettings,
        mdbSettings: MDBListSettings?
    ): Pair<MetaPreview, Boolean> = coroutineScope {
        val tmdbDeferred = async {
            val tmdbId = tmdbService.ensureTmdbId(item.id, item.apiType, fallbackImdbId = item.imdbId) ?: return@async null
            tmdbId.toIntOrNull()?.let { numericId ->
                runCatching { tmdbService.tmdbToImdb(numericId, item.apiType) }
            }
            tmdbMetadataService.fetchEnrichment(
                tmdbId = tmdbId,
                contentType = item.type,
                language = settings.language
            )
        }
        val mdbDeferred = mdbSettings?.let {
            async {
                runCatching {
                    mdbListRepository.getRatingsForMeta(
                        meta = item.toRatingsMeta(),
                        fallbackItemId = item.id,
                        fallbackItemType = item.apiType
                    )
                }.getOrNull()
            }
        }

        val enrichment = tmdbDeferred.await()
        val mdbResult = mdbDeferred?.await()

        var enriched = item
        if (mdbResult != null && mdbSettings != null) {
            val imdbFromMdbList = mdbResult.ratings.imdb?.toFloat()
            enriched = enriched.copy(
                mdbListRatings = mdbResult.ratings,
                mdbListRatingOrder = mdbSettings.ratingOrder,
                imdbRating = imdbFromMdbList ?: enriched.imdbRating,
                // M57: the value came from IMDb; without one, the addon's source stays.
                ratingSource = if (imdbFromMdbList != null) RatingSource.IMDB else enriched.ratingSource
            )
        }

        if (enrichment == null) return@coroutineScope enriched to true

        if (settings.useArtwork) {
            enriched = enriched.copy(
                background = enrichment.backdrop ?: enriched.background,
                logo = enrichment.logo ?: enriched.logo,
                poster = enrichment.poster ?: enriched.poster
            )
        }

        if (settings.useBasicInfo) {
            enriched = enriched.withLocalizedTmdbText(enrichment).copy(
                genres = if (enrichment.genres.isNotEmpty()) enrichment.genres else enriched.genres,
                imdbRating = enriched.imdbRating
            )
        }

        if (settings.useDetails) {
            enriched = enriched.copy(
                runtime = enrichment.runtimeMinutes?.toString() ?: enriched.runtime,
                status = enrichment.status ?: enriched.status,
                ageRating = enrichment.ageRating ?: enriched.ageRating,
                country = enrichment.countries?.joinToString(", ") ?: enriched.country,
                language = enrichment.language ?: enriched.language
            )
        }

        enriched to (!settings.useBasicInfo || enrichment.descriptionTranslated)
    }

    private fun MetaPreview.toRatingsMeta(): Meta = Meta(
        id = id, type = type, name = name,
        poster = poster, posterShape = posterShape,
        background = background, logo = logo,
        description = description, releaseInfo = releaseInfo,
        imdbRating = imdbRating, genres = genres,
        runtime = runtime, director = director,
        cast = emptyList(), videos = emptyList(),
        country = country, awards = null,
        language = language, links = links,
        imdbId = imdbId,
        ratingSource = ratingSource
    )
}
