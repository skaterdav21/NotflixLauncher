package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.MetaPreview
import kotlin.math.ln1p

/**
 * Curio: what to watch tonight, worked out from what this profile has already watched.
 *
 * Everything here is local and deterministic. No account, no key, no service: the picks are a
 * function of the catalogs already loaded and the history already on the box, so the same inputs
 * always produce the same shelf.
 *
 * The idea that separates this from a plain "more like this" list is the clustering: watched
 * titles are grouped into the tastes they belong to, and each taste gets its own row. A profile
 * that watches slow science fiction and comfort sitcoms sees both, named, instead of one blended
 * row that suits neither.
 */

/** Which half of the shelf a title belongs to. */
enum class CurioKind(val key: String) {
    Movie("movie"),
    Series("series"),
}

/** The quick answer to "what do I feel like", which reorders the shelf. */
enum class CurioMood(val storageKey: String) {
    ForYou("for_you"),
    FeelGood("feel_good"),
    Cozy("cozy"),
    Funny("funny"),
    Romantic("romantic"),
    Moving("moving"),
    Scary("scary"),
    Thriller("thriller"),
    Gritty("gritty"),
    MindBending("mind_bending"),
    Strange("strange"),
    HiddenGems("hidden_gems"),
    Family("family"),
    International("international"),
    Quick("quick");

    companion object {
        fun fromStorageKey(value: String?): CurioMood =
            entries.firstOrNull { it.storageKey == value } ?: ForYou
    }
}

/** Why a title is on the shelf, so the row can say it in plain words. */
sealed interface CurioReason {
    /** The row itself is a taste, so no per-title reason is needed. */
    data class Taste(val cluster: String) : CurioReason
    data class Genre(val genre: String) : CurioReason
    data object HiddenGem : CurioReason
    data object NewRelease : CurioReason
    data object Popular : CurioReason
}

/** One watched title, weighted by how it was watched and how it was rated. */
data class CurioSeed(
    val id: String,
    val name: String,
    val kind: CurioKind,
    val genres: Set<String>,
    val weight: Double,
    /** Position in the history, 0 being the most recent. Recency decays the weight. */
    val recency: Int,
) {
    /** A recent, finished, loved title pulls much harder than an old one abandoned early. */
    val strength: Double get() = weight / (recency.coerceAtLeast(0) + 1.0)
}

/** Watched titles that belong together, with a name built from what they share. */
data class CurioTaste(
    val name: String,
    val seeds: List<CurioSeed>,
    val genres: Set<String>,
)

data class CurioCandidate(
    val item: MetaPreview,
    val kind: CurioKind,
    /** Names of the seeds this title was recommended from, where the addon said so. */
    val relatedTo: Set<String> = emptySet(),
)

data class CurioPick(
    val item: MetaPreview,
    val reason: CurioReason,
    /** The taste the title was ranked under, so the page can say which watched titles it came from. */
    val taste: CurioTaste? = null,
)

data class CurioRow(
    val taste: CurioTaste?,
    val kind: CurioKind?,
    val picks: List<CurioPick>,
)

/** The whole shelf: rows for films and rows for series, built once per Home refresh. */
data class CurioDeck(
    val movieRows: List<CurioRow> = emptyList(),
    val seriesRows: List<CurioRow> = emptyList(),
) {
    val isEmpty: Boolean get() = movieRows.isEmpty() && seriesRows.isEmpty()

    fun rowsFor(kind: CurioKind?): List<CurioRow> = when (kind) {
        CurioKind.Movie -> movieRows
        CurioKind.Series -> seriesRows
        null -> movieRows + seriesRows
    }
}

// ------------------------------------------------------------------------------ clustering

/**
 * Groups seeds into the tastes they belong to.
 *
 * Two titles join the same taste when one's genres are largely contained in the other's
 * ([curioAffinity]), not when they merely share one. Genres are broad and addons stack them, so
 * "science fiction, drama, adventure" and "science fiction, thriller" belong together (half of
 * the smaller set matches), while two films that only both say "drama" do not — otherwise almost
 * everything collapses into one taste and the separate rows, which are the point, never appear.
 *
 * Clusters grow from the strongest seed outwards, so a strongly-watched taste is not absorbed
 * into a weaker, broader one.
 */
internal fun buildCurioTastes(seeds: List<CurioSeed>, maxTastes: Int = CURIO_MAX_TASTES): List<CurioTaste> {
    if (seeds.isEmpty()) return emptyList()
    val remaining = seeds.sortedByDescending { it.strength }.toMutableList()
    val tastes = mutableListOf<CurioTaste>()

    while (remaining.isNotEmpty() && tastes.size < maxTastes) {
        val head = remaining.removeAt(0)
        val members = mutableListOf(head)
        val sharedGenres = head.genres.mapTo(linkedSetOf(), ::normalize)
        val iterator = remaining.iterator()
        while (iterator.hasNext()) {
            val candidate = iterator.next()
            if (curioAffinity(sharedGenres, candidate.genres) >= CURIO_CLUSTER_THRESHOLD) {
                members += candidate
                sharedGenres += candidate.genres.map(::normalize)
                iterator.remove()
            }
        }
        tastes += CurioTaste(
            name = tasteName(members, sharedGenres),
            seeds = members.sortedBy { it.recency },
            genres = sharedGenres,
        )
    }
    return tastes
}

