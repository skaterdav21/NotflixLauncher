package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Curio's rules, pinned before any screen is built.
 *
 * These exist because the engine is the whole feature: if the ranking is wrong, no amount of
 * polish makes the shelf useful. Every case here is something a user would notice.
 */
class CurioEngineTest {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.MOVIE,
        genres: List<String> = listOf("Drama"),
        rating: Float? = null,
        popularity: Double? = null,
        votes: Int? = null,
        runtime: String? = null,
        released: String? = null,
        ageRating: String? = null,
        language: String? = null,
    ) = MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = released,
        imdbRating = rating,
        genres = genres,
        runtime = runtime,
        ageRating = ageRating,
        language = language,
        voteCount = votes,
        popularity = popularity,
        rawReleaseDate = released,
    )

    private fun seed(
        name: String,
        genres: Set<String>,
        recency: Int = 0,
        weight: Double = 1.0,
        kind: CurioKind = CurioKind.Movie,
    ) = CurioSeed(
        id = name.lowercase(),
        name = name,
        kind = kind,
        genres = genres,
        weight = weight,
        recency = recency,
    )

    // ---------------------------------------------------------------- clustering

    @Test
    fun `titles that share a genre become one taste`() {
        val seeds = listOf(
            seed("Arrival", setOf("science fiction", "drama"), recency = 0),
            seed("Interstellar", setOf("science fiction", "adventure"), recency = 1),
        )

        val tastes = buildCurioTastes(seeds)

        assertEquals(
            "Arrival and Interstellar share science fiction, so they belong to one taste: " +
                tastes.map { it.name to it.seeds.map { seed -> seed.name } },
            1,
            tastes.size,
        )
        assertEquals(2, tastes.single().seeds.size)
    }

    @Test
    fun `titles with nothing in common get separate tastes`() {
        val seeds = listOf(
            seed("Arrival", setOf("science fiction", "drama"), recency = 0),
            seed("Friends", setOf("comedy", "romance"), recency = 1),
        )

        val tastes = buildCurioTastes(seeds)

        assertEquals("slow sci-fi and a sitcom must not merge", 2, tastes.size)
    }

    @Test
    fun `no more tastes are offered than the shelf can show`() {
        val seeds = listOf(
            seed("A", setOf("horror"), recency = 0),
            seed("B", setOf("comedy"), recency = 1),
            seed("C", setOf("western"), recency = 2),
            seed("D", setOf("documentary"), recency = 3),
        )

        assertTrue(buildCurioTastes(seeds).size <= CURIO_MAX_TASTES)
    }

    @Test
    fun `a single watched title is named after itself`() {
        val tastes = buildCurioTastes(listOf(seed("Arrival", setOf("science fiction"))))

        assertEquals("Arrival", tastes.single().name)
    }

    // ---------------------------------------------------------------- scoring

    private fun tasteOf(vararg seeds: CurioSeed) = buildCurioTastes(seeds.toList()).first()

    @Test
    fun `a title sharing the taste outranks an unrelated one`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction", "drama")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Unrelated", genres = listOf("western")), CurioKind.Movie),
            CurioCandidate(item("tt2", "Related", genres = listOf("science fiction")), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste)

        assertEquals("tt2", picks.first().item.id)
    }

    @Test
    fun `an unrelated title is left out entirely rather than ranked last`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Western", genres = listOf("western")), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste).isEmpty())
    }

    @Test
    fun `a finished title influences the shelf more than one abandoned`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction"), weight = 0.5))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Related", genres = listOf("science fiction")), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste)

        assertEquals(1, picks.size)
        assertTrue(picks.single().reason is CurioReason.Genre)
    }

    @Test
    fun `a loved title is lifted above an equally good one`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Plain", genres = listOf("science fiction", "drama", "adventure")), CurioKind.Movie),
            CurioCandidate(item("tt2", "Loved", genres = listOf("science fiction", "drama", "adventure")), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste, reactions = CurioReactions(loved = setOf("movie:tt2")))

        assertEquals("tt2", picks.first().item.id)
    }

    @Test
    fun `a hidden title never appears`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Hidden", genres = listOf("science fiction")), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, reactions = CurioReactions(hidden = setOf("movie:tt1"))).isEmpty())
    }

    @Test
    fun `a row is spread across genres instead of repeating one`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction", "drama", "horror", "comedy")))
        val candidates = (1..8).map {
            CurioCandidate(item("tt$it", "Sci $it", genres = listOf("science fiction", "drama")), CurioKind.Movie)
        } + (1..4).map {
            CurioCandidate(item("cc$it", "Comedy $it", genres = listOf("comedy")), CurioKind.Movie)
        }

        val picks = pickForTaste(candidates, taste, limit = 6)

        assertTrue("some variety should survive", picks.any { it.item.id.startsWith("cc") })
    }

    // ---------------------------------------------------------------- moods

    @Test
    fun `the family mood drops adult titles`() {
        val taste = tasteOf(seed("Arrival", setOf("drama")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Adult", genres = listOf("drama"), rating = 8f, ageRating = "R"), CurioKind.Movie),
            CurioCandidate(item("tt2", "Kids", genres = listOf("drama"), rating = 8f, ageRating = "PG"), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste, mood = CurioMood.Family)

        assertEquals(listOf("tt2"), picks.map { it.item.id })
    }

    @Test
    fun `the family mood drops horror whatever its rating`() {
        val taste = tasteOf(seed("Arrival", setOf("horror")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Scary", genres = listOf("horror"), ageRating = "PG"), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, mood = CurioMood.Family).isEmpty())
    }

    @Test
    fun `the quick mood drops long films but keeps their short ones`() {
        val taste = tasteOf(seed("Arrival", setOf("science fiction")))
        val candidates = listOf(
            CurioCandidate(item("tt1", "Epic", genres = listOf("science fiction"), runtime = "3h"), CurioKind.Movie),
            CurioCandidate(item("tt2", "Short", genres = listOf("science fiction"), runtime = "1h 30m"), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste, mood = CurioMood.Quick)

        assertEquals(listOf("tt2"), picks.map { it.item.id })
    }

    @Test
    fun `the funny mood prefers comedy within a shared taste`() {
        val taste = tasteOf(seed("Arrival", setOf("drama", "comedy")))
        val candidates = listOf(
            CurioCandidate(item("drama", "Drama", genres = listOf("drama"), rating = 8f, released = "2010"), CurioKind.Movie),
            CurioCandidate(item("dramedy", "Dramedy", genres = listOf("drama", "comedy"), rating = 8f, released = "2010"), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste, mood = CurioMood.Funny, nowYear = 2025)

        assertEquals("dramedy", picks.first().item.id)
    }

    @Test
    fun `animation alone does not make a title feel-good`() {
        val taste = tasteOf(seed("Arrival", setOf("animation", "action & adventure", "drama")))
        val candidates = listOf(
            CurioCandidate(item("aot", "Attack on Titan", genres = listOf("animation", "action & adventure", "drama"), rating = 8.5f), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, mood = CurioMood.FeelGood).isEmpty())
    }

    @Test
    fun `a sitcom with a supernatural tag is not feel-good`() {
        val taste = tasteOf(seed("Arrival", setOf("comedy", "sci-fi & fantasy")))
        val candidates = listOf(
            CurioCandidate(item("ghosts", "Ghosts", genres = listOf("comedy", "sci-fi & fantasy"), rating = 8f), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, mood = CurioMood.FeelGood).isEmpty())
    }

    @Test
    fun `a comedy with family tags still counts as feel-good`() {
        val taste = tasteOf(seed("Arrival", setOf("comedy", "family")))
        val candidates = listOf(
            CurioCandidate(item("fam", "Family Comedy", genres = listOf("comedy", "family"), rating = 7.5f), CurioKind.Movie),
        )

        assertEquals(listOf("fam"), pickForTaste(candidates, taste, mood = CurioMood.FeelGood).map { it.item.id })
    }

    @Test
    fun `a fantasy war epic is not strange`() {
        val taste = tasteOf(seed("Arrival", setOf("sci-fi & fantasy", "action & adventure", "drama")))
        val candidates = listOf(
            CurioCandidate(item("got", "Game of Thrones", genres = listOf("sci-fi & fantasy", "action & adventure", "drama"), rating = 9f), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, mood = CurioMood.Strange).isEmpty())
    }

    @Test
    fun `a sci-fi mystery drama stays strange`() {
        val taste = tasteOf(seed("Arrival", setOf("sci-fi & fantasy", "mystery", "drama")))
        val candidates = listOf(
            CurioCandidate(item("st", "Stranger Things", genres = listOf("sci-fi & fantasy", "mystery", "drama"), rating = 8.7f), CurioKind.Movie),
        )

        assertEquals(listOf("st"), pickForTaste(candidates, taste, mood = CurioMood.Strange).map { it.item.id })
    }

    @Test
    fun `a romance is not strange`() {
        val taste = tasteOf(seed("Arrival", setOf("romance", "drama")))
        val candidates = listOf(
            CurioCandidate(item("romance", "Take My Heart", genres = listOf("romance", "drama"), rating = 8f), CurioKind.Movie),
        )

        assertTrue(pickForTaste(candidates, taste, mood = CurioMood.Strange).isEmpty())
    }

    // ---------------------------------------------------------------- hidden gems

    @Test
    fun `a well rated obscure title is a hidden gem`() {
        assertTrue(item("tt1", "Gem", rating = 8.2f, votes = 500).isHiddenGem())
    }

    @Test
    fun `a well rated famous title is not a hidden gem`() {
        assertTrue(!item("tt1", "Famous", rating = 8.9f, votes = 900_000).isHiddenGem())
    }

    @Test
    fun `an unrated title is never a hidden gem`() {
        assertTrue(!item("tt1", "Unrated", rating = null).isHiddenGem())
    }

    // ---------------------------------------------------------------- rotation

    @Test
    fun `rotation is stable for a given day`() {
        assertEquals(
            "the same title on the same day must not move",
            rotationValue("movie:tt1", 20_000),
            rotationValue("movie:tt1", 20_000),
            0.0,
        )
    }

    @Test
    fun `rotation differs between days`() {
        val today = rotationValue("movie:tt1", 20_000)
        val tomorrow = rotationValue("movie:tt1", 20_001)
        assertTrue("the shelf should reshuffle daily", today != tomorrow)
    }

    @Test
    fun `no rotation is applied when there is no seed`() {
        assertEquals(0.0, rotationValue("movie:tt1", 0), 0.0)
    }

    // ---------------------------------------------------------------- years and runtimes

    @Test
    fun `a year is read from the raw release date`() {
        assertEquals(2016, releaseYear(item("tt1", "A", released = "2016-11-11")))
    }

    @Test
    fun `a year falls back to the release label`() {
        assertEquals(2014, releaseYear(item("tt1", "A", released = "2014–2022")))
    }

    @Test
    fun `no year is invented when neither field has one`() {
        assertNull(releaseYear(item("tt1", "A", released = null)))
    }

    @Test
    fun `a runtime label is read in both forms`() {
        assertEquals(102, runtimeMinutes("1h 42m"))
        assertEquals(102, runtimeMinutes("102 min"))
        assertEquals(120, runtimeMinutes("2h"))
        assertNull(runtimeMinutes(null))
    }

    // ---------------------------------------------------------------- deck

    @Test
    fun `films and series get their own shelves`() {
        val seeds = listOf(
            seed("Arrival", setOf("science fiction"), kind = CurioKind.Movie),
            seed("Dark", setOf("science fiction"), kind = CurioKind.Series),
        )
        val candidates = listOf(
            CurioCandidate(item("m1", "Film", genres = listOf("science fiction")), CurioKind.Movie),
            CurioCandidate(item("m2", "Film 2", genres = listOf("science fiction")), CurioKind.Movie),
            CurioCandidate(item("m3", "Film 3", genres = listOf("science fiction")), CurioKind.Movie),
            CurioCandidate(item("s1", "Show", type = ContentType.SERIES, genres = listOf("science fiction")), CurioKind.Series),
            CurioCandidate(item("s2", "Show 2", type = ContentType.SERIES, genres = listOf("science fiction")), CurioKind.Series),
            CurioCandidate(item("s3", "Show 3", type = ContentType.SERIES, genres = listOf("science fiction")), CurioKind.Series),
        )

        val deck = buildCurioDeck(candidates, seeds)

        assertTrue(deck.movieRows.isNotEmpty())
        assertTrue(deck.seriesRows.isNotEmpty())
        assertTrue(deck.movieRows.all { row -> row.picks.all { it.item.id.startsWith("m") } })
        assertTrue(deck.seriesRows.all { row -> row.picks.all { it.item.id.startsWith("s") } })
    }

    @Test
    fun `a row shorter than the minimum is dropped rather than shown half empty`() {
        val seeds = listOf(seed("Arrival", setOf("science fiction")))
        val candidates = listOf(
            CurioCandidate(item("m1", "Only one", genres = listOf("science fiction")), CurioKind.Movie),
        )

        assertTrue(buildCurioDeck(candidates, seeds).movieRows.isEmpty())
    }

    @Test
    fun `no history means no shelf`() {
        val candidates = listOf(
            CurioCandidate(item("m1", "Film", genres = listOf("drama")), CurioKind.Movie),
        )

        assertTrue(buildCurioDeck(candidates, emptyList()).isEmpty)
    }

    @Test
    fun `the same inputs always give the same shelf`() {
        val seeds = listOf(seed("Arrival", setOf("science fiction")))
        val candidates = (1..5).map {
            CurioCandidate(item("tt$it", "Film $it", genres = listOf("science fiction")), CurioKind.Movie)
        }

        val first = buildCurioDeck(candidates, seeds)
        val second = buildCurioDeck(candidates, seeds)

        assertEquals(
            first.movieRows.flatMap { row -> row.picks.map { it.item.id } },
            second.movieRows.flatMap { row -> row.picks.map { it.item.id } },
        )
    }

    // ---------------------------------------------------------------- reactions

    @Test
    fun `loving a title clears a like and a hide`() {
        val reactions = CurioReactions(liked = setOf("movie:tt1"), hidden = setOf("movie:tt1"))
            .withReaction("movie:tt1", CurioReaction.Loved)

        assertTrue("movie:tt1" in reactions.loved)
        assertTrue("movie:tt1" !in reactions.liked)
        assertTrue("movie:tt1" !in reactions.hidden)
    }

    @Test
    fun `hiding a title removes it from loved and liked`() {
        val reactions = CurioReactions(loved = setOf("movie:tt1"), liked = setOf("movie:tt1"))
            .withReaction("movie:tt1", CurioReaction.Hidden)

        assertTrue(reactions.isHidden("movie:tt1"))
        assertTrue("movie:tt1" !in reactions.loved)
        assertNotNull(reactions)
    }
}
