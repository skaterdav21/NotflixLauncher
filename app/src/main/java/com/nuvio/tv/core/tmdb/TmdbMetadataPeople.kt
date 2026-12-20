package com.nuvio.tv.core.tmdb

import android.util.Log
import com.nuvio.tv.data.remote.api.TmdbPersonCreditCast
import com.nuvio.tv.data.remote.api.TmdbPersonCreditCrew
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PersonDetail
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.RatingSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import com.nuvio.tv.BuildConfig

private const val TAG = "TmdbMetadataService"
private val TMDB_API_KEY = BuildConfig.TMDB_API_KEY

suspend fun TmdbMetadataService.fetchPersonDetail(
    personId: Int,
    preferCrewCredits: Boolean? = null,
    language: String = "en"
): PersonDetail? =
    withContext(ioDispatcher) {
        if (!tmdbEnabled()) return@withContext null
        val normalizedLanguage = normalizeTmdbLanguage(language)
        val cacheKey = "$personId:${preferCrewCredits?.toString() ?: "auto"}:$normalizedLanguage"
        personCache[cacheKey]?.let { return@withContext it }

        try {
            val (person, credits) = coroutineScope {
                val personDeferred = async {
                    tmdbApi.getPersonDetails(personId, tmdbKey(), normalizedLanguage).body()
                }
                val creditsDeferred = async {
                    tmdbApi.getPersonCombinedCredits(personId, tmdbKey(), normalizedLanguage).body()
                }
                Pair(personDeferred.await(), creditsDeferred.await())
            }

            if (person == null) return@withContext null

            val isCjkLanguage = normalizedLanguage.startsWith("ja") ||
                normalizedLanguage.startsWith("ko") ||
                normalizedLanguage.startsWith("zh")

            val shouldFetchEnglishPerson = normalizedLanguage != "en" &&
                (person.biography.isNullOrBlank() || (!isCjkLanguage && person.name != null && containsCjkOrHangul(person.name) && (person.originalName == null || containsCjkOrHangul(person.originalName))))
            val shouldFetchEnglishCredits = normalizedLanguage != "en" &&
                !isCjkLanguage &&
                personCreditsContainCjkTitles(credits)

            val (englishPerson, englishCredits) = if (shouldFetchEnglishPerson || shouldFetchEnglishCredits) {
                coroutineScope {
                    val englishPersonDeferred = async {
                        if (shouldFetchEnglishPerson) {
                            runCatching {
                                tmdbApi.getPersonDetails(personId, tmdbKey(), "en").body()
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                    val englishCreditsDeferred = async {
                        if (shouldFetchEnglishCredits) {
                            runCatching {
                                tmdbApi.getPersonCombinedCredits(personId, tmdbKey(), "en").body()
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                    Pair(englishPersonDeferred.await(), englishCreditsDeferred.await())
                }
            } else {
                Pair(null, null)
            }

            val englishTitlesById = englishCreditTitlesById(englishCredits)

            // If biography is empty and language is not English, fetch English fallback
            val biography = if (person.biography.isNullOrBlank() && normalizedLanguage != "en") {
                englishPerson?.biography
            } else {
                person.biography
            }?.takeIf { it.isNotBlank() }

            val resolvedPersonName = resolveDisplayLabel(
                localized = person.name,
                original = person.originalName,
                fallbackEnglish = englishPerson?.name,
                preferredLanguage = normalizedLanguage
            ) ?: "Unknown"

            val preferCrewFilmography = preferCrewCredits ?: shouldPreferCrewCredits(person.knownForDepartment)

            val castMovieCredits = mapMovieCreditsFromCast(
                credits?.cast.orEmpty(),
                normalizedLanguage,
                englishTitlesById
            )
            val crewMovieCredits = mapMovieCreditsFromCrew(
                credits?.crew.orEmpty(),
                normalizedLanguage,
                englishTitlesById
            )
            val movieCredits = when {
                preferCrewFilmography && crewMovieCredits.isNotEmpty() -> crewMovieCredits
                castMovieCredits.isNotEmpty() -> castMovieCredits
                else -> crewMovieCredits
            }

            val castTvCredits = mapTvCreditsFromCast(
                credits?.cast.orEmpty(),
                normalizedLanguage,
                englishTitlesById
            )
            val crewTvCredits = mapTvCreditsFromCrew(
                credits?.crew.orEmpty(),
                normalizedLanguage,
                englishTitlesById
            )
            val tvCredits = when {
                preferCrewFilmography && crewTvCredits.isNotEmpty() -> crewTvCredits
                castTvCredits.isNotEmpty() -> castTvCredits
                else -> crewTvCredits
            }

            val detail = PersonDetail(
                tmdbId = person.id,
                name = resolvedPersonName,
                biography = biography,
                birthday = person.birthday?.takeIf { it.isNotBlank() },
                deathday = person.deathday?.takeIf { it.isNotBlank() },
                placeOfBirth = person.placeOfBirth?.takeIf { it.isNotBlank() },
                profilePhoto = buildImageUrl(person.profilePath, "w500"),
                knownFor = person.knownForDepartment?.takeIf { it.isNotBlank() },
                movieCredits = movieCredits,
                tvCredits = tvCredits
            )
            personCache[cacheKey] = detail
            detail
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch person detail: ${e.message}", e)
            null
        }
    }
internal fun TmdbMetadataService.shouldPreferCrewCredits(knownForDepartment: String?): Boolean {
    val department = knownForDepartment?.trim()?.lowercase() ?: return false
    if (department.isBlank()) return false
    return department != "acting" && department != "actors"
}
internal fun TmdbMetadataService.mapMovieCreditsFromCast(
    cast: List<TmdbPersonCreditCast>,
    preferredLanguage: String,
    englishTitlesById: Map<Int, String>
): List<MetaPreview> {
    val seenMovieIds = mutableSetOf<Int>()
    return cast
        .filter { it.mediaType == "movie" && it.posterPath != null }
        .sortedByDescending { it.voteAverage ?: 0.0 }
        .mapNotNull { credit ->
            if (!seenMovieIds.add(credit.id)) return@mapNotNull null
            val title = resolveDisplayLabel(
                localized = credit.title ?: credit.name,
                original = credit.originalTitle ?: credit.originalName,
                fallbackEnglish = englishTitlesById[credit.id],
                preferredLanguage = preferredLanguage
            ) ?: return@mapNotNull null
            val year = credit.releaseDate?.take(4)
            MetaPreview(
                id = "tmdb:${credit.id}",
                type = ContentType.MOVIE,
                name = title,
                poster = buildImageUrl(credit.posterPath, "w500"),
                posterShape = PosterShape.POSTER,
                background = buildImageUrl(credit.backdropPath, "w1280"),
                logo = null,
                description = credit.overview?.takeIf { it.isNotBlank() },
                releaseInfo = year,
                imdbRating = credit.voteAverage?.toFloat(),
                ratingSource = RatingSource.TMDB,
                genres = emptyList()
            )
        }
}
internal fun TmdbMetadataService.mapMovieCreditsFromCrew(
    crew: List<TmdbPersonCreditCrew>,
    preferredLanguage: String,
    englishTitlesById: Map<Int, String>
): List<MetaPreview> {
    val seenMovieIds = mutableSetOf<Int>()
    return crew
        .filter { it.mediaType == "movie" && it.posterPath != null }
        .sortedByDescending { it.voteAverage ?: 0.0 }
        .mapNotNull { credit ->
            if (!seenMovieIds.add(credit.id)) return@mapNotNull null
            val title = resolveDisplayLabel(
                localized = credit.title ?: credit.name,
                original = credit.originalTitle ?: credit.originalName,
                fallbackEnglish = englishTitlesById[credit.id],
                preferredLanguage = preferredLanguage
            ) ?: return@mapNotNull null
            val year = credit.releaseDate?.take(4)
            MetaPreview(
                id = "tmdb:${credit.id}",
                type = ContentType.MOVIE,
                name = title,
                poster = buildImageUrl(credit.posterPath, "w500"),
                posterShape = PosterShape.POSTER,
                background = buildImageUrl(credit.backdropPath, "w1280"),
                logo = null,
                description = credit.overview?.takeIf { it.isNotBlank() },
                releaseInfo = year,
                imdbRating = credit.voteAverage?.toFloat(),
                ratingSource = RatingSource.TMDB,
                genres = emptyList()
            )
        }
}
internal fun TmdbMetadataService.mapTvCreditsFromCast(
    cast: List<TmdbPersonCreditCast>,
    preferredLanguage: String,
    englishTitlesById: Map<Int, String>
): List<MetaPreview> {
    val seenTvIds = mutableSetOf<Int>()
    return cast
        .filter { it.mediaType == "tv" && it.posterPath != null && !it.isTalkShowGuestAppearance() }
        .sortedByDescending { it.voteAverage ?: 0.0 }
        .mapNotNull { credit ->
            if (!seenTvIds.add(credit.id)) return@mapNotNull null
            val title = resolveDisplayLabel(
                localized = credit.name ?: credit.title,
                original = credit.originalName ?: credit.originalTitle,
                fallbackEnglish = englishTitlesById[credit.id],
                preferredLanguage = preferredLanguage
            ) ?: return@mapNotNull null
            val year = credit.firstAirDate?.take(4)
            MetaPreview(
                id = "tmdb:${credit.id}",
                type = ContentType.SERIES,
                name = title,
                poster = buildImageUrl(credit.posterPath, "w500"),
                posterShape = PosterShape.POSTER,
                background = buildImageUrl(credit.backdropPath, "w1280"),
                logo = null,
                description = credit.overview?.takeIf { it.isNotBlank() },
                releaseInfo = year,
                imdbRating = credit.voteAverage?.toFloat(),
                ratingSource = RatingSource.TMDB,
                genres = emptyList()
            )
        }
}
internal fun TmdbMetadataService.mapTvCreditsFromCrew(
    crew: List<TmdbPersonCreditCrew>,
    preferredLanguage: String,
    englishTitlesById: Map<Int, String>
): List<MetaPreview> {
    val seenTvIds = mutableSetOf<Int>()
    return crew
        .filter { it.mediaType == "tv" && it.posterPath != null }
        .sortedByDescending { it.voteAverage ?: 0.0 }
        .mapNotNull { credit ->
            if (!seenTvIds.add(credit.id)) return@mapNotNull null
            val title = resolveDisplayLabel(
                localized = credit.name ?: credit.title,
                original = credit.originalName ?: credit.originalTitle,
                fallbackEnglish = englishTitlesById[credit.id],
                preferredLanguage = preferredLanguage
            ) ?: return@mapNotNull null
            val year = credit.firstAirDate?.take(4)
            MetaPreview(
                id = "tmdb:${credit.id}",
                type = ContentType.SERIES,
                name = title,
                poster = buildImageUrl(credit.posterPath, "w500"),
                posterShape = PosterShape.POSTER,
                background = buildImageUrl(credit.backdropPath, "w1280"),
                logo = null,
                description = credit.overview?.takeIf { it.isNotBlank() },
                releaseInfo = year,
                imdbRating = credit.voteAverage?.toFloat(),
                ratingSource = RatingSource.TMDB,
                genres = emptyList()
            )
        }
}
