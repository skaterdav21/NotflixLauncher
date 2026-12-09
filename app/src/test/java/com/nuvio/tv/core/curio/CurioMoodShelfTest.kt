package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shelves each mood shows: fifteen titles, and no title on two moods.
 */
class CurioMoodShelfTest {

    private fun item(
        id: String,
        name: String,
        genres: List<String> = listOf("Comedy"),
        rating: Float? = 7.5f,
    ) = MetaPreview(
        id = id,
        type = ContentType.MOVIE,
        name = name,
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = "2010",
        imdbRating = rating,
        genres = genres,
        runtime = "95 min",
        ageRating = null,
        language = "en",
        voteCount = null,
        popularity = null,
        rawReleaseDate = "2010-01-01",
    )

    private fun seed(name: String, genres: Set<String>) = CurioSeed(
        id = name.lowercase(),
        name = name,
        kind = CurioKind.Movie,
        genres = genres,
        weight = 1.0,
        recency = 0,
    )

    private fun candidates(count: Int, genres: List<String>, rating: Float? = 7.5f): List<CurioCandidate> =
        (1..count).map { n ->
            CurioCandidate(item("t$n-${genres.first()}", "Title $n ${genres.first()}", genres, rating), CurioKind.Movie)
        }

    @Test
    fun `a shelf never lists the same title twice`() {
        val pool = candidates(60, listOf("Comedy", "Family")) + candidates(60, listOf("Drama", "Romance"))
        val decks = buildCurioMoodDecks(
            candidates = pool,
            seeds = listOf(seed("Seed", setOf("comedy", "drama", "romance", "family"))),
        )

        decks.values.forEach { deck ->
            deck.movieRows.forEach { row ->
                val ids = row.picks.map { it.item.curioKey() }
                assertEquals(ids.size, ids.toSet().size)
            }
        }
    }