/**
 * How much of the smaller genre set the two share, 0..1.
 *
 * Unlike Jaccard, a title with many genres is not punished for being detailed: what matters is
 * whether one set is largely covered by the other.
 */
internal fun curioAffinity(left: Set<String>, right: Set<String>): Double {
    if (left.isEmpty() || right.isEmpty()) return 0.0
    val a = left.mapTo(linkedSetOf(), ::normalize)
    val b = right.mapTo(linkedSetOf(), ::normalize)
    return a.intersect(b).size.toDouble() / minOf(a.size, b.size)
}

/**
 * A short, human name for a taste, taken from the genre its members share most.
 *
 * With only one member there is nothing shared, so the title itself names the row; that reads
 * better than inventing a genre label for a single film.
 */
private fun tasteName(members: List<CurioSeed>, genres: Set<String>): String {
    if (members.size == 1) return members.first().name
    val genreSets: List<Set<String>> = members.map { seed ->
        seed.genres.mapTo(linkedSetOf<String>(), ::normalize)
    }
    val shared: Set<String> = genreSets.reduce { a, b -> a.intersect(b).toSet() }
    val label = shared.firstOrNull() ?: genres.firstOrNull()
    return label?.replaceFirstChar { it.uppercase() } ?: "Something new"
}

// ------------------------------------------------------------------------------ scoring

/**
 * Ranks [candidates] against [taste] and returns the best [limit].
 *
 * The score is additive so a strong signal can be seen in it: taste fit dominates, then a direct
 * recommendation from a watched title, then ratings, then the profile's own reactions, then the
 * active mood's gentle nudge and a small daily rotation.
 */
internal fun pickForTaste(
    candidates: List<CurioCandidate>,
    taste: CurioTaste,
    mood: CurioMood = CurioMood.ForYou,
    reactions: CurioReactions = CurioReactions(),
    dismissed: Set<String> = emptySet(),
    rotationSeed: Int = 0,
    nowYear: Int? = null,
    limit: Int = CURIO_ROW_SIZE,
    /** Genres this profile turned down, from the titles it hid. A lean, never a block. */
    dislikedGenres: Map<String, Int> = emptyMap(),
): List<CurioPick> {
    if (limit <= 0 || candidates.isEmpty()) return emptyList()
    val scored = scoreForTaste(candidates, taste, mood, reactions, dismissed, rotationSeed, nowYear, dislikedGenres)
    if (scored.isEmpty()) return emptyList()
    return spreadAcrossGenres(scored, limit).map { entry -> toPick(entry, taste, mood) }
}

/**
 * Every title that fits [taste] and [mood], best first, before any spreading across genres.
 * Ties fall back to name so the order is the same on every run.
 */
private fun scoreForTaste(
    candidates: List<CurioCandidate>,
    taste: CurioTaste,
    mood: CurioMood,
    reactions: CurioReactions,
    dismissed: Set<String>,
    rotationSeed: Int,
    nowYear: Int?,
    dislikedGenres: Map<String, Int>,
    /**
     * How strictly a title must fit: 0 needs the mood and the taste, 1 needs only the taste (the mood's
     * tone still holds), 2 needs only the mood's tone. Lower tiers are tried first; see [shelvesForKind].
     */
    tier: Int = 0,
): List<ScoredPick> = candidates
        .asSequence()
        .filter { it.item.id.isNotBlank() && it.item.name.isNotBlank() }
        .filterNot { it.item.curioKey() in dismissed }
        .filterNot { reactions.isHidden(it.item.curioKey()) }
        .filter { moodAllows(it.item, mood) }
        .distinctBy { it.item.curioKey() }
        .mapNotNull { candidate ->
            val genres = candidate.item.genres.mapTo(linkedSetOf(), ::normalize)
            if (genres.isEmpty()) return@mapNotNull null
            if (tier == 0 && !moodFits(genres, mood, candidate.item.ageRating)) return@mapNotNull null
            // Family keeps its own floor at every tier: a title must still be a family pick. Comedy alone is not
            // one, so an adult comedy with no rating cannot slip onto the Family shelf as a filler.
            // Every tier needs the mood's own genres. Loosening the later tiers let unrelated titles fill a shelf.
            if (tier >= 1 && !moodFits(genres, mood, candidate.item.ageRating)) {
                return@mapNotNull null
            }
            val overlap = genres.intersect(taste.genres.mapTo(linkedSetOf(), ::normalize))
            // Up to tier 1 a title sharing nothing with the taste has no business in its row. Tier 2 is the
            // last resort, so a shelf can still fill when the catalogue holds nothing that matches the taste.
            if (tier <= 1 && overlap.isEmpty() && candidate.relatedTo.isEmpty()) return@mapNotNull null

            val tasteFit = taste.seeds.sumOf { seed ->
                val shared = genres.intersect(seed.genres.mapTo(linkedSetOf(), ::normalize)).size
                if (shared == 0) 0.0 else shared.toDouble() / genres.size * seed.strength
            }
            val direct = candidate.relatedTo.isNotEmpty()
            val quality = candidate.item.imdbRating?.toDouble()?.coerceIn(0.0, 10.0)?.div(10.0) ?: 0.0
            val popularity = candidate.item.popularity
                ?.let { (ln1p(it.coerceAtLeast(0.0)) / 12.0).coerceIn(0.0, 1.0) }
                ?: 0.0

            ScoredPick(
                candidate = candidate,
                genres = genres,
                matchedGenre = overlap.firstOrNull(),
                score = tasteFit * 4.0 +
                    (if (direct) 3.0 else 0.0) +
                    quality * 0.25 +
                    popularity * 0.15 +
                    reactions.strength(candidate.item.curioKey()) * 0.75 +
                    moodScore(candidate.item, genres, mood, nowYear) +
                    rotationValue(candidate.item.curioKey(), rotationSeed) +
                    reactions.dislikePenalty(genres, dislikedGenres),
            )
        }
        .sortedWith(compareByDescending<ScoredPick> { it.score }.thenBy { it.candidate.item.name.lowercase() })
        .toList()

