package com.nuvio.tv.core.match

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotflixMatchRoomTest {
    private var clock = 0L
    private fun deck(n: Int) = (0 until n).map { MatchCard("tmdb:$it", "movie", "T$it", null, null, null, null) }
    private fun room(n: Int = 4) = NotflixMatchRoom("TOKEN", deck(n), now = { clock })

    @Test
    fun `unanimous like is a match, first in deck order`() {
        val r = room()
        val a = r.join("Ana")!!
        val b = r.join("Bea")!!
        r.start()
        r.vote(a, 2, true); r.vote(a, 1, true)
        r.vote(b, 2, true)
        assertEquals(MatchPhase.MATCH, r.snapshot().phase)
        assertEquals(2, r.snapshot().matchIndex)
    }

    @Test
    fun `keep looking skips the dismissed match`() {
        val r = room()
        val a = r.join("Ana")!!
        val b = r.join("Bea")!!
        r.start()
        r.vote(a, 0, true); r.vote(b, 0, true)
        r.keepLooking()
        assertEquals(MatchPhase.VOTING, r.snapshot().phase)
        r.vote(a, 3, true); r.vote(b, 3, true)
        assertEquals(3, r.snapshot().matchIndex)
    }

    @Test
    fun `no agreement gives top three by likes`() {
        val r = room(4)
        val a = r.join("Ana")!!
        val b = r.join("Bea")!!
        r.start()
        listOf(true, false, true, false).forEachIndexed { i, v -> r.vote(a, i, v) }
        listOf(false, false, false, true).forEachIndexed { i, v -> r.vote(b, i, v) }
        val s = r.snapshot()
        assertEquals(MatchPhase.RESULTS, s.phase)
        assertEquals(listOf(0, 2, 3), s.results)
    }

    @Test
    fun `a member who left no longer blocks the match`() {
        val r = room()
        val a = r.join("Ana")!!
        r.join("Ghost")
        r.start()
        r.vote(a, 1, true)
        assertEquals(MatchPhase.VOTING, r.snapshot().phase)
        clock = 21_000
        r.touch(a)
        assertEquals(1, r.snapshot().matchIndex)
    }

    @Test
    fun `votes before start and out of range are ignored, names are cleaned`() {
        val r = room(2)
        val a = r.join("  <b>Ana</b>\n")!!
        r.vote(a, 0, true)
        assertEquals(MatchPhase.LOBBY, r.snapshot().phase)
        r.start()
        r.vote(a, 9, true)
        assertNull(r.snapshot().matchIndex)
        assertEquals("bAna/b", r.snapshot().members.single().name)
        assertEquals(0, r.nextIndexFor(a))
    }

    @Test
    fun `full room refuses joins`() {
        val r = NotflixMatchRoom("T", deck(1), maxMembers = 1, now = { clock })
        r.join("A")
        assertNull(r.join("B"))
    }
}