    @Test
    fun `titles are shared across moods only once the pool runs short`() {
        // Enough comedies that the fourteen moods which take comedy each get fifteen titles of their own.
        val pool = candidates(300, listOf("Comedy"))
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        val keys = decks.values.flatMap { deck -> deck.movieRows.flatMap { row -> row.picks.map { it.item.curioKey() } } }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `a mood shelf holds at most fifteen films`() {
        // Eight moods share the pool in turns, so it needs at least 15 titles per mood to fill every shelf.
        val pool = candidates(200, listOf("Comedy"))
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        decks.values.forEach { deck ->
            deck.movieRows.forEach { row -> assertTrue(row.picks.size <= CURIO_SHELF_SIZE) }
        }
        assertEquals(CURIO_SHELF_SIZE, decks.getValue(CurioMood.ForYou).movieRows.single().picks.size)
    }

    @Test
    fun `a sci-fi comedy is neither feel-good nor cozy`() {
        val pool = listOf(
            CurioCandidate(item("idiocracy", "Idiocracy", listOf("Comedy", "Science Fiction"), 6.4f), CurioKind.Movie),
            CurioCandidate(item("plain", "Plain Comedy", listOf("Comedy"), 7f), CurioKind.Movie),
        )
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        listOf(CurioMood.FeelGood, CurioMood.Cozy).forEach { mood ->
            val ids = decks.getValue(mood).movieRows.flatMap { row -> row.picks.map { it.item.id } }
            assertFalse("$mood kept Idiocracy", "idiocracy" in ids)
        }
    }

    @Test
    fun `a badly rated comedy is not feel-good`() {
        val taste = CurioTaste(name = "Seed", seeds = listOf(seed("Seed", setOf("comedy"))), genres = setOf("comedy"))
        val picks = pickForTaste(
            listOf(CurioCandidate(item("poor", "Poor Comedy", listOf("Comedy"), 5.2f), CurioKind.Movie)),
            taste,
            mood = CurioMood.FeelGood,
        )
        assertTrue(picks.isEmpty())
    }

    @Test
    fun `a title with no rating is not turned away by the rating floor`() {
        val taste = CurioTaste(name = "Seed", seeds = listOf(seed("Seed", setOf("comedy"))), genres = setOf("comedy"))
        val picks = pickForTaste(
            listOf(CurioCandidate(item("unrated", "Unrated Comedy", listOf("Comedy"), rating = null), CurioKind.Movie)),
            taste,
            mood = CurioMood.FeelGood,
        )
        assertEquals(listOf("unrated"), picks.map { it.item.id })
    }

    @Test
    fun `when two moods want the same title it goes to whichever reaches it first`() {
        val shared = CurioPick(item("x", "Shared"), CurioReason.Popular)
        val onlyA = CurioPick(item("y", "Only A"), CurioReason.Popular)
        val onlyB = CurioPick(item("w", "Only B"), CurioReason.Popular)
        val shelves = allocateCurioShelves(
            ranked = linkedMapOf(
                CurioMood.ForYou to listOf(shared, onlyA),
                CurioMood.FeelGood to listOf(shared, onlyB),
            ),
            shelfSize = 2,
        )

        assertEquals(listOf("x", "y"), shelves.getValue(CurioMood.ForYou).map { it.item.id })
        // FeelGood is one title short after the turns, so it tops up from its own ranking, repeating "x".
        assertEquals(listOf("w", "x"), shelves.getValue(CurioMood.FeelGood).map { it.item.id })
    }

    @Test
    fun `a shelf fills to fifteen even when no title matches its mood`() {
        // Only comedies in the pool, and a horror-mood shelf: nothing is horror, but the taste still fits.
        val pool = candidates(40, listOf("Comedy"))
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        assertEquals(CURIO_SHELF_SIZE, decks.getValue(CurioMood.Scary).movieRows.single().picks.size)
    }

    @Test
    fun `a taste with no matching genre still fills a shelf`() {
        // The seed is comedy and the pool is all documentaries, so no title shares the taste's genres.
        val pool = (1..20).map { n ->
            CurioCandidate(item("doc$n", "Doc $n", listOf("Documentary")), CurioKind.Movie)
        }
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        assertEquals(CURIO_SHELF_SIZE, decks.getValue(CurioMood.ForYou).movieRows.single().picks.size)
    }

    @Test
    fun `family stays family even when it has to fill from weaker matches`() {
        val pool = candidates(20, listOf("Comedy")) + listOf(
            CurioCandidate(item("cartoon", "A Cartoon", listOf("Animation"), 7f), CurioKind.Movie),
        )
        val decks = buildCurioMoodDecks(candidates = pool, seeds = listOf(seed("Seed", setOf("comedy"))))

        val family = decks.getValue(CurioMood.Family).movieRows.flatMap { row -> row.picks.map { it.item.id } }
        assertEquals(listOf("cartoon"), family)
    }

    @Test
    fun `the same taste reorders near-equal titles between visits`() {
        val taste = CurioTaste(name = "Seed", seeds = listOf(seed("Seed", setOf("comedy"))), genres = setOf("comedy"))
        val pool = candidates(40, listOf("Comedy"))

        val first = pickForTaste(pool, taste, rotationSeed = 1).map { it.item.id }
        val second = pickForTaste(pool, taste, rotationSeed = 2).map { it.item.id }

        assertTrue(first != second)
    }

    @Test
    fun `more watched episodes weigh a show more, with a ceiling`() {
        assertEquals(1.0, CurioSeeds.episodeDepthWeight(0), 0.0001)
        assertTrue(CurioSeeds.episodeDepthWeight(1) < CurioSeeds.episodeDepthWeight(3))
        assertTrue(CurioSeeds.episodeDepthWeight(3) < CurioSeeds.episodeDepthWeight(12))
        assertEquals(CurioSeeds.episodeDepthWeight(12), CurioSeeds.episodeDepthWeight(60), 0.0001)
    }

    @Test
    fun `family keeps animated and comedic films and turns away grown-up ones`() {
        val taste = CurioTaste(
            name = "Seed",
            seeds = listOf(seed("Seed", setOf("comedy", "animation"))),
            genres = setOf("comedy", "animation", "action & adventure", "drama", "horror", "sci-fi & fantasy"),
        )
        val pool = listOf(
            CurioCandidate(item("arthur", "Arthur Christmas", listOf("Comedy", "Animation"), 7f), CurioKind.Movie),
            CurioCandidate(item("oldman", "The Old Man", listOf("Action & Adventure"), 7.5f), CurioKind.Movie),
            CurioCandidate(item("edgerunners", "Edgerunners", listOf("Animation", "Sci-Fi & Fantasy", "Action & Adventure"), 8f), CurioKind.Movie),
            CurioCandidate(item("bay", "The Bay", listOf("Horror"), 6.2f), CurioKind.Movie),
            // A comedy with no family genre and no rating is not a family pick, even though it is a comedy.
            CurioCandidate(item("ithe", "This Is the End", listOf("Comedy"), 6.6f), CurioKind.Movie),
        )
        val picks = pickForTaste(pool, taste, mood = CurioMood.Family).map { it.item.id }

        assertEquals(listOf("arthur"), picks)
    }

    @Test
    fun `an animated crime comedy is not a thriller`() {
        val taste = CurioTaste(
            name = "Seed",
            seeds = listOf(seed("Seed", setOf("thriller", "animation", "crime"))),
            genres = setOf("thriller", "crime", "animation", "comedy"),
        )
        val pool = listOf(
            CurioCandidate(item("badguys", "The Bad Guys 2", listOf("Animation", "Comedy", "Crime"), 7f), CurioKind.Movie),
            CurioCandidate(item("realthriller", "A Real Thriller", listOf("Thriller", "Crime"), 7f), CurioKind.Movie),
        )
        val picks = pickForTaste(pool, taste, mood = CurioMood.Thriller).map { it.item.id }

        assertEquals(listOf("realthriller"), picks)
    }
}