/**
 * Orders scored titles so the first [limit] are spread across genres rather than near-identical.
 * Titles that repeat a genre already picked are moved after the rest, so they only fill gaps.
 */
private fun spreadAcrossGenres(scored: List<ScoredPick>, limit: Int): List<ScoredPick> {
    val picked = mutableListOf<ScoredPick>()
    val deferred = mutableListOf<ScoredPick>()
    for (entry in scored) {
        if (picked.size >= limit) break
        // Genres are already normalised on a scored pick, so this compares sets without rebuilding them.
        if (picked.any { sharedGenreShare(entry.genres, it.genres) >= CURIO_DIVERSITY_THRESHOLD }) deferred += entry
        else picked += entry
    }
    if (picked.size < limit) {
        for (entry in deferred) {
            if (picked.size >= limit) break
            picked += entry
        }
    }
    return picked
}

private fun toPick(entry: ScoredPick, taste: CurioTaste, mood: CurioMood): CurioPick =
    CurioPick(
        item = entry.candidate.item,
        reason = when {
            entry.candidate.relatedTo.isNotEmpty() -> CurioReason.Taste(taste.name)
            mood == CurioMood.HiddenGems && entry.candidate.item.isHiddenGem() -> CurioReason.HiddenGem
            entry.matchedGenre != null -> CurioReason.Genre(entry.matchedGenre)
            else -> CurioReason.Popular
        },
        taste = taste,
    )

/**
 * One shelf per mood, with no title on two of them.
 *
 * Every mood ranks the whole catalogue for itself. The shelves are then filled in turns: each mood
 * takes its best title that no earlier mood has taken, so a title that suits two moods lands on
 * whichever one reaches it first, and every mood still gets a full shelf of its own.
 */
internal fun buildCurioMoodDecks(
    candidates: List<CurioCandidate>,
    seeds: List<CurioSeed>,
    moods: List<CurioMood> = CurioMood.entries,
    reactions: CurioReactions = CurioReactions(),
    dismissed: Set<String> = emptySet(),
    rotationSeed: Int = 0,
    nowYear: Int? = null,
    shelfSize: Int = CURIO_SHELF_SIZE,
    dislikedGenres: Map<String, Int> = emptyMap(),
    /** Each mood's own candidates. A mood with none ranks the shared [candidates]. */
    moodPools: Map<CurioMood, List<CurioCandidate>> = emptyMap(),
): Map<CurioMood, CurioDeck> {
    val movies = shelvesForKind(CurioKind.Movie, candidates, seeds, moods, reactions, dismissed, rotationSeed, nowYear, shelfSize, dislikedGenres, moodPools)
    val series = shelvesForKind(CurioKind.Series, candidates, seeds, moods, reactions, dismissed, rotationSeed, nowYear, shelfSize, dislikedGenres, moodPools)
    return moods.associateWith { mood ->
        CurioDeck(
            movieRows = movies[mood]?.let { listOf(CurioRow(taste = null, kind = CurioKind.Movie, picks = it)) }.orEmpty(),
            seriesRows = series[mood]?.let { listOf(CurioRow(taste = null, kind = CurioKind.Series, picks = it)) }.orEmpty(),
        )
    }
}

