package com.nuvio.tv.core.curio

import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.data.remote.api.KITSU_BASE_URL
import com.nuvio.tv.data.remote.api.KitsuAnimeDto
import com.nuvio.tv.data.remote.api.KitsuAnimeListDto
import com.nuvio.tv.data.remote.api.KitsuApi
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.supportsExtra
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Titles for the Documentary and Anime chips, asked for from the installed addons.
 *
 * Home's catalogues seldom carry documentaries or anime, so a chip that only drew on them was empty.
 * This asks each addon that offers a Documentary or Anime genre for its first page, and keeps the answer
 * for a while so the chip is quick the second time. Each title is tagged with the genre it was asked for,
 * so the chip's own rule keeps it.
 */
@Singleton
class CurioGenreCatalogs @Inject constructor(
    private val addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository,
    private val kitsuApi: KitsuApi,
    private val animeTags: CurioAnimeTags,
) {
    private val cache = HashMap<CurioFilter, Pair<Long, List<CatalogRow>>>()

    /** The rows for [filter] from every installed addon that offers its genre, plus Kitsu for anime. Empty for no filter. */
    suspend fun fetch(filter: CurioFilter): List<CatalogRow> {
        val now = System.currentTimeMillis()
        cache[filter]?.let { (at, rows) -> if (now - at < CACHE_MS) return rows }

        val addons = runCatching { addonRepository.getInstalledAddons().first() }.getOrDefault(emptyList())
        val sources = addons.flatMap { addon -> sourcesFor(addon, filter) }.take(MAX_SOURCES)
        if (sources.isEmpty()) Log.i(TAG, "no catalogues offer ${genreFor(filter)} across ${addons.size} addons")

        val addonRows = coroutineScope {
            sources.map { source -> async { load(source, filter) } }.mapNotNull { it.await() }
        }
        // Anime is also asked of Kitsu, which needs no addon, so anime still shows when no installed addon has it.
        val kitsuRows = if (filter == CurioFilter.Anime) kitsuAnime() else emptyList()
        val rows = addonRows + kitsuRows
        // Anime shows one entry per franchise, so a show's seasons are not each suggested on their own.
        val shelved = if (filter == CurioFilter.Anime) withAnimeTags(keepOneSeasonEach(rows)) else rows
        // An empty answer is not kept, so a catalogue that failed once is asked again next time.
        if (shelved.isNotEmpty()) cache[filter] = now to shelved
        return shelved
    }

    /**
     * Adds the anime-offline-database tags to each Kitsu title's genres, so moods such as Funny or Scary match
     * titles whose Kitsu categories were thin. A failed refresh or a missing file leaves the titles as they were.
     */
    private suspend fun withAnimeTags(rows: List<CatalogRow>): List<CatalogRow> = try {
        try {
            animeTags.refreshIfDue()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last file.
        }
        val ids = rows.flatMap { row -> row.items.mapNotNull { it.id.takeIf { id -> id.startsWith("kitsu:") }?.removePrefix("kitsu:") } }
        val tags = animeTags.tagsFor(ids)
        if (tags.isEmpty()) {
            rows
        } else {
            rows.map { row ->
                row.copy(items = row.items.map { item ->
                    val extra = item.id.takeIf { it.startsWith("kitsu:") }?.let { tags[it.removePrefix("kitsu:")] }.orEmpty()
                    if (extra.isEmpty()) item else item.copy(genres = (item.genres + extra).distinctBy { it.lowercase() })
                })
            }
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        rows
    }

    /**
     * Kitsu's most-tracked anime, both overall and within each mood's categories, as one row.
     *
     * Each title keeps the categories Kitsu gives it, so a mood such as Funny or Scary can match it the same
     * way it matches a film. Without that, every anime carried only the tag "Anime" and every mood came up empty.
     */
    private suspend fun kitsuAnime(): List<CatalogRow> {
        val gate = Semaphore(KITSU_PARALLEL)
        val pages: List<List<MetaPreview>> = coroutineScope {
            (listOf<String?>(null) + KITSU_MOOD_CATEGORIES.keys).map { category ->
                async { gate.withPermit { kitsuPage(category) } }
            }.awaitAll()
        }
        val items = collapseSeasons(pages.flatten())
        Log.i(TAG, "Kitsu anime: ${items.size} titles from ${pages.size} lists")
        if (items.isEmpty()) return emptyList()
        return listOf(
            CatalogRow(
                addonId = KITSU_ID,
                addonName = "Kitsu",
                addonBaseUrl = KITSU_BASE_URL,
                catalogId = "popular",
                catalogName = "Popular anime",
                type = ContentType.SERIES,
                items = items,
            ),
        )
    }

    /** One Kitsu list: the most-tracked titles in [category], or overall when it is null. */
    private suspend fun kitsuPage(category: String?): List<MetaPreview> {
        val response = runCatching {
            withTimeoutOrNull(LOAD_TIMEOUT_MS) { kitsuApi.popularAnime(categories = category) }
        }.getOrNull()
        if (response == null) {
            Log.i(TAG, "Kitsu ${category ?: "popular"}: no answer")
            return emptyList()
        }
        return response.toPreviews(rowGenre = category?.let { KITSU_MOOD_CATEGORIES[it] })
    }

    private fun sourcesFor(addon: Addon, filter: CurioFilter): List<Source> =
        addon.catalogs
            // Anime catalogues are often typed "anime", which is not a movie or series here, so they are
            // kept too and their titles are shelved as series below.
            .filter { it.type == ContentType.MOVIE || it.type == ContentType.SERIES || it.type == ContentType.UNKNOWN }
            .filterNot { it.isSearchOnlyCatalog() }
            .mapNotNull { catalog ->
                when {
                    // A catalogue typed as anime is anime as a whole, so it needs no genre to be asked for.
                    filter == CurioFilter.Anime && catalog.apiType.equals("anime", ignoreCase = true) ->
                        Source(addon, catalog, option = null)
                    else -> genreOptionFor(catalog, genreFor(filter))?.let { option -> Source(addon, catalog, option) }
                }
            }

    private suspend fun load(source: Source, filter: CurioFilter): CatalogRow? {
        val result = runCatching {
            withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                catalogRepository.getCatalog(
                    addonBaseUrl = source.addon.baseUrl,
                    addonId = source.addon.id,
                    addonName = source.addon.displayName,
                    catalogId = source.catalog.id,
                    catalogName = source.catalog.name,
                    type = source.catalog.apiType,
                    skip = 0,
                    extraArgs = source.option?.let { mapOf("genre" to it) } ?: emptyMap(),
                ).first { it !is NetworkResult.Loading }
            }
        }.getOrNull() ?: return null
        val success = result as? NetworkResult.Success<CatalogRow> ?: return null
        val tag = genreFor(filter)
        Log.i(TAG, "${source.addon.displayName} ${source.catalog.apiType}/${source.catalog.id} genre=${source.option}: ${success.data.items.size} titles")
        return success.data.copy(items = success.data.items.map { it.withGenre(tag).asShelfType() })
    }

    /** [option] is the genre to ask for, or null when the whole catalogue is the genre (an anime catalogue). */
    private data class Source(val addon: Addon, val catalog: CatalogDescriptor, val option: String?)

    private companion object {
        const val TAG = "CurioGenre"
        const val KITSU_ID = "kitsu"
        const val CACHE_MS = 30 * 60 * 1000L
        const val LOAD_TIMEOUT_MS = 20_000L
        /** A cap on how many addon catalogs one chip asks, so a long addon list cannot stall the page. */
        const val MAX_SOURCES = 8
        /** How many Kitsu lists are asked for at once, so the anime chip does not flood Kitsu. */
        const val KITSU_PARALLEL = 3

        /**
         * Kitsu's category slug for each genre a mood reads, mapped to the genre name as Curio writes it.
         * Kitsu's titles are asked for in each of these, so every mood has anime to match.
         */
        val KITSU_MOOD_CATEGORIES: Map<String, String> = linkedMapOf(
            "action" to "action",
            "adventure" to "adventure",
            "comedy" to "comedy",
            "drama" to "drama",
            "fantasy" to "fantasy",
            "horror" to "horror",
            "mystery" to "mystery",
            "romance" to "romance",
            "science-fiction" to "science fiction",
            "slice-of-life" to "slice of life",
            "sports" to "sports",
            "supernatural" to "supernatural",
            "thriller" to "thriller",
        )
    }
}

