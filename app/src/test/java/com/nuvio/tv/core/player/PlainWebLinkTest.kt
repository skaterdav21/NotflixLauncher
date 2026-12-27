package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlainWebLinkTest {
    private var now = 5_000L

    @Before fun clock() { SourceHealth.clear(); SourceHealth.now = { now } }
    @After fun forget() { SourceHealth.clear(); SourceHealth.now = { android.os.SystemClock.elapsedRealtime() } }

    @Test
    fun aVideoOnAWebsiteIsPlain() {
        assertTrue(PlainWebLink.isOne(link("Films", "1080p", "https://cdn.example/films/a.mkv")))
        assertTrue(PlainWebLink.isOne(link("Films", "[HD] 1080p", "http://cdn.example/a.mp4")))
    }

    @Test
    fun anythingFromADebridServiceIsNot() {
        assertFalse(PlainWebLink.isOne(link("Films", "[RD+] 1080p", "https://a.example/x")))
        assertFalse(PlainWebLink.isOne(link("Films", "[TB download] 1080p", "https://a.example/x")))
        assertFalse(PlainWebLink.isOne(link("Films", "1080p", "https://a.example/resolve/realdebrid/x")))
        assertFalse(PlainWebLink.isOne(link("Comet", "1080p", "https://a.example/x")))
        assertFalse(PlainWebLink.isOne(link("Films", "1080p", "https://a.example/" + "0a".repeat(20) + "/1")))
        assertFalse(PlainWebLink.isOne(link("Films", "1080p", "https://a.example/x").copy(infoHash = "0a".repeat(20))))
    }

    @Test
    fun somethingElseThanAWebLinkIsNot() {
        assertFalse(PlainWebLink.isOne(link("Films", "1080p", "magnet:?xt=urn:btih:" + "0a".repeat(20))))
        assertFalse(PlainWebLink.isOne(link("Films", "1080p", "file:///a.mkv")))
    }

    @Test
    fun aRestingSourceMakesWayUntilItIsRested() {
        val first = link("One", "2160p", "https://one.example/a.2160p.mkv")
        val second = link("Two", "1080p", "https://two.example/a.1080p.mkv")
        assertEquals(first, pick(first, second))
        SourceHealth.rest(first)
        assertEquals(second, pick(first, second))
        assertEquals("the only one still plays", first, pick(first))
        now += SourceHealth.REST_MS + 1
        assertEquals(first, pick(first, second))
    }

    @Test
    fun onlyClearAnswersCountAsDead() {
        listOf(404, 410, 500, 503).forEach { assertTrue("$it", SourceHealth.isDeadAnswer(it)) }
        listOf(200, 206, 302, 403, 416, 429).forEach { assertFalse("$it", SourceHealth.isDeadAnswer(it)) }
    }

    private fun pick(vararg streams: Stream) = PlayerSettings().let {
        StreamAutoPlaySelector.selectAutoPlayStream(
            streams = streams.toList(), mode = StreamAutoPlayMode.FIRST_STREAM, regexPattern = "", source = it.streamAutoPlaySource,
            installedAddonNames = setOf("One", "Two"), selectedAddons = emptySet(), selectedPlugins = emptySet()
        )
    }

    private fun link(addon: String, name: String, url: String) = Stream(
        name = name, title = null, description = null, url = url, ytId = null, infoHash = null, fileIdx = null,
        externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )
}
