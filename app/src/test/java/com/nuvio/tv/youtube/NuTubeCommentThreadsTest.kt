package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A phone's comments: replies under their comment, yours among them, and likes wherever a comment shows. */
class NuTubeCommentThreadsTest {
    private fun comment(id: String?, key: String? = id?.let { "key-$it" }, author: String = "@$id") =
        YtComment(author = author, text = "text $id", likes = "3", published = null, replyKey = key, replyCount = null, id = id)

    private val first = comment("A")
    private val second = comment("B")

    private fun places(lines: List<SheetLine>) = lines.map { if (it is SheetLine.Comment) it.row.place.name else "MORE" }

    @Test fun `closed comments stand by themselves`() {
        assertEquals(listOf("COMMENT", "COMMENT"), places(sheetLines(listOf(first, second), emptyMap())))
    }

    @Test fun `an open thread hangs under its comment and ends at More while there is more`() {
        val thread = YtThread(listOf(comment("A.1"), comment("A.2")), loading = false, nextKey = "next")
        assertEquals(listOf("ABOVE_REPLIES", "REPLY", "REPLY", "MORE", "COMMENT"), places(sheetLines(listOf(first, second), mapOf("key-A" to thread))))
        assertEquals(listOf("ABOVE_REPLIES", "REPLY", "LAST_REPLY", "COMMENT"), places(sheetLines(listOf(first, second), mapOf("key-A" to thread.copy(nextKey = null)))))
    }

    @Test fun `a thread that is still loading shows the wait, an empty one nothing`() {
        assertEquals(listOf("ABOVE_REPLIES", "MORE"), places(sheetLines(listOf(first), mapOf("key-A" to YtThread()))))
        assertEquals(listOf("COMMENT"), places(sheetLines(listOf(first), mapOf("key-A" to YtThread(loading = false)))))
    }

    @Test fun `every line has a name of its own, also two comments you just wrote`() {
        val lines = sheetLines(listOf(comment(null), comment(null), first, first), emptyMap())
        assertEquals(lines.size, lines.map { it.key }.toSet().size)
    }

    @Test fun `a reply to a reply goes in the same thread and says who it is for`() {
        assertEquals("A", threadId("A.1"))
        assertEquals("A", threadId("A"))
        assertEquals("", replyStart(first))
        assertEquals("@someone ", replyStart(comment("A.1", author = "@someone")))
        assertEquals("@someone ", replyStart(comment("A.1", author = "someone")))
    }

    @Test fun `your comment goes on top, your reply at the end of its thread`() {
        val state = YtPlayerState(comments = listOf(first, second), threads = mapOf("key-A" to YtThread(listOf(comment("A.1")), false)))
        val mine = comment(null)
        assertEquals(listOf(mine, first, second), state.withMine(mine, null).comments)
        assertEquals(mine, state.withMine(mine, "A").threads.getValue("key-A").replies.last())
        assertEquals(listOf(mine), state.withMine(mine, "B").threads.getValue("key-B").replies)
        assertEquals(state, state.withMine(mine, "gone"))
    }

    @Test fun `a like changes the comment in every list it is in`() {
        val state = YtPlayerState(comments = listOf(first), threads = mapOf("key-A" to YtThread(listOf(comment("A.1")), false)))
        assertTrue(state.changeComment("key-A.1") { it.withLikeFlipped() }.threads.getValue("key-A").replies.single().liked)
        assertTrue(state.changeComment("key-A") { it.withLikeFlipped() }.comments.single().liked)
        assertEquals(false, first.copy(disliked = true).withLikeFlipped().disliked)
    }
}