/** The genre a chip asks addons for. */
internal fun genreFor(filter: CurioFilter): String = when (filter) {
    CurioFilter.Documentary -> "Documentary"
    CurioFilter.Anime -> "Anime"
}

/**
 * The value to pass for the genre extra, or null when the catalogue has no such genre.
 *
 * A catalogue that lists its genres must list the wanted one. One that lists none but still takes a
 * genre is asked with the name as it is written.
 */
internal fun genreOptionFor(catalog: CatalogDescriptor, wanted: String): String? {
    if (!catalog.supportsExtra("genre")) return null
    val options = catalog.extra.firstOrNull { it.name.equals("genre", ignoreCase = true) }?.options.orEmpty()
    if (options.isEmpty()) return wanted
    return options.firstOrNull { it.equals(wanted, ignoreCase = true) }
}

/**
 * A Kitsu list as Curio titles. Each title takes the category names Kitsu gives it, plus [rowGenre] when the
 * list was asked for one, so a title in the Comedy list is a comedy even if Kitsu omitted the link.
 */
internal fun KitsuAnimeListDto.toPreviews(rowGenre: String?): List<MetaPreview> {
    val categoryNames = included.associate { it.id to it.attributes.title.orEmpty().trim().lowercase() }
    return data.mapNotNull { dto ->
        val fromKitsu = dto.relationships?.categories?.data.orEmpty()
            .mapNotNull { categoryNames[it.id]?.takeIf(String::isNotBlank) }
        dto.toPreview(categories = fromKitsu + listOfNotNull(rowGenre))
    }
}

