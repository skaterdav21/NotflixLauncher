package com.nuvio.tv.cameras

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CameraPhoneServerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = checkNotNull(CameraPhoneServer.start(context))

    @After fun stop() = server.stop()

    private fun open(url: String, body: String? = null): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = connection.responseCode
        return code to (if (code < 400) connection.inputStream else connection.errorStream)?.bufferedReader()?.readText().orEmpty()
    }

    @Test
    fun needsTheCode() {
        assertEquals(403, open(server.address("127.0.0.1").substringBefore("?")).first)
        assertEquals(403, open(server.address("127.0.0.1").substringBefore("?") + "?t=x").first)
    }

    @Test
    fun showsThePageAndAddsALink() {
        val address = server.address("127.0.0.1")
        val page = open(address)
        assertEquals(200, page.first)
        assertFalse("{{" in page.second)

        val link = "rtsp://me:secret@10.0.0.9/live"
        val added = open(address.replace("/?", "/link?"), "name=Porch&link=" + URLEncoder.encode(link, "UTF-8"))
        assertTrue(context.getString(R.string.camera_phone_added).substringBefore('\'') in added.second)
        assertFalse("secret" in added.second)
        assertTrue(Camera("Porch", link) in Cameras.saved.value)
    }
}