private fun shelvesForKind(
    kind: CurioKind,
    candidates: List<CurioCandidate>,
    seeds: List<CurioSeed>,
    moods: List<CurioMood>,
    reactions: CurioReactions,
    dismissed: Set<String>,
    rotationSeed: Int,
    nowYear: Int?,
    shelfSize: Int,
    dislikedGenres: Map<String, Int>,
    moodPools: Map<CurioMood, List<CurioCandidate>>,
): Map<CurioMood, List<CurioPick>> {
    // A kind with no seeds of its own borrows the other's, as buildCurioDeck does.
    val ownSeeds = seeds.filter { it.kind == kind }.ifEmpty { seeds }
    val ownCandidates = candidates.filter { it.kind == kind }
    if (ownCandidates.isEmpty() || ownSeeds.isEmpty()) return emptyMap()
    val tastes = buildCurioTastes(ownSeeds)

    val ranked = moods.associateWith { mood ->
        // A mood with its own list ranks that list, so its shelf holds titles that fit the mood. Otherwise it
        // ranks the shared pool, as before.
        // Once the lists exist, a mood ranks only its own list, so an empty list gives an empty shelf rather than
        // the whole catalogue. ForYou, and any use before the first list is saved, rank the shared pool.
        val pool = if (moodPools.isEmpty() || mood == CurioMood.ForYou) {
            ownCandidates
        } else {
            moodPools[mood]?.filter { it.kind == kind }.orEmpty()
        }
        // A title can be ranked under several tastes; it keeps the taste that fits it best.
        // Filled in tiers, strongest fit first, so a shelf only reaches for weaker titles when the
        // stronger ones run out. Every tier skips titles an earlier tier already holds.
        val picks = mutableListOf<CurioPick>()
        val claimed = HashSet<String>()
        // The turns can claim at most shelfSize titles per mood, so a mood never needs more than that
        // many plus the ones the others take. Capping here keeps the genre spread cheap.
        val needed = shelfSize * (moods.size + 1)
        for (tier in 0..CURIO_LAST_FILL_TIER) {
            val best = LinkedHashMap<String, Pair<ScoredPick, CurioTaste>>()
            for (taste in tastes) {
                for (entry in scoreForTaste(pool, taste, mood, reactions, dismissed, rotationSeed, nowYear, dislikedGenres, tier)) {
                    val key = entry.candidate.item.curioKey()
                    if (key in claimed) continue
                    val current = best[key]
                    if (current == null || entry.score > current.first.score) best[key] = entry to taste
                }
            }
            val ordered = best.values
                .sortedWith(compareByDescending<Pair<ScoredPick, CurioTaste>> { it.first.score }
                    .thenBy { it.first.candidate.item.name.lowercase() })
                .take(needed)
            // Spread this tier's ranking across genres before anything from it is taken.
            val byKey = ordered.associateBy { it.first.candidate.item.curioKey() }
            spreadAcrossGenres(ordered.map { it.first }, Int.MAX_VALUE).forEach { entry ->
                val key = entry.candidate.item.curioKey()
                claimed += key
                picks += toPick(entry, byKey.getValue(key).second, mood)
            }
            if (picks.size >= needed) break
        }
        picks
    }
    return allocateCurioShelves(ranked, shelfSize)
}

/** Fills each mood's shelf in turns, so no title is taken by two moods. */
internal fun allocateCurioShelves(
    ranked: Map<CurioMood, List<CurioPick>>,
    shelfSize: Int,
): Map<CurioMood, List<CurioPick>> {
    val claimed = HashSet<String>()
    val shelves = LinkedHashMap<CurioMood, MutableList<CurioPick>>()
    val cursors = HashMap<CurioMood, Int>()
    ranked.keys.forEach { mood ->
        shelves[mood] = mutableListOf()
        cursors[mood] = 0
    }
    var progressed = true
    while (progressed) {
        progressed = false
        for ((mood, options) in ranked) {
            val shelf = shelves.getValue(mood)
            if (shelf.size >= shelfSize) continue
            var index = cursors.getValue(mood)
            while (index < options.size && options[index].item.curioKey() in claimed) index++
            if (index < options.size) {
                val pick = options[index]
                shelf += pick
                claimed += pick.item.curioKey()
                progressed = true
                index++
            }
            cursors[mood] = index
        }
    }
    // A shelf that the turns left short (the pool ran out of titles nobody else wanted) is topped up from
    // its own ranking, so a mood still shows a full shelf. Only then does a title appear on two shelves.
    ranked.forEach { (mood, options) ->
        val shelf = shelves.getValue(mood)
        if (shelf.size >= shelfSize) return@forEach
        val own = shelf.mapTo(HashSet()) { it.item.curioKey() }
        for (pick in options) {
            if (shelf.size >= shelfSize) break
            if (own.add(pick.item.curioKey())) shelf += pick
        }
    }
    return shelves.filterValues { it.isNotEmpty() }
}

/**
 * The genres a profile actually watches, most-watched first.
 *
 * Built from the seeds rather than from a fixed list, so the strip offers "Anime" and "Western"
 * only to someone who watches them, instead of every genre in a catalogue. A viewer with no
 * history has no genres, which is honest: there is nothing to filter by yet.
 */
