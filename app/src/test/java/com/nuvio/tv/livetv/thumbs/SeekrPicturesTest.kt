package com.nuvio.tv.livetv.thumbs

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.seekr.previews.core.SeekrContent
import tv.seekr.previews.core.SeekrPreviews

/** Seekr's pictures on the seek bar, against a stand-in for its server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeekrPicturesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val owner = SeekThumbs.Owner.MAIN
    private val movie = SeekrContent.Movie(imdbId = "tt0133093")
    @Volatile private var lookupCode = 200
    @Volatile private var sheetCode = 200

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                asked += path
                return when (path) {
                    "/sprites" -> if (lookupCode == 200) MockResponse().setBody("""{"vtt_url":"${server.url("/v.vtt")}?sig=1"}""") else MockResponse().setResponseCode(lookupCode)
                    "/v.vtt" -> MockResponse().setBody(VTT.replace("SHEET", server.url("/sheet.png").toString()))
                    "/sheet.png" -> if (sheetCode == 200) MockResponse().setBody(Buffer().write(sheet())) else MockResponse().setResponseCode(sheetCode)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        Seekr.client = { SeekrPreviews.create(it, baseUrl = server.url("/").toString(), httpClient = Seekr.http) }
        Seekr.setKey(context, " test-key ")
    }

    @After fun tearDown() {
        Seekr.forget()
        SeekThumbs.close(owner)
        Seekr.setKey(context, "")
        server.shutdown()
    }

    /** Two tiles side by side: red (0:00), blue (0:10). */
    private fun sheet(): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 18, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply { clipRect(0, 0, 32, 18); drawColor(Color.RED) }
        Canvas(bitmap).apply { clipRect(32, 0, 64, 18); drawColor(Color.BLUE) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun show() = Seekr.show(context, owner, movie, 7_200_000L, 0L)

    private fun until(what: String, check: () -> Boolean) {
        repeat(200) { if (check()) return; Thread.sleep(25) }
        throw AssertionError("Never: $what")
    }

    private fun colorAt(positionMs: Long): Int? {
        SeekThumbs.want(owner, positionMs)
        return SeekThumbs.frame(owner, positionMs)?.getPixel(16, 9)
    }

    @Test fun `without a key Seekr is never asked`() {
        Seekr.setKey(context, "  ")
        assertFalse(show())
        Thread.sleep(100)
        assertTrue(asked.isEmpty())
    }

    @Test fun `the picture nearest the seek is shown`() {
        assertTrue(show())
        until("the first picture") { assertTrue(show()); colorAt(1_000L) == Color.RED }
        until("the next one, past halfway") { colorAt(6_000L) == Color.BLUE }
        assertEquals("one question a title", 1, asked.count { it == "/sprites" })
        assertEquals("one download a sheet", 1, asked.count { it == "/sheet.png" })
    }

    @Test fun `our own pictures take over where Seekr has none, or refuses`() {
        for (code in listOf(404, 401, 429, 500)) {
            lookupCode = code
            Seekr.forget()
            assertTrue(show())
            until("giving up after $code") { !show() }
        }
    }

    @Test fun `our own pictures take over when the sheets can't be fetched`() {
        sheetCode = 403
        until("giving up") { val using = show(); colorAt((asked.size % 2) * 10_000L); !using }
        assertNull(SeekThumbs.frame(owner, 0L))
    }

    @Test fun `closed pictures come back without asking again`() {
        until("a picture") { show(); colorAt(1_000L) != null }
        SeekThumbs.close(owner)
        until("a picture again") { show(); colorAt(1_000L) != null }
        assertEquals(1, asked.count { it == "/sprites" })
    }

    @Test fun `ids become what Seekr knows them by`() {
        assertEquals(movie, seekrContent("tt0133093", "movie", null, null))
        assertEquals(SeekrContent.Movie(tmdbId = 603), seekrContent("tmdb:603", "movie", null, null))
        assertEquals(SeekrContent.Episode(showImdbId = "tt0944947", season = 1, episode = 2), seekrContent("tt0944947:1:2", "series", 1, 2))
        assertEquals(SeekrContent.Anime(1376, 3), seekrContent("kitsu:1376", "series", 1, 3))
        assertNotNull(seekrContent("tmdb:1399", "tv", 0, 1))
        assertNull("a show without its episode is not a movie", seekrContent("tt0944947", "series", null, null))
        for (id in listOf(null, "", "603", "tmdb:x", "xtream:12", "yt:abc")) assertNull(id, seekrContent(id, "movie", null, null))
    }

    private companion object {
        const val VTT = "WEBVTT\n\n00:00:00.000 --> 00:00:10.000\nSHEET#xywh=0,0,32,18\n\n00:00:10.000 --> 00:00:20.000\nSHEET#xywh=32,0,32,18\n"
    }
}
