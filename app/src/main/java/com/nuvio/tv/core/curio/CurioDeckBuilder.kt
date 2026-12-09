package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.WatchProgress

/**
 * Builds a Curio deck from the state Home has already loaded.
 *
 * Nothing is fetched here. The catalogs are the ones already on screen, so suggesting from them
 * costs no extra request, and anything the profile has already seen is left out rather than
 * recommended again.
 */
internal object CurioDeckBuilder {

    /**
     * @param catalogRows the Home catalogs, already loaded
     * @param history this profile's watch progress
     * @param watchedKeys titles already watched, keyed `type:id`
     * @param inProgressKeys titles part way through, which are not suggestions either
     */
    fun build(
        catalogRows: List<CatalogRow>,
        history: List<WatchProgress>,
        watchedKeys: Set<String> = emptySet(),
        inProgressKeys: Set<String> = emptySet(),
        reactions: CurioReactions = CurioReactions(),
        dismissed: Set<String> = emptySet(),
        mood: CurioMood = CurioMood.ForYou,
        rotationSeed: Int = 0,
        nowYear: Int? = null,
        /** Restricts the shelf to one genre; null means every taste. */
        genre: String? = null,
        /** Restricts the shelf to a documentary or anime filter; null means no filter. */
        filter: CurioFilter? = null,
        /** Episodes watched per show (lowercased content id), so a show weighs by how much was watched. */
        episodesWatched: Map<String, Int> = emptyMap(),
        /** TMDB's recommendations keyed by the watched title they came from; each keeps that title as its reason. */
        recommendations: Map<String, List<MetaPreview>> = emptyMap(),
        /** Each mood's own list of titles (see CurioMoodLists). A mood without one ranks the shared pool. */
        moodPools: Map<CurioMood, List<MetaPreview>> = emptyMap(),
    ): CurioDeck {
        if (catalogRows.isEmpty() || history.isEmpty()) return CurioDeck()

        val seeds = CurioSeeds.build(history, reactions, dismissed, episodesWatched = episodesWatched)
        if (seeds.isEmpty()) return CurioDeck()

        // Genres live in the catalog, not the history, so a seed learns them from the same
        // candidates it will be ranked against.
        val byKey = HashMap<String, MetaPreview>()
        catalogRows.forEach { row ->
            row.items.forEach { item ->
                val kind = curioKindOf(item.type) ?: return@forEach
                byKey.putIfAbsent(keyFor(kind, item.id), item)
            }
        }
        val seedsWithGenres = seeds.map { seed ->
            val match = byKey[keyFor(seed.kind, seed.id)]
            if (match == null) seed
            else seed.copy(genres = match.genres.mapTo(linkedSetOf(), ::normalize))
        }.filter { it.genres.isNotEmpty() }
        if (seedsWithGenres.isEmpty()) return CurioDeck()

        // Recommendations come first, so a title both recommended and in a catalogue keeps the watched title as its reason.
        val recommended = recommendations.flatMap { (seedName, items) ->
            items.mapNotNull { item ->
                val kind = curioKindOf(item.type) ?: return@mapNotNull null
                val key = keyFor(kind, item.id)
                if (key in watchedKeys || key in inProgressKeys) return@mapNotNull null
                CurioCandidate(item = item, kind = kind, relatedTo = setOf(seedName))
            }
        }
        val fromCatalogs = catalogRows
            .flatMap { row -> row.items }
            .mapNotNull { item ->
                val kind = curioKindOf(item.type) ?: return@mapNotNull null
                val key = keyFor(kind, item.id)
                if (key in watchedKeys || key in inProgressKeys) return@mapNotNull null
                CurioCandidate(item = item, kind = kind)
            }
        val candidates = (recommended + fromCatalogs)
            .distinctBy { keyFor(it.kind, it.item.id) }
        if (candidates.isEmpty()) return CurioDeck()

        // Each mood's own titles, minus what the viewer has already watched, filtered the same way as the pool.
        val pools = moodPools.mapValues { (_, items) ->
            val asCandidates = items.mapNotNull { item ->
                val kind = curioKindOf(item.type) ?: return@mapNotNull null
                val key = keyFor(kind, item.id)
                if (key in watchedKeys || key in inProgressKeys) return@mapNotNull null
                CurioCandidate(item = item, kind = kind)
            }
            filterByCurioFilter(filterByGenre(asCandidates, genre), filter)
        }

        // Every mood's shelf is worked out together, so the shelf shown for this mood never repeats a
        // title that another mood holds.
        val shelves = buildCurioMoodDecks(
            candidates = filterByCurioFilter(filterByGenre(candidates, genre), filter),
            moodPools = pools,
            seeds = seedsWithGenres,
            reactions = reactions,
            dismissed = dismissed,
            rotationSeed = rotationSeed,
            nowYear = nowYear,
            dislikedGenres = reactions.dislikedGenres(
                dismissed.mapNotNull { key ->
                    // The genres behind a rejected title, looked up in the same catalog the
                    // candidates came from, so a rejection can lean against its kind.
                    byKey[key]?.genres
                }
            ),
        )
        val deck = shelves[mood] ?: CurioDeck()
        // Anime has no moods: its shelf is one flat list of suggestions.
        return if (filter == CurioFilter.Anime) deck.flatAnimeShelf() else deck.capTotal()
    }

    /** The key a title is remembered under, matching [CurioSeeds] and the reaction store. */
    fun keyOf(item: MetaPreview): String? =
        curioKindOf(item.type)?.let { keyFor(it, item.id) }

    /** One shape for every key: lowercased kind, then the lowercased id. */
    fun keyFor(kind: CurioKind, id: String): String = "${kind.key}:${id.trim().lowercase()}"

    /**
     * The day number the shelf rotates on.
     *
     * Deliberately derived from the date rather than a clock reading, so the shelf is identical
     * all day and only changes once, rather than drifting while someone is looking at it.
     */
    fun rotationSeed(nowMs: Long = System.currentTimeMillis()): Int = (nowMs / 86_400_000L).toInt()
}