internal fun curioGenreStrip(seeds: List<CurioSeed>, limit: Int = CURIO_GENRE_STRIP_SIZE): List<String> {
    if (seeds.isEmpty()) return emptyList()
    val counts = HashMap<String, Double>()
    val seen = HashMap<String, Int>()
    seeds.forEach { seed ->
        val share = seed.strength
        seed.genres.map(::normalize).distinct().forEach { genre ->
            counts[genre] = (counts[genre] ?: 0.0) + share
            seen[genre] = (seen[genre] ?: 0) + 1
        }
    }
    // Ordered by weight, then by how many titles carry it: recency alone lets one recent film
    // outrank a genre watched repeatedly, and a strip should lead with the taste seen most.
    return counts.entries
        .sortedWith(
            compareByDescending<Map.Entry<String, Double>> { it.value }
                .thenByDescending { seen[it.key] ?: 0 }
                .thenBy { it.key }
        )
        .take(limit)
        .map { it.key }
}

/**
 * A shelf filtered to one genre.
 *
 * Unlike the mood strip, which leans, this restricts: choosing "Horror" means wanting horror, so a
 * title without that genre is not a weaker answer, it is the wrong one.
 */
internal fun filterByGenre(
    candidates: List<CurioCandidate>,
    genre: String?,
): List<CurioCandidate> {
    if (genre.isNullOrBlank()) return candidates
    val wanted = normalize(genre)
    return candidates.filter { candidate ->
        candidate.item.genres.any { normalize(it) == wanted }
    }
}

/** The filters beside All, Films and Series. Each one is a fixed rule over how a title is tagged. */
enum class CurioFilter { Documentary, Anime }

/**
 * Keeps only the titles a filter picks. With no filter (All), anime is left out, because it has its own chip.
 *
 * Anime has no genre of its own in the catalogue, so it is animation in Japanese, or any title tagged anime.
 */
internal fun filterByCurioFilter(
    candidates: List<CurioCandidate>,
    filter: CurioFilter?,
): List<CurioCandidate> = when (filter) {
    null -> candidates.filterNot(::isAnimeCandidate)
    CurioFilter.Documentary -> candidates.filter { candidate ->
        candidate.item.genres.any { normalize(it) == "documentary" }
    }
    CurioFilter.Anime -> candidates.filter(::isAnimeCandidate)
}

private fun isAnimeCandidate(candidate: CurioCandidate): Boolean {
    val genres = candidate.item.genres.map(::normalize)
    return "anime" in genres ||
        ("animation" in genres && normalize(candidate.item.language.orEmpty()) in CurioJapaneseLanguages)
}

private val CurioJapaneseLanguages = setOf("ja", "jpn", "japanese")

/** How many suggestions a mood shows in total, films and series together. */
internal const val CURIO_MOOD_SHELF_TOTAL = 12

/**
 * Caps a mood's shelf at [total] titles across films and series together. Films and series are taken in turn,
 * so both kinds stay in the mix, and each keeps its own ranking.
 */
internal fun CurioDeck.capTotal(total: Int = CURIO_MOOD_SHELF_TOTAL): CurioDeck {
    val films = movieRows.flatMap { it.picks }
    val series = seriesRows.flatMap { it.picks }
    var filmCount = 0
    var seriesCount = 0
    while (filmCount + seriesCount < total) {
        val canFilm = filmCount < films.size
        val canSeries = seriesCount < series.size
        if (!canFilm && !canSeries) break
        if (canFilm && (filmCount <= seriesCount || !canSeries)) filmCount++ else seriesCount++
    }
    return CurioDeck(
        movieRows = if (filmCount > 0) {
            listOf(CurioRow(taste = null, kind = CurioKind.Movie, picks = films.take(filmCount)))
        } else {
            emptyList()
        },
        seriesRows = if (seriesCount > 0) {
            listOf(CurioRow(taste = null, kind = CurioKind.Series, picks = series.take(seriesCount)))
        } else {
            emptyList()
        },
    )
}

/**
 * The anime shelf: one flat list of [CURIO_ANIME_SHELF_SIZE] suggestions, with no moods.
 *
 * Films and series are taken in turn, so the list keeps the ranking of each kind rather than
 * filling up with one kind first. An empty result stays empty, so the page shows its empty message.
 */
internal fun CurioDeck.flatAnimeShelf(size: Int = CURIO_ANIME_SHELF_SIZE): CurioDeck {
    val films = movieRows.flatMap { it.picks }
    val series = seriesRows.flatMap { it.picks }
    val picks = mutableListOf<CurioPick>()
    var index = 0
    while (picks.size < size && (index < films.size || index < series.size)) {
        films.getOrNull(index)?.let { picks += it }
        if (picks.size < size) series.getOrNull(index)?.let { picks += it }
        index++
    }
    if (picks.isEmpty()) return CurioDeck()
    return CurioDeck(movieRows = listOf(CurioRow(taste = null, kind = null, picks = picks)))
}

/**
 * Builds both shelves, each from the tastes of its own kind.
 *
 * Films and series are scored separately because their tastes differ: someone's film history says
 * little about which series to suggest. A kind with no seeds of its own borrows the other's, so a
 * profile that only watches films still gets a series row rather than an empty gap.
 */
