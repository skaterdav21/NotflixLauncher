package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LinkSweepTest {
    private val asked = ArrayList<Stream>()

    @Before fun clean() = SourceHealth.clear()
    @After fun forget() = SourceHealth.clear()

    private fun link(addon: String, n: Int, quality: String = "1080p") = Stream(
        name = "$addon $n", title = "Film.$quality.WEB-DL.mkv", description = null, url = "https://$addon.example/$n.mkv", ytId = null,
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )

    private suspend fun sweep(streams: List<Stream>, now: () -> Long = { 0L }, dead: (Stream) -> Boolean) =
        LinkSweep.firstAlive(streams, now) { asked += it; dead(it) }

    @Test
    fun manyDeadMirrorsDoNotStopIt() = runTest {
        val dead = (1..60).map { link("Mirrors", it) }
        val good = link("Other", 1)
        assertEquals(good, sweep(dead + good) { it.addonName == "Mirrors" })
        assertTrue("the other add-on comes before the rest of the mirrors: ${asked.size}", asked.size <= 12)
        assertTrue(SourceHealth.isResting(dead.first()))
    }

    @Test
    fun theBestWorkingOneWins() = runTest {
        val all = (1..5).map { link("One", it) }
        assertEquals(all[2], sweep(all) { it.name in setOf("One 1", "One 2") })
    }

    @Test
    fun aSiteWithAWorkingLinkKeepsItsPlace() = runTest {
        val all = (1..20).map { link("One", it) }
        assertEquals(all[13], sweep(all) { it.name != "One 14" })
    }

    @Test
    fun nothingWorks() = runTest {
        assertNull(sweep((1..200).map { link("One", it) }) { true })
        assertTrue(asked.size <= LinkSweep.MAX_LINKS)
        var time = 0L
        asked.clear()
        assertNull(sweep((1..200).map { link("Two", it) }, { time += 10_000; time }) { true })
        assertTrue("stops when it takes too long: ${asked.size}", asked.size <= 18)
    }

    @Test
    fun theOrderIsTheOneAutomaticSelectionPicksIn() {
        val low = link("One", 1, "720p")
        val high = link("Two", 1)
        val names = setOf("One", "Two")
        val best = PlayerSettings(streamAutoPlayMode = StreamAutoPlayMode.QUALITY_RANK)
        assertEquals(listOf(high, low), LinkSweep.pickOrder(listOf(low, high), best, names))
        assertEquals(listOf(high, low), LinkSweep.pickOrder(listOf(low, high), best.copy(streamAutoPlayMode = StreamAutoPlayMode.MANUAL), names))
        assertEquals(listOf(low, high), LinkSweep.pickOrder(listOf(low, high), best.copy(streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM), names))
        assertEquals(listOf(high), LinkSweep.pickOrder(listOf(low, high), best.copy(streamAutoPlaySelectedAddons = setOf("Two")), names))
        SourceHealth.rest(high)
        assertEquals(listOf(low), LinkSweep.pickOrder(listOf(low, high), best, names))
    }
}
