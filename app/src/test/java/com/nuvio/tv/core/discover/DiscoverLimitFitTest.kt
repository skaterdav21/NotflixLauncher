package com.nuvio.tv.core.discover

import com.nuvio.tv.core.ratinglimit.RatingLimit
import com.nuvio.tv.core.ratinglimit.RatingLimitGate
import com.nuvio.tv.domain.model.DiscoverMix
import com.nuvio.tv.domain.model.DiscoverMixShow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverLimitFitTest {
    private val gate = mockk<RatingLimitGate>()
    private val limit = DiscoverLimit(gate, RatingLimit.entries.first())

    private fun gateAllows(allowed: (String) -> Boolean) {
        coEvery { gate.keepFitting(any(), any<List<Any>>(), any(), any()) } answers {
            @Suppress("UNCHECKED_CAST")
            val items = secondArg<List<Any>>()
            val idOf = arg<(Any) -> Pair<String, String>>(3)
            items.filter { allowed(idOf(it).first) }
        }
    }

    @Test
    fun `without a limit the list is untouched and nothing is looked up`() = runBlocking {
        val items = listOf("a", "b")
        assertSame(items, discoverKeepFitting(null, items) { it to "series" })
    }

    @Test
    fun `only titles that fit stay, in their order`() = runBlocking {
        gateAllows { it != "b" }
        assertEquals(listOf("a", "c"), discoverKeepFitting(limit, listOf("a", "b", "c")) { it to "series" })
    }

    @Test
    fun `a long list stops being checked once enough fit`() = runBlocking {
        gateAllows { true }
        val items = (1..60).map { "t$it" }
        val kept = discoverKeepFitting(limit, items, enough = 15) { it to "series" }
        assertEquals(items.take(20), kept)
        coVerify(exactly = 1) { gate.keepFitting(any(), any<List<Any>>(), any(), any()) }
    }

    @Test
    fun `a mix keeps only the shows that fit`() = runBlocking {
        gateAllows { it == "tt1" }
        val mix = DiscoverMix("m", "Mix", listOf(DiscoverMixShow("tt1", "One"), DiscoverMixShow("tt2", "Two")))
        assertEquals(listOf("tt1"), mix.fittingLimit(limit).shows.map { it.id })
        assertSame(mix, mix.fittingLimit(null))
    }

    @Test
    fun `the family check passes on that a title with no US rating may stay`() = runBlocking {
        coEvery { gate.keepFitting(any(), any<List<Any>>(), true, any()) } answers { secondArg() }
        val family = DiscoverLimit(gate, RatingLimit.PG, keepUnknown = true)
        assertEquals(listOf("a"), discoverKeepFitting(family, listOf("a")) { it to "series" })
        coVerify { gate.keepFitting(RatingLimit.PG, any<List<Any>>(), true, any()) }
    }

    private fun gateRanks(ranks: Map<String, Int?>) {
        coEvery { gate.keepFitting(any(), any<List<Any>>(), any(), any()) } answers {
            val rule = firstArg<RatingLimit>()
            val keepUnknown = thirdArg<Boolean>()
            val idOf = arg<(Any) -> Pair<String, String>>(3)
            secondArg<List<Any>>().filter { item ->
                val rank = ranks[idOf(item).first]
                if (rank == null) keepUnknown else rule.allows(rank)
            }
        }
    }

    @Test
    fun `a family mix with no limit leaves out shows rated above TV-PG and keeps unrated ones`() = runBlocking {
        gateRanks(mapOf("pg" to 2, "teen" to 3))
        val check = discoverFamilyLimit(null, gate)
        assertEquals(listOf("pg", "none"), discoverKeepFitting(check, listOf("pg", "teen", "none")) { it to "series" })
    }

    @Test
    fun `a strict limit on a family mix is the only check, unrated shows stay out`() {
        val young = DiscoverLimit(gate, RatingLimit.YOUNG)
        assertSame(young, discoverFamilyLimit(young, gate))
        val teen = discoverFamilyLimit(DiscoverLimit(gate, RatingLimit.TEEN), gate)!!
        assertEquals(RatingLimit.PG, teen.limit)
        assertFalse(teen.keepUnknown)
        assertNull(discoverFamilyLimit(null, null))
    }

    @Test
    fun `a kids family mix scans the whole list in one pass until enough fit both rules`() = runBlocking {
        val items = (1..60).map { "t$it" }
        gateRanks(items.associateWith { if (it.removePrefix("t").toInt() > 40) 1 else 2 })
        val check = discoverFamilyLimit(DiscoverLimit(gate, RatingLimit.YOUNG), gate)
        val kept = discoverKeepFitting(check, items, enough = 17) { it to "series" }
        assertEquals(items.drop(40), kept)
    }

    @Test
    fun `a title whose rating could not be found is left out`() {
        RatingLimit.entries.forEach { assertFalse(it.name, it.allows(null)) }
    }

    @Test
    fun `family mixes leave out the moods the Moods tab leaves out on Family night`() {
        assertEquals(setOf(DiscoverMixFeel.EDGE, DiscoverMixFeel.WEIRD, DiscoverMixFeel.DARK), DISCOVER_NOT_FAMILY_FEELS)
    }

    @Test
    fun `a Family night mood row leaves out a show rated PG here but TV-14 in the US`() = runBlocking {
        every { gate.activeLimit() } returns null
        gateRanks(mapOf("dragon-maid" to 3, "bluey" to 0))
        val family = discoverRowLimit(gate, family = true)
        assertEquals(listOf("bluey", "unrated"), discoverKeepFitting(family, listOf("dragon-maid", "bluey", "unrated")) { it to "series" })
        assertNull(discoverRowLimit(gate, family = false))
        assertNull(discoverRowLimit(null, family = true))
    }

    @Test
    fun `a mood row on a limited profile keeps the limit, and Family night tightens a teen limit to PG`() = runBlocking {
        every { gate.activeLimit() } returns RatingLimit.TEEN
        assertEquals(RatingLimit.TEEN, discoverRowLimit(gate, family = false)!!.limit)
        val family = discoverRowLimit(gate, family = true)!!
        assertEquals(RatingLimit.PG, family.limit)
        assertFalse(family.keepUnknown)
    }

    @Test
    fun `Family night rows are known by their slice id`() {
        assertTrue(DiscoverSlices.isFamily("family_night"))
        assertTrue(DiscoverSlices.isFamily(DiscoverAnswers(mood = DiscoverMood.entries.first(), family = true).encode()))
        assertFalse(DiscoverSlices.isFamily(DiscoverAnswers(mood = DiscoverMood.entries.first()).encode()))
        assertFalse(DiscoverSlices.isFamily("theme_spy"))
    }
}