internal fun buildCurioDeck(
    candidates: List<CurioCandidate>,
    seeds: List<CurioSeed>,
    mood: CurioMood = CurioMood.ForYou,
    reactions: CurioReactions = CurioReactions(),
    dismissed: Set<String> = emptySet(),
    rotationSeed: Int = 0,
    nowYear: Int? = null,
    rowSize: Int = CURIO_ROW_SIZE,
    dislikedGenres: Map<String, Int> = emptyMap(),
): CurioDeck {
    if (candidates.isEmpty() || seeds.isEmpty()) return CurioDeck()

    fun rowsFor(kind: CurioKind): List<CurioRow> {
        val ownSeeds = seeds.filter { it.kind == kind }.ifEmpty { seeds }
        val ownCandidates = candidates.filter { it.kind == kind }
        if (ownCandidates.isEmpty()) return emptyList()

        val tastes = buildCurioTastes(ownSeeds)
        return tastes.mapNotNull { taste ->
            val picks = pickForTaste(
                candidates = ownCandidates,
                taste = taste,
                mood = mood,
                reactions = reactions,
                dismissed = dismissed,
                rotationSeed = rotationSeed,
                nowYear = nowYear,
                limit = rowSize,
                dislikedGenres = dislikedGenres,
            )
            if (picks.size < CURIO_MIN_ROW_SIZE) null
            else CurioRow(taste = taste, kind = kind, picks = picks)
        }
    }

    return CurioDeck(
        movieRows = rowsFor(CurioKind.Movie),
        seriesRows = rowsFor(CurioKind.Series),
    )
}

// ------------------------------------------------------------------------------ helpers

private data class ScoredPick(
    val candidate: CurioCandidate,
    val genres: Set<String>,
    val matchedGenre: String?,
    val score: Double,
)

/** The stable identity of a title across addons: kind plus id, lowercased. */
internal fun MetaPreview.curioKey(): String = "${type.name.lowercase()}:${id.trim().lowercase()}"

internal fun normalize(value: String): String = value.trim().lowercase()

/** Jaccard overlap of two sets that are already normalised: no sets are built, so it is cheap in a loop. */
private fun sharedGenreShare(left: Set<String>, right: Set<String>): Double {
    if (left.isEmpty() || right.isEmpty()) return 0.0
    val shared = left.count { it in right }
    return shared.toDouble() / (left.size + right.size - shared)
}

private fun genreOverlap(left: Set<String>, right: Set<String>): Double {
    if (left.isEmpty() || right.isEmpty()) return 0.0
    val a = left.mapTo(linkedSetOf(), ::normalize)
    val b = right.mapTo(linkedSetOf(), ::normalize)
    return a.intersect(b).size.toDouble() / a.union(b).size
}

/** A title is a hidden gem when it is well rated but nobody has heard of it. */
internal fun MetaPreview.isHiddenGem(): Boolean {
    val rating = imdbRating?.toDouble() ?: return false
    if (rating < CURIO_HIDDEN_GEM_MIN_RATING) return false
    val votes = voteCount
    if (votes != null) return votes in 1..CURIO_HIDDEN_GEM_MAX_VOTES
    val pop = popularity
    return pop == null || pop < CURIO_HIDDEN_GEM_MAX_POPULARITY
}

/**
 * A small, stable daily nudge so the shelf is not identical every day.
 *
 * Deterministic on purpose: the same title must not move around while the user is looking at it,
 * and the rotation has to be reproducible for a test to pin it.
 */
internal fun rotationValue(key: String, rotationSeed: Int): Double {
    if (rotationSeed == 0) return 0.0
    var hash = 2166136261L
    for (character in key) {
        hash = hash xor character.code.toLong()
        hash = (hash * 16777619L) and 0xFFFFFFFFL
    }
    val mixed = (hash xor rotationSeed.toLong()) and 0xFFFFFFFFL
    return (mixed % 1000L) / 1000.0 * CURIO_ROTATION_WEIGHT
}

private fun moodAllows(item: MetaPreview, mood: CurioMood): Boolean {
    if (mood == CurioMood.Family) {
        val rating = item.ageRating?.trim()?.lowercase()
        if (rating != null && rating in CurioAdultRatings) return false
        if (item.genres.any { normalize(it) == "horror" }) return false
    }
    if (mood == CurioMood.Quick) {
        val minutes = runtimeMinutes(item.runtime)
        if (minutes != null && minutes > CURIO_QUICK_MAX_MINUTES && item.isMovie()) return false
    }
    // The calm moods also turn away badly rated films: a comfort pick should not be a poor film.
    if (mood == CurioMood.FeelGood || mood == CurioMood.Cozy) {
        val rating = item.imdbRating
        if (rating != null && rating < CURIO_CALM_MIN_RATING) return false
    }
    return true
}

