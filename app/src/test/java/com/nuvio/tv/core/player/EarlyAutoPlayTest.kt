package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridStreamResolution
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EarlyAutoPlayTest {
    private val best = PlayerSettings(streamAutoPlayMode = StreamAutoPlayMode.QUALITY_RANK)
    private val first = PlayerSettings(streamAutoPlayMode = StreamAutoPlayMode.FIRST_STREAM)
    private val order = listOf("One", "Two")
    private val sharp = "Movie.2024.2160p.WEB-DL.DDP5.1.HEVC-FLUX.mkv"

    @Test
    fun aReadySharpSourceIsEnoughForBestQuality() {
        assertTrue(EarlyAutoPlay.goodEnough(listOf(group("Two", "[RD+] Two", sharp)), order, best))
        assertTrue(EarlyAutoPlay.goodEnough(listOf(group("Two", "[TB\u26A1] Two", sharp)), order, best))
        assertTrue(EarlyAutoPlay.goodEnough(listOf(group("Two", "[TB\uD83C\uDF29\uFE0F] Two", sharp)), order, best))
    }

    @Test
    fun aSourceThatIsNotReadyOrSaysNothingWaits() {
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("Two", "[RD download] Two", sharp)), order, best))
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("Two", "[RD\u2B07\uFE0F] Two", sharp)), order, best))
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("Two", "[TB\u2601\uFE0F] Two", sharp)), order, best))
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("Two", "Two", sharp)), order, best))
    }

    @Test
    fun aPoorPictureWaitsForABetterOne() {
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("One", "[RD+] One", "Movie.2024.720p.WEB-DL.x264-NTb.mkv")), order, best))
        assertFalse(EarlyAutoPlay.goodEnough(listOf(group("One", "[RD+] One", "Movie.2024.2160p.CAM.x264.mkv")), order, best))
    }

    @Test
    fun rulesThatLeaveOutFourKMakeALowerPictureTheBest() {
        val rules = QualityRules.DEFAULT
        assertEquals(2160, EarlyAutoPlay.sharpestAllowed(rules, 2160))
        assertEquals(1080, EarlyAutoPlay.sharpestAllowed(rules, 1080))
        val no4k = rules.copy(excludedResolutions = listOf(DebridStreamResolution.P2160, DebridStreamResolution.P1440))
        assertEquals(1080, EarlyAutoPlay.sharpestAllowed(no4k, 2160))
        assertEquals(720, EarlyAutoPlay.sharpestAllowed(rules.copy(requiredResolutions = listOf(DebridStreamResolution.P720)), 2160))
    }

    @Test
    fun firstLinkWaitsForTheSourcesBeforeIt() {
        val two = group("Two", "Two", sharp)
        assertFalse(EarlyAutoPlay.goodEnough(listOf(two), order, first))
        assertTrue(EarlyAutoPlay.goodEnough(listOf(group("One", "One", sharp), two), order, first))
        assertFalse(EarlyAutoPlay.goodEnough(listOf(two), order, PlayerSettings(streamAutoPlayMode = StreamAutoPlayMode.MANUAL)))
    }

    @Test
    fun itStopsWaitingAfterTheHeadStart() = runTest {
        var found: List<AddonStreams>? = null
        launch { delay(1_000); found = listOf(group("One", "[RD+] One", sharp)) }
        EarlyAutoPlay.awaitGoodSource(10_000, best, { order }) { found }
        assertTrue("waited $currentTime ms", currentTime in 2_400L..2_900L)
    }

    @Test
    fun withoutAGoodSourceItWaitsTheWholeTime() = runTest {
        EarlyAutoPlay.awaitGoodSource(10_000, best, { order }) { listOf(group("One", "One", "Movie.2024.720p.WEB-DL.mkv")) }
        assertEquals(10_000L, currentTime)
    }

    private fun group(addon: String, name: String, file: String) = AddonStreams(
        addonName = addon, addonLogo = null,
        streams = listOf(Stream(name = name, title = file, description = null, url = "https://$addon/$file", ytId = null, infoHash = null,
            fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null))
    )
}
