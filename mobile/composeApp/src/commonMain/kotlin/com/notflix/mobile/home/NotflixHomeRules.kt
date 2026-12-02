package com.notflix.mobile.home

import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.collection.CollectionFolder
import com.nuvio.app.features.watchprogress.ContinueWatchingItem

/** The type chips at the top of the Notflix Home. */
enum class NotflixTypeFilter { ALL, SERIES, MOVIES }

internal fun MetaPreview.heroPoster(): String? = poster?.takeIf { it.isNotBlank() }
    ?: rawPosterUrl?.takeIf { it.isNotBlank() }

internal fun MetaPreview.heroBackdrop(): String? = banner?.takeIf { it.isNotBlank() }
    ?: landscapePoster?.takeIf { it.isNotBlank() }
    ?: rawLandscapePosterUrl?.takeIf { it.isNotBlank() }

/** What the continue-watching card writes under the poster. */
sealed interface NotflixProgressLabel {
    data class Episode(val season: Int, val episode: Int) : NotflixProgressLabel
    data class MinutesLeft(val minutes: Int) : NotflixProgressLabel
    data object None : NotflixProgressLabel
}

/** Pure rules of the Notflix Home, kept apart from Compose so they can be tested. */
object NotflixHomeRules {
    private const val MOVIE = "movie"
    private val releaseTitle = Regex(
        """\.(?:mkv|mp4|avi|webm|torrent)\s*$|\b(?:720p|1080p|1440p|2160p|4320p|x26[45]|web[- .]?(?:dl|rip)|bluray)\b|\[\s*(?:4k|uhd)\b|\(\d{4}\)[\s._-]+(?:s\d{1,2}(?:e\d{1,3})?|season\s+\d+)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Row title as in the mockup, «catalog · add-on» («Populares · Cinemeta»): NuvioMobile's default
     * «catalog - type» loses the type (the chips already filter by it) and gains the add-on.
     */
    fun rowTitle(title: String, addonName: String): String {
        val name = title.substringBeforeLast(" - ", title).trim().ifEmpty { title }
        val addon = addonName.trim()
        return if (addon.isEmpty() || name.equals(addon, ignoreCase = true)) name else "$name · $addon"
    }

    /** Anything that is not a film counts as a series (series, anime, tv, channel). */
    fun matchesType(type: String, filter: NotflixTypeFilter): Boolean = when (filter) {
        NotflixTypeFilter.ALL -> true
        NotflixTypeFilter.MOVIES -> type.equals(MOVIE, ignoreCase = true)
        NotflixTypeFilter.SERIES -> !type.equals(MOVIE, ignoreCase = true)
    }

    fun matches(item: MetaPreview, filter: NotflixTypeFilter, genre: String?): Boolean =
        matchesType(item.type, filter) &&
            (genre == null || item.genres.any { notflixGenreKey(it).equals(notflixGenreKey(genre), ignoreCase = true) })

    /** Rows with only the matching titles; rows left empty disappear. Order is kept. */
    fun filterSections(
        sections: List<HomeCatalogSection>,
        filter: NotflixTypeFilter,
        genre: String?,
    ): List<HomeCatalogSection> {
        if (filter == NotflixTypeFilter.ALL && genre == null) return sections.filter { it.items.isNotEmpty() }
        return sections.mapNotNull { section ->
            val items = section.items.filter { matches(it, filter, genre) }
            if (items.isEmpty()) null else section.copy(items = items)
        }
    }

    fun filterPreviews(items: List<MetaPreview>, filter: NotflixTypeFilter, genre: String?): List<MetaPreview> =
        items.filter { matches(it, filter, genre) }

    /** Continue watching only follows the type chip: its items carry no genres. */
    fun filterContinueWatching(
        items: List<ContinueWatchingItem>,
        filter: NotflixTypeFilter,
    ): List<ContinueWatchingItem> = items.filter { matchesType(it.parentMetaType, filter) }

    /** Genres offered by "Categorías": the ones present in the loaded rows, A to Z. */
    fun genres(
        sections: List<HomeCatalogSection>,
        filter: NotflixTypeFilter,
        folders: List<CollectionFolder> = emptyList(),
    ): List<String> =
        (sections.asSequence()
            .flatMap { it.items.asSequence() }
            .filter { matchesType(it.type, filter) }
            .flatMap { it.genres.asSequence() } +
            folders.asSequence().mapNotNull { it.resolvedSources.singleOrNull()?.addonCatalogSource() }
                .filter { it.catalogId != "year" && matchesType(it.type, filter) }
                .mapNotNull { it.genre })
            .map(::notflixGenreKey)
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }
            .toList()

    /** The big title on top: the first featured one that passes the filters, else the first of the rows. */
    fun pickHero(
        heroItems: List<MetaPreview>,
        sections: List<HomeCatalogSection>,
        filter: NotflixTypeFilter,
        genre: String?,
    ): MetaPreview? = heroes(heroItems, sections, filter, genre).firstOrNull()

    /** Billboard rotation period of the TV (`NotflixBillboardClock.PERIOD_NANOS`). */
    const val BILLBOARD_PERIOD_MS = 10_000L

    internal fun kidsBillboardCandidates(sections: List<HomeCatalogSection>): List<MetaPreview> =
        (0 until (sections.maxOfOrNull { it.items.size } ?: 0)).flatMap { index ->
            sections.mapNotNull { it.items.getOrNull(index) }
        }

    /**
     * The rotating billboard, as the TV's `notflixBillboardItems`: the featured titles that pass the
     * chips and have art, without repeats, at most 6. Fall back to the first eligible catalogue title.
     */
    fun heroes(
        heroItems: List<MetaPreview>,
        sections: List<HomeCatalogSection>,
        filter: NotflixTypeFilter,
        genre: String?,
        details: Map<String, MetaDetails> = emptyMap(),
    ): List<MetaPreview> {
        fun eligible(previews: Sequence<MetaPreview>): Sequence<MetaPreview> = previews
            .mapNotNull { preview ->
                val meta = details[preview.stableKey()]
                val title = sequenceOf(preview.name, meta?.name).filterNotNull()
                    .firstOrNull { it.isNotBlank() && !releaseTitle.containsMatchIn(it) } ?: return@mapNotNull null
                if (preview.heroPoster() != null || preview.heroBackdrop() != null) {
                    if (title == preview.name) preview else preview.copy(name = title)
                } else {
                    preview.copy(
                        name = title,
                        poster = meta?.poster?.takeIf { it.isNotBlank() },
                        banner = meta?.background?.takeIf { it.isNotBlank() },
                        logo = meta?.logo ?: preview.logo,
                    ).takeIf { it.heroPoster() != null || it.heroBackdrop() != null }
                }
            }.filter { matches(it, filter, genre) }

        val featured = eligible(heroItems.asSequence()).distinctBy(MetaPreview::stableKey).take(6).toList()
        if (featured.size >= 6) return featured
        val seen = featured.mapTo(mutableSetOf(), MetaPreview::stableKey)
        val extra = eligible(sections.asSequence().flatMap { it.items.asSequence() })
            .filter { seen.add(it.stableKey()) }
            .take(6 - featured.size)
            .toList()
        return featured + extra
    }

    /** As the TV's `notflixBillboardRotates`: only with more than one title, untouched, and the app in front. */
    fun billboardRotates(resumed: Boolean, touching: Boolean, count: Int): Boolean = resumed && !touching && count > 1

    fun progressLabel(item: ContinueWatchingItem): NotflixProgressLabel {
        val season = item.seasonNumber
        val episode = item.episodeNumber
        if (season != null && episode != null) return NotflixProgressLabel.Episode(season, episode)
        val leftMs = item.durationMs - item.resumePositionMs
        if (item.durationMs > 0 && leftMs > 0) {
            return NotflixProgressLabel.MinutesLeft(((leftMs + 59_999) / 60_000).toInt())
        }
        return NotflixProgressLabel.None
    }

    /** Episode that Play starts when nothing is in progress: the first of season 1, else the first there is. */
    fun firstEpisode(episodesBySeason: Map<Int, List<MetaVideo>>): MetaVideo? {
        val seasons = episodesBySeason.filterValues { it.isNotEmpty() }.keys
        val season = seasons.filter { it > 0 }.minOrNull() ?: seasons.minOrNull() ?: return null
        return episodesBySeason[season]?.firstOrNull()
    }

    /** The TV's `NotflixCollectionRows.MAX_ROWS` and `MAX_ITEMS`. */
    const val COLLECTION_MAX_ROWS = 16
    const val COLLECTION_MAX_ITEMS = 40

    /** Rows of the TV's personal Home rows (`NOTFLIX_PERSONAL_ROW_LIMIT`). */
    const val PERSONAL_ROW_LIMIT = 20

    /**
     * «Porque has visto…» anchor, as the TV's `notflixAnchor`: the profile's last watched movie or series
     * (finished or not); anything else is not an anchor.
     */
    fun becauseAnchor(entries: List<WatchProgressEntry>): WatchProgressEntry? = entries
        .filter { it.parentMetaId.isNotBlank() && it.parentMetaType.trim().lowercase() in ANCHOR_TYPES }
        .maxByOrNull { it.lastUpdatedEpochMs }

    private val ANCHOR_TYPES = setOf("movie", "film", "series", "show", "tv", "tvshow")

    internal fun forYouAnchors(history: List<WatchProgressEntry>): List<WatchProgressEntry> {
        val movies = history.asSequence()
            .filter { it.parentMetaId.isNotBlank() && (it.parentMetaType.equals("movie", true) || it.parentMetaType.equals("film", true)) }
            .sortedByDescending { it.lastUpdatedEpochMs }
            .distinctBy { it.parentMetaId.trim().lowercase() }
            .toList()
        if (movies.size <= 6) return movies
        return (0..5).map { movies[it * movies.lastIndex / 5] }
    }

    /**
     * Builds a diverse, taste-representative set of up to 8 (type, id) anchors across the user's
     * entire profile: watch history (both movies & series), completed watched catalog, and My List.
     * Prevents a single recently watched title (e.g. one kids/animated movie) from dominating "For You".
     */
    internal fun forYouProfileAnchors(
        history: List<WatchProgressEntry>,
        library: List<MetaPreview>,
        watchedKeys: Set<String> = emptySet(),
        maxAnchors: Int = 8,
    ): List<Pair<String, String>> {
        val seen = mutableSetOf<String>()
        fun normType(raw: String): String = when (raw.trim().lowercase()) {
            "movie", "film" -> "movie"
            "series", "show", "tv", "tvshow" -> "series"
            else -> ""
        }
        val historyPool = history.asSequence()
            .mapNotNull { entry ->
                val t = normType(entry.parentMetaType)
                val id = entry.parentMetaId.trim()
                if (t.isNotEmpty() && id.isNotEmpty()) Triple(t, id, entry.lastUpdatedEpochMs) else null
            }
            .sortedByDescending { it.third }
            .distinctBy { it.second.lowercase() }
            .toList()
        val libraryPool = library.asSequence()
            .mapNotNull { item ->
                val t = normType(item.type)
                val id = item.id.trim()
                if (t.isNotEmpty() && id.isNotEmpty()) (t to id) else null
            }
            .distinctBy { it.second.lowercase() }
            .toList()
        val watchedPool = watchedKeys.asSequence()
            .mapNotNull { key ->
                val parts = key.split(':')
                if (parts.size < 2) return@mapNotNull null
                val t = normType(parts[0])
                val id = parts.drop(1).joinToString(":").trim()
                if (t.isNotEmpty() && id.isNotEmpty()) (t to id) else null
            }
            .distinctBy { it.second.lowercase() }
            .toList()

        // Spread picks evenly across full watch history (up to 4), My List (up to 3), and Watched catalog (up to 3)
        fun <T> spreadSample(list: List<T>, count: Int): List<T> {
            if (list.size <= count || count <= 1) return list.take(count)
            return (0 until count).map { list[it * list.lastIndex / (count - 1)] }
        }

        val hMovies = spreadSample(historyPool.filter { it.first == "movie" }.map { it.first to it.second }, 3)
        val hSeries = spreadSample(historyPool.filter { it.first == "series" }.map { it.first to it.second }, 3)
        val lSample = spreadSample(libraryPool, 4)
        val wSample = spreadSample(watchedPool, 4)

        val buckets = listOf(hSeries, lSample, hMovies, wSample)
        val result = mutableListOf<Pair<String, String>>()
        val maxLen = buckets.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (b in buckets) {
                if (result.size >= maxAnchors) return result
                val candidate = b.getOrNull(i) ?: continue
                if (seen.add(candidate.second.lowercase())) {
                    result += candidate
                }
            }
        }
        return result
    }

    /**
     * Merges recommendations across multiple anchors:
     * 1) Multi-anchor consensus hits (recommended by >= 2 anchors in the user's taste profile) come first.
     * 2) Remaining items are round-robin interleaved across anchors with a per-anchor cap (max 3 when >= 3 anchors),
     *    so a single recent movie can never flood the entire "For You" row.
     */
    internal fun forYouRecommendations(sources: List<List<MetaPreview>>): List<MetaPreview> =
        forYouRecommendationsWeighted(sources = sources.map { it to 1 })

    internal fun forYouRecommendationsWeighted(
        sources: List<Pair<List<MetaPreview>, Int>>,
        dislikedIds: Set<String> = emptySet(),
        dislikedRelatedKeys: Set<String> = emptySet(),
        likedGenres: Map<String, Int> = emptyMap(),
        dislikedGenres: Map<String, Int> = emptyMap(),
    ): List<MetaPreview> {
        if (sources.isEmpty()) return emptyList()
        val deduped = sources.map { (list, weight) ->
            list.asSequence()
                .filterNot { it.id.trim().lowercase() in dislikedIds }
                .distinctBy(MetaPreview::stableKey)
                .toList() to weight
        }
        val scores = mutableMapOf<String, Int>()
        val firstByKey = linkedMapOf<String, MetaPreview>()
        val firstOrder = mutableMapOf<String, Int>()
        var orderCounter = 0
        for ((list, weight) in deduped) {
            for (item in list) {
                val key = item.stableKey()
                scores[key] = (scores[key] ?: 0) + (weight * 2)
                if (key !in firstByKey) {
                    firstByKey[key] = item
                    firstOrder[key] = orderCounter++
                }
            }
        }
        for ((key, item) in firstByKey) {
            var adjustment = 0
            if (key in dislikedRelatedKeys) adjustment -= 4
            if (likedGenres.isNotEmpty() || dislikedGenres.isNotEmpty()) {
                var likeHits = 0
                var dislikeHits = 0
                item.genres.forEach { raw ->
                    val g = raw.trim().lowercase()
                    if (g in likedGenres) likeHits++
                    // One "not interested" must not sink a whole genre (most series are Drama): it takes two, and more dislikes than likes.
            if ((dislikedGenres[g] ?: 0) >= 2 && (dislikedGenres[g] ?: 0) > (likedGenres[g] ?: 0)) dislikeHits++
                }
                adjustment += minOf(likeHits, 2)
                adjustment -= minOf(dislikeHits * 2, 4)
            }
            if (adjustment != 0) scores[key] = (scores[key] ?: 0) + adjustment
        }
        val result = mutableListOf<MetaPreview>()
        val emitted = mutableSetOf<String>()

        // 1) High-signal matches first (liked anchors or multi-anchor consensus)
        scores.entries
            .filter { it.value >= 4 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { firstOrder[it.key] ?: Int.MAX_VALUE })
            .forEach { (key, _) ->
                val item = firstByKey[key] ?: return@forEach
                if (emitted.add(key)) result += item
            }

        // 2) Fair round-robin across anchors for remaining positive items
        val perAnchorLimit = if (deduped.size >= 3) 3 else Int.MAX_VALUE
        val perAnchorCount = IntArray(deduped.size)
        val maxLen = deduped.maxOfOrNull { it.first.size } ?: 0
        for (idx in 0 until maxLen) {
            for (srcIdx in deduped.indices) {
                if (perAnchorCount[srcIdx] >= perAnchorLimit) continue
                val item = deduped[srcIdx].first.getOrNull(idx) ?: continue
                val key = item.stableKey()
                if ((scores[key] ?: 0) <= 0) continue
                if (emitted.add(key)) {
                    result += item
                    perAnchorCount[srcIdx]++
                }
            }
        }

        // 3) Penalized items only at the very end, sorted by score descending
        scores.entries
            .filter { it.key !in emitted }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { firstOrder[it.key] ?: Int.MAX_VALUE })
            .forEach { (key, _) ->
                val item = firstByKey[key] ?: return@forEach
                if (emitted.add(key)) result += item
            }
        return result
    }

    /**
     * The TV's `notflixBecauseCandidates`: not the anchor, not watched, one of each, at most 20. Titles not
     * released yet already leave the similar list when «hide unreleased» is on (Nuvio's detail does it).
     * The chips of the phone's Home also apply.
     */
    fun becauseItems(
        similar: List<MetaPreview>,
        anchorIds: Set<String>,
        isWatched: (MetaPreview) -> Boolean,
        filter: NotflixTypeFilter,
        genre: String?,
    ): List<MetaPreview> = similar.asSequence()
        .filterNot { it.id.trim().lowercase() in anchorIds }
        .filterNot(isWatched)
        .filter { matches(it, filter, genre) }
        .distinctBy { it.type.trim().lowercase() to it.id.trim().lowercase() }
        .take(PERSONAL_ROW_LIMIT)
        .toList()

    /** Wide layout (text beside the image) when the window is wider than tall. */
    fun useWideHero(widthDp: Float, heightDp: Float): Boolean = widthDp > heightDp
}