/**
 * A mood is a hard filter, not just a nudge: a title must carry at least one genre that belongs to
 * the mood. Taste can still rank titles, but it cannot pull a title in that the mood does not want.
 * Feel-good also turns away anything dark, so a comedy-thriller does not count as feel-good.
 */
private fun moodFits(
    genres: Set<String>,
    mood: CurioMood,
    ageRating: String?,
    requireWanted: Boolean = true,
): Boolean {
    // Family needs a family or kids genre. A family rating alone is not enough: a TV-PG sitcom or a cartoon for
    // adults would otherwise pass, which put Frasier, Family Guy and South Park on the Family shelf.
    val wanted: Set<String> = when (mood) {
        CurioMood.FeelGood -> CurioFeelGoodGenres
        CurioMood.Cozy -> CurioCozyGenres
        CurioMood.Funny -> setOf("comedy")
        CurioMood.Romantic -> setOf("romance")
        CurioMood.Moving -> CurioMovingGenres
        CurioMood.Scary -> setOf("horror")
        CurioMood.Thriller -> CurioThrillerGenres
        CurioMood.Gritty -> CurioGrittyGenres
        CurioMood.MindBending -> CurioMindGenres
        CurioMood.Strange -> CurioStrangeGenres
        CurioMood.Family -> setOf("family", "kids")
        else -> return true
    }
    if (requireWanted && genres.none { it in wanted }) return false
    // Tone vetoes: a title that carries any of these is not the mood, however many other tags match.
    val vetoes: Set<String> = when (mood) {
        CurioMood.FeelGood, CurioMood.Cozy -> CurioDarkGenres + CurioActionGenres + CurioSciFiGenres
        CurioMood.Family -> CurioDarkGenres + CurioFamilySciFiGenres
        // Strange can be drama or mystery (Stranger Things), so only the hard genres veto it.
        CurioMood.Strange -> CurioActionGenres + setOf("crime", "horror", "war")
        // Crime is a thriller tag, and animated crime comedies carry it too, so family animation is kept out of these.
        CurioMood.Thriller, CurioMood.Gritty -> CurioKidsGenres
        else -> emptySet()
    }
    if (genres.any { it in vetoes }) return false
    return true
}

private fun moodScore(item: MetaPreview, genres: Set<String>, mood: CurioMood, nowYear: Int?): Double =
    when (mood) {
        CurioMood.ForYou -> 0.0
        CurioMood.FeelGood ->
            genres.count { it in CurioFeelGoodGenres } * 0.9 - genres.count { it in CurioDarkGenres } * 0.5 +
                (if ((item.imdbRating ?: 0f) >= 7f) 0.5 else 0.0)
        CurioMood.Cozy ->
            genres.count { it in CurioCozyGenres } * 0.9 - genres.count { it in CurioDarkGenres } * 0.6 +
                (runtimeMinutes(item.runtime)?.let { if (it <= 110) 0.4 else 0.0 } ?: 0.0)
        CurioMood.Funny ->
            genres.count { it == "comedy" } * 1.0 - genres.count { it in CurioGrimGenres } * 0.4
        CurioMood.Romantic ->
            genres.count { it == "romance" } * 1.0 + genres.count { it == "comedy" } * 0.3
        CurioMood.Moving ->
            genres.count { it in CurioMovingGenres } * 0.9 - genres.count { it == "comedy" } * 0.3 +
                (if ((item.imdbRating ?: 0f) >= 7f) 0.3 else 0.0)
        CurioMood.Scary ->
            genres.count { it == "horror" } * 1.2 + genres.count { it == "thriller" } * 0.3 -
                genres.count { it == "comedy" } * 0.4
        CurioMood.Thriller ->
            genres.count { it in CurioThrillerGenres } * 0.9 - genres.count { it == "comedy" } * 0.4
        CurioMood.Gritty ->
            // The rating floor is lower on purpose: a bleak, low-rated film is still a fit here.
            genres.count { it in CurioGrittyGenres } * 0.8 - genres.count { it == "family" || it == "animation" } * 0.5
        CurioMood.MindBending ->
            genres.count { it in CurioMindGenres } * 0.8 - genres.count { it == "comedy" } * 0.3
        CurioMood.Strange ->
            genres.count { it in CurioStrangeGenres } * 0.8 - genres.count { it == "drama" } * 0.2
        CurioMood.HiddenGems -> if (item.isHiddenGem()) 1.5 else -0.4
        CurioMood.Family ->
            (if (item.ageRating?.trim()?.lowercase() in CurioFamilyRatings) 0.9 else 0.0) +
                (if ("family" in genres || "animation" in genres) 0.7 else 0.0)
        CurioMood.International -> when {
            item.language.isNullOrBlank() -> -0.1
            normalize(item.language) in CurioEnglishLanguages -> -0.5
            else -> 1.2
        }
        CurioMood.Quick -> {
            val minutes = runtimeMinutes(item.runtime)
            when {
                minutes == null -> 0.0
                minutes <= CURIO_QUICK_MAX_MINUTES -> 0.6
                minutes <= CURIO_QUICK_MAX_MINUTES + 20 -> -0.6
                else -> -1.6
            }
        }
    }

