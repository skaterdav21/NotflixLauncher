package com.nuvio.tv.core.discover

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.discover.ask.AskCandidate
import com.nuvio.tv.core.discover.ask.AskService
import com.nuvio.tv.core.discover.ask.buildMoodPrompt
import com.nuvio.tv.core.discover.ask.parseMoodKeep
import com.nuvio.tv.domain.model.DiscoverPick
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverMoodAiTest {
    private val week = 7L * 24 * 60 * 60 * 1000
    private val now = week * 100

    private fun pick(id: Int) = DiscoverPick(tmdbId = id, tv = false, name = "Title $id")

    @Test
    fun `the prompt carries only the mood and numbered titles`() {
        val prompt = buildMoodPrompt("Scary: actually frightening horror", listOf(AskCandidate("movie:1", "Alien", 1979, false), AskCandidate("tv:2", "FROM", 2022, true)))
        assertTrue(prompt.user.contains("Scary"))
        assertTrue(prompt.user.contains("1. Alien (1979) - movie"))
        assertTrue(prompt.user.contains("2. FROM (2022) - series"))
        assertFalse(prompt.user.contains("liked"))
    }

    @Test
    fun `an answer keeps only numbers on the list`() {
        assertEquals(setOf(1, 3), parseMoodKeep("""{"rowName":"1, 3, 9, x","includeSeen":false,"titles":[]}""", 4))
        assertNull(parseMoodKeep("""{"rowName":"none","includeSeen":false,"titles":[]}""", 4))
        assertNull(parseMoodKeep("not json", 4))
    }

    @Test
    fun `an answer that keeps almost nothing changes nothing`() {
        val listed = (1..20).map { "movie:$it" }
        assertNull(discoverMoodRejected(listed, null))
        assertNull(discoverMoodRejected(listed, emptySet()))
        assertNull(discoverMoodRejected(listed, setOf("movie:1", "movie:2")))
        assertEquals(15, discoverMoodRejected(listed, listed.take(5).toSet())?.size)
    }

    @Test
    fun `moods are due weekly and a clock moved back counts as due`() {
        assertTrue(discoverMoodDue(null, now))
        assertFalse(discoverMoodDue(DiscoverMoodAiEntry(now - 1000), now))
        assertTrue(discoverMoodDue(DiscoverMoodAiEntry(now - week), now))
        assertTrue(discoverMoodDue(DiscoverMoodAiEntry(now + 1000), now))
    }

    @Test
    fun `only general moods and plain documentary have a verdict`() {
        assertEquals("sc", DiscoverAnswers(mood = DiscoverMood.SCARY).discoverMoodAiKey())
        assertEquals("doc", DiscoverAnswers(watch = DiscoverWatch.DOCUMENTARY).discoverMoodAiKey())
        assertNull(DiscoverAnswers(watch = DiscoverWatch.DOCUMENTARY, mood = DiscoverMood.NATURE).discoverMoodAiKey())
        assertNull(DiscoverAnswers(watch = DiscoverWatch.ANIME, mood = DiscoverMood.ISEKAI).discoverMoodAiKey())
        assertNull(DiscoverAnswers().discoverMoodAiKey())
    }

    @Test
    fun `rejected titles leave and unjudged titles stay`() {
        val list = listOf(pick(1), pick(2), pick(3))
        assertEquals(list, list.discoverWithoutRejected(emptySet()))
        assertEquals(listOf(pick(1), pick(3)), list.discoverWithoutRejected(setOf(pick(2).key, "movie:99")))
    }

    private class Parts(
        val store: DiscoverMoodAiStore,
        val finder: DiscoverPicksFinder,
        val service: AskService,
        val mixes: DiscoverReadyMixBuilder,
        val check: DiscoverMoodCheck
    )

    private fun parts(on: Boolean = true, moods: Map<String, DiscoverMoodAiEntry> = emptyMap()): Parts {
        val store = mockk<DiscoverMoodAiStore>(relaxed = true)
        every { store.isOn() } returns on
        every { store.read(any()) } returns DiscoverMoodAiState(moods)
        val finder = mockk<DiscoverPicksFinder>()
        coEvery { finder.fetchUnchecked(any(), any()) } returns (1..8).map { pick(it) }
        val service = mockk<AskService>()
        val mixes = mockk<DiscoverReadyMixBuilder>()
        coEvery { mixes.moodCandidates(any(), any()) } returns (1..8).map { DiscoverPick(tmdbId = 100 + it, tv = true, name = "Show $it") }
        val profiles = mockk<ProfileManager> { every { activeProfileId } returns MutableStateFlow(2) }
        return Parts(store, finder, service, mixes, DiscoverMoodCheck(store, dagger.Lazy { finder }, dagger.Lazy { service }, profiles, dagger.Lazy { mixes }).apply { pauseMs = 1 })
    }

    private val everyMood = DiscoverMood.entries.filter { it.sliceId != null }.map { it.code } + "doc" +
        DiscoverMixFeel.entries.mapNotNull { it.discoverMoodAiKey() }

    @Test
    fun `every mix mood has its own verdict, apart from the picks mood`() {
        assertNull(DiscoverMixFeel.ANY.discoverMoodAiKey())
        assertEquals("mix_g", DiscoverMixFeel.FEEL_GOOD.discoverMoodAiKey())
        assertEquals(DiscoverMixFeel.entries.size - 1, DiscoverMixFeel.entries.mapNotNull { it.discoverMoodAiKey() }.distinct().size)
        assertFalse(DiscoverMixFeel.entries.mapNotNull { it.discoverMoodAiKey() }.any { it in DiscoverMood.entries.map { mood -> mood.code } })
    }

    @Test
    fun `a mix keeps every show when the verdict would leave too few`() {
        val shows = (1..10).map { DiscoverPick(tmdbId = it, tv = true, name = "Show $it") }
        assertEquals(shows.drop(2), discoverMixWithoutRejected(shows, setOf("tv:1", "tv:2")))
        assertEquals(shows, discoverMixWithoutRejected(shows, (1..3).map { "tv:$it" }.toSet()))
        val few = shows.take(5)
        assertEquals(few, discoverMixWithoutRejected(few, emptySet()))
    }

    @Test
    fun `a mix mood is checked against the shows its mix draws from`() = runBlocking {
        val p = parts(moods = (everyMood - "mix_m").associateWith { DiscoverMoodAiEntry(now - 1000) })
        val words = slot<String>()
        val listed = slot<List<AskCandidate>>()
        coEvery { p.service.checkMood(capture(words), capture(listed)) } returns (101..106).map { "tv:$it" }.toSet()
        val saved = slot<DiscoverMoodAiEntry>()
        every { p.store.save(2, "mix_m", capture(saved)) } returns Unit
        p.check.runIfDue(now)
        coVerify(exactly = 1) { p.mixes.moodCandidates(DiscoverMixFeel.MAGICAL, 80) }
        assertTrue(words.captured, words.captured.startsWith("Magical") && words.captured.contains("TV series"))
        assertEquals((1..8).map { "Show $it" }, listed.captured.map { it.title })
        assertEquals(listOf("tv:107", "tv:108"), saved.captured.rejected)
    }

    @Test
    fun `switch off or no key means no call`() = runBlocking {
        val p = parts(on = false)
        p.check.runIfDue(now)
        coVerify(exactly = 0) { p.service.checkMood(any(), any()) }
    }

    @Test
    fun `nothing is asked again inside the week`() = runBlocking {
        val p = parts(moods = everyMood.associateWith { DiscoverMoodAiEntry(now - 1000) })
        p.check.runIfDue(now)
        coVerify(exactly = 0) { p.service.checkMood(any(), any()) }
    }

    @Test
    fun `a verdict is saved for that profile and mood`() = runBlocking {
        val p = parts(moods = (everyMood - "sc").associateWith { DiscoverMoodAiEntry(now - 1000) })
        coEvery { p.service.checkMood(any(), any()) } returns (1..6).map { pick(it).key }.toSet()
        val saved = slot<DiscoverMoodAiEntry>()
        every { p.store.save(2, "sc", capture(saved)) } returns Unit
        p.check.runIfDue(now)
        assertEquals(now, saved.captured.checkedAt)
        assertEquals(listOf(pick(7).key, pick(8).key), saved.captured.rejected)
    }

    @Test
    fun `verdicts older than two weeks stop counting and a failed retry does not renew them`() {
        val fortnight = week * 2
        assertTrue(discoverMoodVerdictFresh(DiscoverMoodAiEntry(now - fortnight + 1000), now))
        assertFalse(discoverMoodVerdictFresh(DiscoverMoodAiEntry(now - fortnight), now))
        assertFalse(discoverMoodVerdictFresh(DiscoverMoodAiEntry(now - fortnight, triedAt = now), now))
        assertFalse(discoverMoodVerdictFresh(DiscoverMoodAiEntry(now + 1000), now))
    }

    private fun assertRetryNoted(p: Parts) {
        val saved = slot<DiscoverMoodAiEntry>()
        every { p.store.save(2, "fg", capture(saved)) } returns Unit
        runBlocking { p.check.runIfDue(now) }
        assertEquals(now, saved.captured.triedAt)
        assertEquals(now - week, saved.captured.checkedAt)
        assertFalse(discoverMoodDue(saved.captured, now + 1000))
        verify(exactly = 3) { p.store.save(any(), any(), any()) }
    }

    @Test
    fun `laugh out loud leaves out animation unless family, anime or the taste says otherwise`() {
        fun pool(animated: Int) = com.nuvio.tv.domain.model.DiscoverPool(
            picked = (1..10).map { DiscoverPick(tmdbId = it, tv = false, name = "T", genres = if (it <= animated) listOf(16) else listOf(35)) }
        )
        val laugh = DiscoverAnswers(mood = DiscoverMood.LAUGH)
        assertTrue(laugh.discoverLaughLeavesOutAnimation(null))
        assertTrue(laugh.discoverLaughLeavesOutAnimation(pool(1)))
        assertFalse(laugh.discoverLaughLeavesOutAnimation(pool(2)))
        assertFalse(laugh.copy(family = true).discoverLaughLeavesOutAnimation(null))
        assertFalse(laugh.copy(watch = DiscoverWatch.ANIME).discoverLaughLeavesOutAnimation(null))
        assertFalse(DiscoverAnswers(mood = DiscoverMood.ACTION).discoverLaughLeavesOutAnimation(null))
    }

    @Test
    fun `a failed mood does not stop the next one`() = runBlocking {
        val p = parts(moods = (everyMood - "fg" - "la").associateWith { DiscoverMoodAiEntry(now - 1000) })
        coEvery { p.service.checkMood(any(), any()) } returnsMany listOf(null, (1..6).map { pick(it).key }.toSet())
        val saved = slot<DiscoverMoodAiEntry>()
        every { p.store.save(2, "la", capture(saved)) } returns Unit
        p.check.runIfDue(now)
        assertEquals(now, saved.captured.checkedAt)
        assertEquals(listOf(pick(7).key, pick(8).key), saved.captured.rejected)
    }

    @Test
    fun `an empty list notes the try and asks no AI`() {
        val p = parts(moods = mapOf("fg" to DiscoverMoodAiEntry(now - week)))
        coEvery { p.finder.fetchUnchecked(any(), any()) } returns emptyList()
        assertRetryNoted(p)
        coVerify(exactly = 0) { p.service.checkMood(any(), any()) }
    }

    @Test
    fun `an exception notes the try`() {
        val p = parts(moods = mapOf("fg" to DiscoverMoodAiEntry(now - week)))
        coEvery { p.service.checkMood(any(), any()) } throws IllegalStateException("bad")
        assertRetryNoted(p)
    }

    @Test
    fun `a failed call keeps the last verdict, retries in a day and three failures end the round`() = runBlocking {
        val old = listOf(pick(9).key)
        val p = parts(moods = mapOf("fg" to DiscoverMoodAiEntry(now - week, old)))
        coEvery { p.service.checkMood(any(), any()) } returns null
        val saved = slot<DiscoverMoodAiEntry>()
        every { p.store.save(2, "fg", capture(saved)) } returns Unit
        p.check.runIfDue(now)
        assertEquals(old, saved.captured.rejected)
        assertTrue(discoverMoodDue(saved.captured, now + 24L * 60 * 60 * 1000))
        assertFalse(discoverMoodDue(saved.captured, now + 1000))
        coVerify(exactly = 3) { p.service.checkMood(any(), any()) }
        verify(exactly = 3) { p.store.save(any(), any(), any()) }
    }
}
