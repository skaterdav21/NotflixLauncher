package com.nuvio.tv.domain.model

import androidx.compose.runtime.Immutable

@Immutable
data class MetaPreview(
    val id: String,
    val type: ContentType,
    val rawType: String = type.toApiString(),
    val name: String,
    val poster: String?,
    val posterShape: PosterShape,
    val background: String?,
    val logo: String?,
    val description: String?,
    val releaseInfo: String?,
    val imdbRating: Float?,
    val genres: List<String>,
    val runtime: String? = null,
    val status: String? = null,
    val ageRating: String? = null,
    val language: String? = null,
    val released: String? = null,
    val country: String? = null,
    val imdbId: String? = null,
    val slug: String? = null,
    val landscapePoster: String? = null,
    val rawPosterUrl: String? = null,
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val links: List<MetaLink> = emptyList(),
    val behaviorHints: MetaBehaviorHints? = null,
    val trailers: List<MetaTrailer> = emptyList(),
    val trailerYtIds: List<String> = emptyList(),
    val seasonCount: Int? = null,
    val voteCount: Int? = null,
    /**
     * The addon's popularity figure, when it states one. Curio uses it to rank "trending" and to
     * tell an obscure title from a well-known one; most plain catalogs leave it empty, which is
     * handled by treating a missing value as "unknown" rather than as zero.
     */
    val popularity: Double? = null,
    /**
     * The release date exactly as the addon sent it ("2014-11-07"), for the year Curio ages titles
     * by. [releaseInfo] is often "2014–2022" or "2014", which cannot be parsed back to a year as
     * reliably as the original date can.
     */
    val rawReleaseDate: String? = null,
    val sourceAddonBaseUrl: String? = null,
    val mdbListRatings: MDBListRatings? = null,
    val mdbListRatingOrder: List<String> = MDBListSettings.DEFAULT_RATING_ORDER,
    /** M57: origin of [imdbRating] for the label; old data and addon catalogs read as IMDB. */
    val ratingSource: RatingSource = RatingSource.IMDB,
    val originalTitle: String? = null
) {
    val apiType: String
        get() = type.toApiString(rawType)

    val backdropUrl: String?
        get() = background ?: landscapePoster ?: poster
}