/** The year a title came out, from the raw date when present, else the release label. */
internal fun releaseYear(item: MetaPreview): Int? {
    val raw = item.rawReleaseDate?.trim().orEmpty()
    if (raw.length >= 4) raw.take(4).toIntOrNull()?.let { if (it in 1888..2200) return it }
    return CurioYearRegex.find(item.releaseInfo?.trim().orEmpty())?.value?.toIntOrNull()
}

/** Minutes from a runtime label such as "1h 42m", "102 min" or "102". */
internal fun runtimeMinutes(runtime: String?): Int? {
    val text = runtime?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    val hours = Regex("(\\d+)\\s*h").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    val fromUnit = Regex("(\\d+)\\s*m").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val minutes = when {
        fromUnit != null -> fromUnit
        hours > 0 -> 0
        else -> Regex("(\\d+)").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }
    return (hours * 60 + minutes).takeIf { it > 0 }
}

private fun MetaPreview.isMovie(): Boolean = type.name.equals("MOVIE", ignoreCase = true)

internal const val CURIO_SEED_LIMIT = 8
internal const val CURIO_MAX_TASTES = 3
/** Genres offered as a filter: enough to be useful, few enough to scroll with a remote. */
internal const val CURIO_GENRE_STRIP_SIZE = 10
internal const val CURIO_ROW_SIZE = 12
internal const val CURIO_MIN_ROW_SIZE = 3
internal const val CURIO_CLUSTER_THRESHOLD = 0.5
internal const val CURIO_DIVERSITY_THRESHOLD = 0.6
/** Large enough that near-equal titles reorder between visits, small enough that a strong taste match still leads. */
internal const val CURIO_ROTATION_WEIGHT = 2.0
/** The last fallback tier a shelf may reach for: any title whose tone the mood allows. See [scoreForTaste]. */
internal const val CURIO_LAST_FILL_TIER = 2
internal const val CURIO_HIDDEN_GEM_MIN_RATING = 7.5
internal const val CURIO_HIDDEN_GEM_MAX_VOTES = 20_000
internal const val CURIO_HIDDEN_GEM_MAX_POPULARITY = 30.0
internal const val CURIO_QUICK_MAX_MINUTES = 100
/** Titles on each mood's shelf, per kind: fifteen films, fifteen series. */
internal const val CURIO_SHELF_SIZE = 15
/** How many suggestions the anime shelf shows. Anime has no moods, so it is one flat list of this many. */
internal const val CURIO_ANIME_SHELF_SIZE = 20
/** Feel-good and cozy turn away anything rated below this, when it has a rating at all. */
internal const val CURIO_CALM_MIN_RATING = 6f

private val CurioYearRegex = Regex("(18|19|20|21)\\d{2}")
// Animation alone says nothing about tone (anime war dramas are animated), so it is never a qualifier here.
private val CurioFeelGoodGenres = setOf("comedy", "romance", "family")
private val CurioCozyGenres = setOf("comedy", "family")
private val CurioActionGenres = setOf("action", "action & adventure", "war & politics")
private val CurioGrimGenres = setOf("thriller", "horror", "war")
private val CurioMovingGenres = setOf("drama", "romance")
private val CurioThrillerGenres = setOf("thriller", "crime", "mystery")
private val CurioGrittyGenres = setOf("crime", "drama", "war")
private val CurioMindGenres = setOf("science fiction", "sci-fi", "sci-fi & fantasy", "mystery", "thriller")
private val CurioStrangeGenres = setOf("fantasy", "science fiction", "sci-fi", "sci-fi & fantasy")
private val CurioDarkGenres = setOf("horror", "thriller", "crime", "mystery", "drama", "war")
// Science fiction and fantasy are not cosy or feel-good, even when played for laughs (satire such as Idiocracy).
private val CurioSciFiGenres = setOf("sci-fi & fantasy", "fantasy", "science fiction", "sci-fi")
// Family needs a genre a family would sit down to. Comedy alone is not enough: a catalogue title often has no
// age rating, so an R comedy such as This Is the End would otherwise pass. A confirmed family rating skips this.
private val CurioFamilyGenres = setOf("family", "animation")
// Sci-fi played for adults (cyberpunk, space opera) is vetoed; plain fantasy stays, as it does in family films.
private val CurioFamilySciFiGenres = setOf("sci-fi & fantasy", "science fiction", "sci-fi")
// Animation and family films are not thrillers or gritty dramas, whatever crime tag they carry.
private val CurioKidsGenres = setOf("animation", "family")
private val CurioEnglishLanguages = setOf("en", "eng", "english")
private val CurioAdultRatings = setOf("r", "tv-ma", "nc-17", "18", "18+", "mature")
private val CurioFamilyRatings = setOf("g", "pg", "tv-g", "tv-y", "tv-y7", "tv-pg", "u", "all", "0+", "6+", "7+")
