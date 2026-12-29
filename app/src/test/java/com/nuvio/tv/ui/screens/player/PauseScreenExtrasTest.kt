package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.TraktCommentReview
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseScreenExtrasTest {

    private fun review(id: Long, text: String, spoiler: Boolean = false, inline: Boolean = false) =
        TraktCommentReview(id = id, authorDisplayName = "A", comment = text, spoiler = spoiler, containsInlineSpoilers = inline)

    @Test
    fun `spoilers and one-word reviews are left out`() {
        val shown = pauseReviews(
            listOf(
                review(1, "He was dead the whole time, what a twist", spoiler = true),
                review(2, "The ending where she leaves is great", inline = true),
                review(3, "Great!"),
                review(4, "Tense from the first\n\nminute to the last")
            )
        )

        assertEquals(listOf(4L), shown.map { it.id })
        assertEquals("Tense from the first minute to the last", shown.single().comment)
    }

    @Test
    fun `at most eight reviews, most liked order kept`() {
        val shown = pauseReviews((1L..20L).map { review(it, "A review that is long enough to show") })

        assertEquals((1L..8L).toList(), shown.map { it.id })
    }

    @Test
    fun `actors come before crew, and a director who acts counts as an actor`() {
        val ordered = pauseCastOrder(
            listOf(
                MetaCastMember(name = "Crew", character = "Director / Writer"),
                MetaCastMember(name = "Both", character = "Director / Angela"),
                MetaCastMember(name = "Actor", character = "Joe"),
                MetaCastMember(name = "Unknown role")
            )
        )

        assertEquals(listOf("Both", "Actor", "Unknown role", "Crew"), ordered.map { it.name })
    }
}
