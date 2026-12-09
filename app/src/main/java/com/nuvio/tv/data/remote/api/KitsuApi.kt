package com.nuvio.tv.data.remote.api

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Kitsu's public anime catalogue (https://kitsu.io/api/edge). It needs no key, and its listing is
 * ordered by how many people track each title, so the first page is a fair set of popular anime.
 */
interface KitsuApi {
    /**
     * Anime by how many people track it, optionally only those in one category slug (such as "comedy").
     * The categories come back in [KitsuAnimeListDto.included], so each title can be tagged with its genres.
     */
    @GET("anime")
    suspend fun popularAnime(
        @Query("page[limit]") limit: Int = KITSU_PAGE_SIZE,
        @Query("sort") sort: String = "-userCount",
        @Query("filter[categories]") categories: String? = null,
        @Query("include") include: String = "categories",
    ): KitsuAnimeListDto

    /** The other sites' ids for one Kitsu title, such as its TheTVDB id. */
    @GET("anime/{id}/mappings")
    suspend fun mappings(@Path("id") id: String): KitsuMappingListDto
}

@JsonClass(generateAdapter = true)
data class KitsuMappingListDto(
    @Json(name = "data") val data: List<KitsuMappingDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class KitsuMappingDto(
    @Json(name = "attributes") val attributes: KitsuMappingAttributesDto = KitsuMappingAttributesDto(),
)

@JsonClass(generateAdapter = true)
data class KitsuMappingAttributesDto(
    /** Such as "thetvdb", "myanimelist/anime" or "anidb". */
    @Json(name = "externalSite") val externalSite: String? = null,
    @Json(name = "externalId") val externalId: String? = null,
)

const val KITSU_BASE_URL = "https://kitsu.io/api/edge/"
const val KITSU_PAGE_SIZE = 20

@JsonClass(generateAdapter = true)
data class KitsuAnimeListDto(
    @Json(name = "data") val data: List<KitsuAnimeDto> = emptyList(),
    /** The categories the titles point to, when the request asked for them with include=categories. */
    @Json(name = "included") val included: List<KitsuCategoryDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class KitsuAnimeDto(
    @Json(name = "id") val id: String,
    @Json(name = "attributes") val attributes: KitsuAnimeAttributesDto = KitsuAnimeAttributesDto(),
    @Json(name = "relationships") val relationships: KitsuAnimeRelationshipsDto? = null,
)

@JsonClass(generateAdapter = true)
data class KitsuAnimeRelationshipsDto(
    @Json(name = "categories") val categories: KitsuRelationshipDto? = null,
)

@JsonClass(generateAdapter = true)
data class KitsuRelationshipDto(
    @Json(name = "data") val data: List<KitsuResourceIdDto>? = null,
)

@JsonClass(generateAdapter = true)
data class KitsuResourceIdDto(
    @Json(name = "id") val id: String,
)

@JsonClass(generateAdapter = true)
data class KitsuCategoryDto(
    @Json(name = "id") val id: String,
    @Json(name = "attributes") val attributes: KitsuCategoryAttributesDto = KitsuCategoryAttributesDto(),
)

@JsonClass(generateAdapter = true)
data class KitsuCategoryAttributesDto(
    /** Such as "Science Fiction" or "Slice of Life". */
    @Json(name = "title") val title: String? = null,
)

@JsonClass(generateAdapter = true)
data class KitsuAnimeAttributesDto(
    @Json(name = "canonicalTitle") val canonicalTitle: String? = null,
    @Json(name = "synopsis") val synopsis: String? = null,
    /** Kitsu sends the score as text, out of 100, such as "82.31". */
    @Json(name = "averageRating") val averageRating: String? = null,
    @Json(name = "startDate") val startDate: String? = null,
    /** "TV", "movie", "OVA", "ONA", "special" and so on. Only "movie" is a film here. */
    @Json(name = "subtype") val subtype: String? = null,
    @Json(name = "nsfw") val nsfw: Boolean? = null,
    @Json(name = "posterImage") val posterImage: KitsuImageDto? = null,
    @Json(name = "coverImage") val coverImage: KitsuImageDto? = null,
)

@JsonClass(generateAdapter = true)
data class KitsuImageDto(
    @Json(name = "medium") val medium: String? = null,
    @Json(name = "large") val large: String? = null,
)