/**
 * A Kitsu title as a Curio title. The id is "kitsu:<id>", so it is kept apart from the ids the addons use.
 * Kitsu's score is out of 100, so it is brought to the out-of-ten scale the rest of Curio uses.
 */
internal fun KitsuAnimeDto.toPreview(categories: List<String> = emptyList()): MetaPreview? {
    if (attributes.nsfw == true) return null
    val title = attributes.canonicalTitle?.takeIf { it.isNotBlank() } ?: return null
    return MetaPreview(
        id = "kitsu:$id",
        type = if (attributes.subtype.equals("movie", ignoreCase = true)) ContentType.MOVIE else ContentType.SERIES,
        name = title,
        poster = attributes.posterImage?.let { it.large ?: it.medium },
        posterShape = PosterShape.POSTER,
        background = attributes.coverImage?.let { it.large ?: it.medium },
        logo = null,
        description = attributes.synopsis?.takeIf { it.isNotBlank() },
        releaseInfo = attributes.startDate?.take(4),
        imdbRating = attributes.averageRating?.toFloatOrNull()?.div(10f),
        genres = (listOf("Anime") + categories).distinctBy { it.lowercase() },
    )
}

/** Matches a title's season wording: ": The Final Season", " 2nd Season", " Season 3", " Part 2" and the rest of the line. */
private val SeasonWording = Regex("""[:\s]+(?:the\s+)?(?:final\s+season|\d+(?:st|nd|rd|th)\s+season|season\s+\d+|season\s+(?:two|three|four|five)|part\s+\d+).*$""")
/** A roman numeral sequel at the very end, such as " II" in "Mob Psycho 100 II". */
private val RomanSequel = Regex("""\s+(?:ii|iii|iv|v)$""")

/**
 * The name a show's seasons share, so "Boku no Hero Academia 2" and "Boku no Hero Academia" get the same key.
 * Kitsu lists each season as its own title, so this is what stops a show being suggested once per season.
 */
internal fun seasonFamilyKey(title: String): String {
    val lower = title.lowercase().replace(SeasonWording, "").replace(RomanSequel, "")
    val words = lower.replace(Regex("[^a-z0-9]+"), " ").trim().replace(Regex("\\s+\\d+$"), "").trim()
    return words.ifBlank { title.lowercase() }
}

/**
 * One title per show within a single list: the first season kept, with the genres of its later seasons added,
 * so a season Kitsu tags differently still counts toward its mood.
 */
internal fun collapseSeasons(items: List<MetaPreview>): List<MetaPreview> {
    val kept = LinkedHashMap<String, MetaPreview>()
    items.forEach { item ->
        val key = seasonFamilyKey(item.name)
        val first = kept[key]
        kept[key] = if (first == null) item else first.copy(genres = (first.genres + item.genres).distinctBy { it.lowercase() })
    }
    return kept.values.toList()
}

/** One title per show across every row of the chip, so a show that several catalogues list is not repeated. */
internal fun keepOneSeasonEach(rows: List<CatalogRow>): List<CatalogRow> {
    val seen = HashSet<String>()
    return rows
        .map { row -> row.copy(items = row.items.filter { seen.add(seasonFamilyKey(it.name)) }) }
        .filter { it.items.isNotEmpty() }
}

/** The title with [genre] added to its genres, so the chip's rule recognises it. */
internal fun MetaPreview.withGenre(genre: String): MetaPreview =
    if (genres.any { it.equals(genre, ignoreCase = true) }) this else copy(genres = genres + genre)

/** Curio shelves only movies and series, so a title of another type (an anime catalogue's) is shelved as a series. */
internal fun MetaPreview.asShelfType(): MetaPreview =
    if (type == ContentType.MOVIE || type == ContentType.SERIES) this else copy(type = ContentType.SERIES)
