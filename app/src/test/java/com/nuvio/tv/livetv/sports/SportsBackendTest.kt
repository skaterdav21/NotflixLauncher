package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class SportsBackendTest {
    private var now = 1_000_000_000L
    private val backend = SportsBackend { now }
    private val asked = mutableListOf<String>()
    private val colors = SportsFeeds.DATA_URL + "colors.json"

    private fun web(answers: Map<String, String>, fail: String = "HTTP 503"): (String) -> String = { url ->
        asked += url
        answers[url] ?: throw IOException(if (url.startsWith(SportsBackend.URL)) fail else "HTTP 500")
    }

    @Test fun theBackendIsLeftAloneWhileThePublicFileAnswers() {
        assertEquals("file", backend.orElse(colors, web(mapOf(colors to "file"))))
        assertEquals(listOf(colors), asked)
    }

    @Test fun theBackendAnswersWhenThePublicFileFails() {
        assertEquals("ours", backend.orElse(colors, web(mapOf(SportsBackend.URL + "colors.json" to "ours"))))
    }

    @Test fun wrestlingAsksNuvioOneBeforeTheBackend() {
        val one = SportsFeeds.DATA_URL + "wrestling.json"
        assertEquals("one", backend.orElse(SportsFeeds.WRESTLING_URL, web(mapOf(one to "one"))))
        assertEquals("ours", backend.orElse(SportsFeeds.WRESTLING_URL, web(mapOf(SportsBackend.URL + "wrestling.json" to "ours"))))
        assertEquals(listOf(SportsFeeds.WRESTLING_URL, one, SportsFeeds.WRESTLING_URL, one, SportsBackend.URL + "wrestling.json"), asked)
    }

    @Test fun aFailingBackendRestsAndTheFirstFailureIsTold() {
        val error = assertThrows(IOException::class.java) { backend.orElse(colors, web(emptyMap())) }
        assertEquals("HTTP 500", error.message)
        assertThrows(IOException::class.java) { backend.orElse(colors, web(emptyMap())) }
        assertEquals(1, asked.count { it.startsWith(SportsBackend.URL) })
        now += 11 * 60_000L
        assertEquals("ours", backend.orElse(colors, web(mapOf(SportsBackend.URL + "colors.json" to "ours"))))
    }

    @Test fun aFileTheBackendDoesNotHaveOnlyRestsThatFile() {
        repeat(2) { assertThrows(IOException::class.java) { backend.orElse(colors, web(emptyMap(), "HTTP 404")) } }
        assertEquals(1, asked.count { it.startsWith(SportsBackend.URL) })
        val rugby = SportsFeeds.DATA_URL + "rugby-live.json"
        assertEquals("ours", backend.orElse(rugby, web(mapOf(SportsBackend.URL + "rugby-live.json" to "ours"))))
    }

    @Test fun anAnsweredFileIsNotAskedForAgainStraightAway() {
        val ours = web(mapOf(SportsBackend.URL + "colors.json" to "ours"))
        assertEquals("ours", backend.orElse(colors, ours))
        assertThrows(IOException::class.java) { backend.orElse(colors, ours) }
        now += 6 * 3_600_000L
        assertEquals("ours", backend.orElse(colors, ours))
    }

    @Test fun onlyFilesTheBackendKeepsAreAskedFor() {
        assertEquals("sportsdb/118.json", SportsBackend.pathFor(SportsFeeds.DATA_URL + "sportsdb/118.json"))
        assertNull(SportsBackend.pathFor(SportsFeeds.DATA_URL + "sportsdb/tv.json"))
        assertNull(SportsBackend.pathFor(SportsFeeds.DATA_URL + "football/118.json"))
        assertNull(SportsBackend.pathFor("https://example.org/colors.json"))
    }

    @Test fun scoreboardsAreTheDaysAskedForThatAreStillFresh() {
        val old = now - 3 * 3_600_000L
        val file = """{"days":{"20261224":{"fetchedAt":$old,"raw":"{1}"},"20261225":{"fetchedAt":$now,"raw":"{2}"},"20261226":{"fetchedAt":$now,"raw":"{3}"}}}"""
        val get = web(mapOf(SportsBackend.URL + "espn/football_nfl.json" to file))
        assertEquals(listOf("{2}"), backend.scoreboards("football/nfl", listOf("20261224", "20261225"), now, get))
        assertEquals(emptyList<String>(), backend.scoreboards("hockeytech/ahl", listOf("20261225"), now, get))
        assertEquals(1, asked.size)
    }
}
