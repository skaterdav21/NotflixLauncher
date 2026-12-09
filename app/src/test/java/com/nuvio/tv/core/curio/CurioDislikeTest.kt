package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a "not for me" is allowed to do.
 *
 * The rule that matters: rejecting a few films of a kind must reorder, never exclude. Some
 * superhero films are good and some are not, so three rejections cannot decide the fourth.
 */
class CurioDislikeTest {

    private fun item(
        id: String,
        name: String,
        genres: List<String> = listOf("superhero"),
        rating: Float? = 7.0f,
    ) = MetaPreview(
        id = id,
        type = ContentType.MOVIE,
        name = name,
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = rating,
        genres = genres,
    )

    private fun seed(genres: Set<String> = setOf("superhero")) = CurioSeed(
        id = "watched",
        name = "Watched",
        kind = CurioKind.Movie,
        genres = genres,
        weight = 1.0,
        recency = 0,
    )

    private fun taste(genres: Set<String> = setOf("superhero")) =
        buildCurioTastes(listOf(seed(genres))).first()

    @Test
    fun `a rejected title's genres are counted`() {
        val counts = CurioReactions().dislikedGenres(
            listOf(
                listOf("superhero", "action"),
                listOf("superhero", "adventure"),
                listOf("Horror"),
            )
        )

        assertEquals(2, counts["superhero"])
        assertEquals(1, counts["action"])
        assertEquals("genres are compared lowercased", 1, counts["horror"])
    }

    @Test
    fun `three rejections still leave the fourth film in the row`() {
        // Exactly the case: three superhero films turned down, a fourth offered.
        val disliked = CurioReactions().dislikedGenres(
            listOf(
                listOf("superhero"),
                listOf("superhero"),
                listOf("superhero"),
            )
        )
        val candidates = listOf(
            CurioCandidate(item("s4", "The Good One", rating = 8.5f), CurioKind.Movie),
            CurioCandidate(item("s5", "Another", rating = 8.4f), CurioKind.Movie),
            CurioCandidate(item("s6", "A third", rating = 8.3f), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste(), dislikedGenres = disliked)

        assertEquals("nothing may be excluded by rejection alone", 3, picks.size)
    }

    @Test
    fun `a rejection lowers a title but a strong match still wins`() {
        val disliked = mapOf("superhero" to 3)
        val candidates = listOf(
            // Held back, but shares the taste strongly.
            CurioCandidate(item("a", "Same genre", genres = listOf("superhero"), rating = 9.0f), CurioKind.Movie),
            // Not held back, but shares nothing with the taste, so it is not in this row at all.
            CurioCandidate(item("b", "Other", genres = listOf("western")), CurioKind.Movie),
        )

        val picks = pickForTaste(candidates, taste(), dislikedGenres = disliked)

        assertEquals(listOf("a"), picks.map { it.item.id })
    }

    @Test
    fun `the penalty is capped so a whole genre cannot be buried`() {
        val reactions = CurioReactions()
        val many = mapOf("superhero" to 50)

        val capped = reactions.dislikePenalty(listOf("superhero"), many)

        assertTrue("a capped lean, not a veto", capped >= -1.0)
    }

    @Test
    fun `a liked title outranks the dislike lean`() {
        val disliked = mapOf("superhero" to 4)
        val candidates = listOf(
            CurioCandidate(item("a", "Rejected genre, not liked", rating = 8.0f), CurioKind.Movie),
            CurioCandidate(item("b", "Rejected genre, liked", rating = 8.0f), CurioKind.Movie),
        )

        val picks = pickForTaste(
            candidates,
            taste(),
            reactions = CurioReactions(liked = setOf("movie:b")),
            dislikedGenres = disliked,
        )

        assertEquals("saying you like one must beat the lean against its genre", "b", picks.first().item.id)
    }

    @Test
    fun `no rejections means no penalty at all`() {
        assertEquals(0.0, CurioReactions().dislikePenalty(listOf("superhero"), emptyMap()), 0.0)
    }
}
