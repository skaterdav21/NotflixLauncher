package com.nuvio.tv.core.server

import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.theme.NuvioSkins
import com.nuvio.tv.ui.theme.SkinSpec
import com.nuvio.tv.ui.theme.ThemeFile
import com.nuvio.tv.ui.theme.UserTheme
import java.net.HttpURLConnection
import java.net.URL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ThemeUploadServerTest {
    private val got = mutableListOf<UserTheme>()
    private var room = true
    private val server = ThemeUploadServer.start(ApplicationProvider.getApplicationContext(), { theme -> room.also { if (it) got += theme } }, { null })!!

    @After
    fun stop() = server.stop()

    private fun ask(path: String, body: String? = null, header: Boolean = true): Pair<Int, String> {
        val c = URL("http://127.0.0.1:${server.listeningPort}$path").openConnection() as HttpURLConnection
        if (body != null) {
            c.doOutput = true
            if (header) c.setRequestProperty("X-Nuvio-Theme", "1")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        return code to ((if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
    }

    @Test
    fun `a theme sent is added as it was made`() {
        for (skin in AppSkin.entries) {
            val file = ThemeFile.write(UserTheme("My ${skin.name}", "Me", NuvioSkins.spec(skin)))
            val (code, answer) = ask("/api/theme", file)
            assertEquals(200, code)
            assertTrue(answer, answer.contains("My ${skin.name}"))
            assertEquals(file, ThemeFile.write(got.last()))
        }
    }

    /** The maker's script edits these by name. */
    @Test
    fun `the themes the maker starts from have the parts it changes`() {
        for (skin in AppSkin.entries) {
            val file = org.json.JSONObject(ThemeFile.write(UserTheme("x", "", NuvioSkins.spec(skin))))
            for (part in listOf("colors", "menus", "controls", "effects", "shapes")) assertTrue("$skin $part", file.has(part))
            for (corner in listOf("buttons", "rows", "dialogs")) assertTrue("$skin $corner", file.getJSONObject("shapes").has(corner))
        }
    }

    @Test
    fun `what can't be added says why`() {
        val good = ThemeFile.write(UserTheme("One", "", SkinSpec()))
        assertEquals(400, ask("/api/theme", "not a theme").first)
        // The server may hang up before it has read all of one this large: also a no.
        val large = try { ask("/api/theme", "x".repeat(ThemeFile.MAX_BYTES + 1)).first } catch (_: java.io.IOException) { 413 }
        assertTrue("$large", large >= 400)
        assertEquals("a page on another site can't add one", 404, ask("/api/theme", good, header = false).first)
        assertTrue(got.isEmpty())
        room = false
        assertTrue(ask("/api/theme", good).second.contains("full"))
    }

    /** The page inside the app (MobileThemeMaker) hands a theme to be saved to `NuvioApp`; a browser downloads it. */
    @Test
    fun `saving asks the app first, then downloads`() {
        val page = ask("/").second
        val app = page.indexOf("if (window.NuvioApp) return NuvioApp.save(name, t);")
        assertTrue(app > 0 && app < page.indexOf("a.download = name;"))
    }

    @Test
    fun `the page has the samples and its texts`() {
        val (code, page) = ask("/")
        assertEquals(200, code)
        for (part in listOf("Add or Make a Theme", "Highlighted menu row", "id=\"c-background\"", "\"Glass\":{", "/api/theme")) assertTrue(part, page.contains(part))
    }
}
