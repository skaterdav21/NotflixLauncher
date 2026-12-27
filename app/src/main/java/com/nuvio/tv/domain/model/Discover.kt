package com.nuvio.tv.domain.model

import com.nuvio.tv.BuildConfig

object DiscoverFeature {
    val available: Boolean get() = BuildConfig.DISCOVER_ENABLED
}

enum class DiscoverRating { NOT_FOR_ME, LIKE, LOVE }

data class DiscoverTitle(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null
)

data class DiscoverRatingEntry(
    val title: DiscoverTitle,
    val rating: DiscoverRating,
    val ratedAt: Long,
    /** The tracker a rating was read from; null for a thumb pressed in Nuvio. */
    val source: String? = null
) {
    val imported: Boolean get() = source != null
}

/** The newest imported titles only, so a large import cannot crowd out the thumbs pressed in Nuvio. */
fun Iterable<DiscoverRatingEntry>.limitImported(max: Int): List<DiscoverRatingEntry> {
    val (imported, own) = partition { it.imported }
    return own + imported.sortedByDescending { it.ratedAt }.take(max)
}

const val DISCOVER_IMPORTED_SEEDS = 50
const val DISCOVER_IMPORTED_TASTE_TITLES = 200
const val DISCOVER_IMPORTED_WEIGHT = 0.7

data class DiscoverSettings(
    val ratingsEnabled: Boolean = true,
    val askAfterFilm: Boolean = true,
    val pickedRow: Boolean = true,
    val genreRows: Boolean = true,
    val becauseRow: Boolean = true,
    val gemsRow: Boolean = true,
    val tilesRow: Boolean = false,
    val mixesRow: Boolean = true,
    val leaveOutGenres: Set<Int> = emptySet(),
    val leaveOutLanguages: Set<String> = emptySet(),
    val savedSlices: List<String> = emptyList(),
    val tasteRow: String = "titles",
    val sendToTrackers: Boolean = false,
    val useTrackerRatings: Boolean = true,
    val countryShelf: Boolean = true,
    /** The country Discover's country page shows; blank follows the country the Android TV is set to. */
    val shelfCountry: String = ""
)

data class DiscoverProfile(
    val profileId: Int = 0,
    val settings: DiscoverSettings = DiscoverSettings(),
    val ratings: Map<String, DiscoverRatingEntry> = emptyMap(),
    val asked: Set<String> = emptySet(),
    val dismissed: Set<String> = emptySet()
) {
    fun rating(contentId: String): DiscoverRating? = ratings[contentId]?.rating
}

/** A question about one title, waiting for the player to close. */
data class DiscoverAskTarget(
    val title: DiscoverTitle,
    val askKey: String
)

/**
 * The film or season just finished is worth asking about only once per title or season, never
 * when already rated, and never with the switches off.
 */
fun discoverShouldAsk(profile: DiscoverProfile, target: DiscoverAskTarget): Boolean =
    DiscoverFeature.available &&
        profile.settings.ratingsEnabled &&
        profile.settings.askAfterFilm &&
        target.title.id.isNotBlank() &&
        profile.rating(target.title.id) == null &&
        target.askKey !in profile.asked

/** Null when the player closing here is not the end of a film or of a season. */
fun discoverAskTargetFor(
    completed: Boolean,
    contentId: String?,
    contentType: String?,
    name: String?,
    poster: String?,
    season: Int?,
    nextEpisodeSeason: Int?
): DiscoverAskTarget? {
    if (!completed || contentId.isNullOrBlank() || name.isNullOrBlank()) return null
    val type = contentType?.trim()?.lowercase().orEmpty()
    val title = DiscoverTitle(contentId, type, name, poster)
    return when (type) {
        "movie", "film" -> DiscoverAskTarget(title, contentId)
        "series", "tv", "show", "tvshow", "anime" ->
            if (season != null && season != nextEpisodeSeason) DiscoverAskTarget(title, "$contentId:$season") else null
        else -> null
    }
}

/**
 * Whichever way the player closes (Back, the film ending by itself, the end-of-episode prompt), the
 * question is offered once, and not when the player goes straight on to the next episode.
 */
fun discoverAskTargetOnClose(
    alreadyOffered: Boolean,
    continuesToNextEpisode: Boolean,
    completed: Boolean,
    contentId: String?,
    contentType: String?,
    name: String?,
    season: Int?,
    nextEpisodeSeason: Int?
): DiscoverAskTarget? {
    if (alreadyOffered || continuesToNextEpisode) return null
    return discoverAskTargetFor(completed, contentId, contentType, name, null, season, nextEpisodeSeason)
}

private const val FIELD = '\u001F'

internal fun encodeDiscoverRating(entry: DiscoverRatingEntry): String =
    listOfNotNull(
        entry.rating.name, entry.ratedAt.toString(), entry.title.type, entry.title.name, entry.title.poster.orEmpty(), entry.source
    ).joinToString(FIELD.toString())

internal fun decodeDiscoverRating(id: String, raw: String): DiscoverRatingEntry? {
    val parts = raw.split(FIELD)
    if (parts.size < 5) return null
    val rating = runCatching { DiscoverRating.valueOf(parts[0]) }.getOrNull() ?: return null
    return DiscoverRatingEntry(
        title = DiscoverTitle(id, parts[2], parts[3], parts[4].ifBlank { null }),
        rating = rating,
        ratedAt = parts[1].toLongOrNull() ?: 0L,
        source = parts.getOrNull(5)?.ifBlank { null }
    )
}
