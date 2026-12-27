package com.nuvio.tv.core.server

import android.content.Context
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.theme.ReadTheme
import com.nuvio.tv.ui.theme.ThemeColorPalette
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.ThemeFile
import com.nuvio.tv.ui.theme.UserTheme
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import org.json.JSONArray
import org.json.JSONObject

/** Takes a theme file (docs/THEME_FILES.md) from a browser on the same network, while Add or Make a Theme is open. */
class ThemeUploadServer(
    private val context: Context,
    /** False: there is no room for one more. */
    private val onTheme: (UserTheme) -> Boolean,
    private val logo: () -> ByteArray?,
    /** The colours in use, which the built-in themes on the page are drawn in. */
    private val palette: () -> ThemeColorPalette,
    port: Int
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val get = session.method == Method.GET
        return when {
            get && session.uri == "/" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", ThemeWebPage.html(context, palette()))
            get && session.uri == "/logo.png" -> logo()?.let { newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(it), it.size.toLong()) } ?: notFound()
            // The header is one a page on another site can't send, so only this page can add a theme.
            session.method == Method.POST && session.uri == "/api/theme" && session.headers["x-nuvio-theme"] == "1" -> upload(session)
            else -> notFound()
        }
    }

    private fun upload(session: IHTTPSession): Response {
        val length = session.headers["content-length"]?.toIntOrNull()?.takeIf { it in 1..ThemeFile.MAX_BYTES } ?: return refused("file")
        val bytes = ByteArray(length)
        var at = 0
        while (at < length) {
            val read = session.inputStream.read(bytes, at, length - at)
            if (read <= 0) return refused("file")
            at += read
        }
        val read: ReadTheme = ThemeFile.read(bytes.toString(Charsets.UTF_8)) ?: return refused("file")
        if (!onTheme(read.theme)) return refused("full")
        return json(Response.Status.OK, JSONObject().put("name", read.theme.name).put("changed", JSONArray(read.changed)))
    }

    /** What was sent may not have been read to its end, so the connection closes: the rest would be taken for the next request. */
    private fun Response.hangUp() = apply { closeConnection(true) }
    private fun refused(why: String) = json(Response.Status.BAD_REQUEST, JSONObject().put("error", why)).hangUp()
    private fun json(status: Response.Status, body: JSONObject): Response = newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString())
    private fun notFound(): Response = newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found").hangUp()

    companion object {
        internal fun AppSkin.title() = name.lowercase().replaceFirstChar(Char::uppercase)

        fun start(context: Context, onTheme: (UserTheme) -> Boolean, logo: () -> ByteArray?, palette: () -> ThemeColorPalette = { ThemeColors.Ocean }): ThemeUploadServer? {
            for (port in 8114 until 8120) {
                val server = ThemeUploadServer(context, onTheme, logo, palette, port)
                if (runCatching { server.start(SOCKET_READ_TIMEOUT, false) }.isSuccess) return server
            }
            return null
        }
    }
}
