package com.nuvio.tv.cameras

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import java.security.SecureRandom

/**
 * The phone page for adding cameras: typing a stream link or a Home Assistant token with a remote is no fun. Runs only
 * while its QR code shows, every request needs the code in it, and a saved link or token is never sent back out.
 */
internal class CameraPhoneServer private constructor(context: Context, port: Int) : NanoHTTPD(port) {
    private val context = context.applicationContext.withAppLocale()
    private val code = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    /** The page's address, for the QR code; [ip] is the TV's. */
    fun address(ip: String) = "http://$ip:$listeningPort/?t=$code"

    override fun serve(session: IHTTPSession): Response {
        if (session.parameters["t"]?.firstOrNull() != code) return answer(Response.Status.FORBIDDEN, "text/plain", "")
        if (session.method != Method.POST) return page(null)
        if ((session.headers["content-length"]?.toLongOrNull() ?: Long.MAX_VALUE) > MAX_BODY) return answer(Response.Status.BAD_REQUEST, "text/plain", "")
        session.parseBody(HashMap())
        fun field(name: String) = session.parameters[name]?.firstOrNull().orEmpty().trim()
        return page(if (session.uri == "/link") addLink(field("name"), field("link")) else connect(field("address"), field("token")))
    }

    private fun addLink(name: String, link: String): Int {
        val camera = cameraFrom(name, link) ?: return R.string.camera_link_wrong
        Cameras.add(context, listOf(camera))
        return R.string.camera_phone_added
    }

    private fun connect(typed: String, token: String): Int {
        val login = HomeAssistantLogin(HomeAssistantCameras.address(typed) ?: return R.string.home_assistant_no_answer, token)
        return runBlocking { checkHomeAssistant(context, login) } ?: R.string.camera_phone_connected
    }

    private fun page(message: Int?): Response {
        fun text(id: Int) = escape(context.getString(id))
        val html = context.assets.open("cameras/phone.html").bufferedReader().use { it.readText() }
        val words = mapOf(
            "code" to code,
            "message" to message?.let { "<p class=\"message\">${text(it)}</p>" }.orEmpty(),
            "title" to text(R.string.cameras_title),
            "linkHeading" to text(R.string.camera_phone_link_heading),
            "linkSub" to text(R.string.cameras_link_sub),
            "name" to text(R.string.camera_name),
            "link" to text(R.string.camera_phone_link_label),
            "linkHint" to text(R.string.camera_link),
            "add" to text(R.string.camera_add),
            "homeAssistant" to text(R.string.home_assistant_title),
            "homeAssistantSub" to text(R.string.home_assistant_sub),
            "address" to text(R.string.camera_phone_address_label),
            "addressHint" to text(R.string.home_assistant_address),
            "token" to text(R.string.home_assistant_token),
            "connect" to text(R.string.home_assistant_connect)
        )
        return answer(Response.Status.OK, "text/html; charset=utf-8", words.entries.fold(html) { page, (key, value) -> page.replace("{{$key}}", value) })
    }

    private fun answer(status: Response.Status, type: String, body: String) =
        newFixedLengthResponse(status, type, body).apply { addHeader("connection", "close") }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    companion object {
        private const val MAX_BODY = 16 * 1024

        /** Starts the page on a free port, or null when there is none. */
        fun start(context: Context): CameraPhoneServer? = (8120 until 8130).firstNotNullOfOrNull { port ->
            runCatching { CameraPhoneServer(context, port).also { it.start(SOCKET_READ_TIMEOUT, true) } }.getOrNull()
        }
    }
}

/** Saves [login] when Home Assistant takes it; what went wrong (a string) when it doesn't. */
internal suspend fun checkHomeAssistant(context: Context, login: HomeAssistantLogin): Int? = try {
    HomeAssistantCameras.list(login)
    Cameras.saveHomeAssistant(context, login)
    null
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (_: HomeAssistantCameras.WrongToken) {
    R.string.home_assistant_wrong_token
} catch (_: Exception) {
    R.string.home_assistant_no_answer
}
