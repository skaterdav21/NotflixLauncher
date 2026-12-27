/*
 * BitChord Desktop Revived by Bntagaaa and contributors, from BitChord by Kushagra Singh. Original source:
 * https://github.com/Bntagaaa/BitChord-Desktop-Revived/blob/8b56ddd06490cbd67e2c6fb2ca84705a8254a2d7/app/src/main/java/com/music/bitchord/data/canvas/SpotifyToken.kt
 * Adapted for Nuvio Launcher on 2026-12-24.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music.spotifyweb

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import com.music.bitchord.data.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal const val SPOTIFY_WEB = "https://open.spotify.com"
internal const val SPOTIFY_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

/**
 * The keys Spotify's own web player uses, made from the listener's session [cookie] (`sp_dc`): no developer key.
 *
 * Spotify turns away a token an app asks for itself, so the real web player is opened in an unseen WebView with the cookie
 * and the token it makes for itself is read. That takes a few seconds, and the token lasts about an hour.
 */
internal class SpotifyToken(private val context: Context, private val cookie: () -> String) {
    private class Session(val clientVersion: String, val deviceId: String, val bundle: String?)
    private class AccessToken(val token: String, val expiresAt: Long, val clientId: String?)

    private val lock = Mutex()
    private var access: AccessToken? = null
    private var session: Session? = null
    private var client: String? = null
    private var clientExpiresAt = 0L

    suspend fun invalidate() = lock.withLock {
        access = null
        client = null
    }

    /** The headers a web player request carries, or null when the sign-in no longer works. */
    suspend fun headers(): Map<String, String>? = lock.withLock {
        val token = accessToken() ?: return@withLock null
        val clientToken = withContext(Dispatchers.IO) { clientToken(token.clientId) }
        buildMap {
            put("Authorization", "Bearer ${token.token}")
            put("Accept", "application/json")
            put("app-platform", "WebPlayer")
            put("Origin", SPOTIFY_WEB)
            put("Referer", "$SPOTIFY_WEB/")
            put("User-Agent", SPOTIFY_USER_AGENT)
            clientToken?.let { put("Client-Token", it) }
        }
    }

    /** Where the web player's own script is, which holds the ids of its queries. */
    suspend fun bundle(): String? = lock.withLock { withContext(Dispatchers.IO) { session()?.bundle } }

    private suspend fun accessToken(): AccessToken? {
        access?.takeIf { System.currentTimeMillis() < it.expiresAt - EXPIRY_MARGIN_MS }?.let { return it }
        val signIn = cookie()
        if (signIn.isBlank()) return null
        return withContext(Dispatchers.Main) { readFromWebPlayer(signIn) }.also { access = it }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun readFromWebPlayer(signIn: String): AccessToken? {
        val found = CompletableDeferred<AccessToken>()
        var webView: WebView? = null
        return try {
            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setCookie("$SPOTIFY_WEB/", "sp_dc=$signIn; Domain=.spotify.com; Path=/; Secure")
            cookies.flush()
            // A token kept from last time would be used again without a request, leaving nothing to read.
            WebStorage.getInstance().deleteOrigin(SPOTIFY_WEB)
            webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = SPOTIFY_USER_AGENT
                settings.blockNetworkImage = true
                cookies.setAcceptThirdPartyCookies(this, true)
                addJavascriptInterface(TokenBridge(found), BRIDGE)
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = view.evaluateJavascript(HOOK, null)
                    override fun onPageFinished(view: WebView, url: String?) = view.evaluateJavascript(HOOK, null)
                }
                loadUrl("$SPOTIFY_WEB/")
            }
            withTimeoutOrNull(WEB_PLAYER_TIMEOUT_MS) { found.await() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // No WebView on this TV, or it is being updated.
            Log.w(TAG, "couldn't open the web player", e)
            null
        } finally {
            runCatching {
                webView?.removeJavascriptInterface(BRIDGE)
                webView?.stopLoading()
                webView?.destroy()
            }
        }
    }

    private class TokenBridge(private val found: CompletableDeferred<AccessToken>) {
        @JavascriptInterface
        fun onToken(answer: String?) {
            readAccessToken(answer.orEmpty(), System.currentTimeMillis())?.let { (token, expiresAt, clientId) ->
                found.complete(AccessToken(token, expiresAt, clientId))
            }
        }
    }

    private fun clientToken(clientId: String?): String? {
        client?.takeIf { System.currentTimeMillis() < clientExpiresAt - EXPIRY_MARGIN_MS }?.let { return it }
        if (clientId == null) return null
        val session = session() ?: return null
        val payload = buildJsonObject {
            putJsonObject("client_data") {
                put("client_version", session.clientVersion)
                put("client_id", clientId)
                putJsonObject("js_sdk_data") {
                    put("device_brand", "unknown")
                    put("device_model", "unknown")
                    put("os", "windows")
                    put("os_version", "NT 10.0")
                    put("device_id", session.deviceId)
                    put("device_type", "computer")
                }
            }
        }
        // As bytes: a string body gets "; charset=utf-8" added to its type, which this address refuses.
        val request = Request.Builder().url("https://clienttoken.spotify.com/v1/clienttoken")
            .post(payload.toString().toByteArray().toRequestBody("application/json".toMediaType()))
            .header("Accept", "application/json").header("User-Agent", SPOTIFY_USER_AGENT)
            .build()
        val granted = runCatching {
            Http.client.newCall(request).execute().use { response ->
                if (response.isSuccessful) json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject["granted_token"]?.jsonObject else null
            }
        }.getOrNull() ?: return null
        clientExpiresAt = System.currentTimeMillis() + (granted.text("expires_after_seconds")?.toLongOrNull() ?: 3600L) * 1000
        return granted.text("token").also { client = it }
    }

    /** What the web player's page says about itself: its version, the device id it hands out, and where its script is. */
    private fun session(): Session? = session ?: runCatching { readSession() }.getOrNull()?.also { session = it }

    private fun readSession(): Session? =
        Http.client.newCall(Request.Builder().url(SPOTIFY_WEB).header("User-Agent", SPOTIFY_USER_AGENT).build()).execute().use { response ->
            val html = response.body?.string().orEmpty()
            val config = CONFIG.find(html)?.groupValues?.get(1) ?: return null
            Session(
                clientVersion = json.parseToJsonElement(String(Base64.decode(config.trim(), Base64.DEFAULT))).jsonObject.text("clientVersion") ?: return null,
                deviceId = response.headers("Set-Cookie").firstNotNullOfOrNull { DEVICE.find(it)?.groupValues?.get(1) }
                    ?: java.util.UUID.randomUUID().toString(),
                bundle = SCRIPT.findAll(html).map { it.groupValues[1] }.firstOrNull { "web-player/web-player" in it && it.endsWith(".js") }
            )
        }

    companion object {
        private const val TAG = "SpotifyToken"
        private const val BRIDGE = "NuvioSpotifyToken"
        private const val WEB_PLAYER_TIMEOUT_MS = 30_000L
        private const val EXPIRY_MARGIN_MS = 30_000L
        private const val DEFAULT_LIFETIME_MS = 3_600_000L
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val CONFIG = Regex("""<script id="appServerConfig" type="text/plain">([^<]+)</script>""")
        private val DEVICE = Regex("""sp_t=([^;]+)""")
        private val SCRIPT = Regex("""<script[^>]*src="([^"]+)"""")

        private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

        /** The token, when it ends and its client id, from the web player's [answer]; null for a signed-out visitor's token. */
        internal fun readAccessToken(answer: String, now: Long): Triple<String, Long, String?>? = runCatching {
            val root = json.parseToJsonElement(answer).jsonObject
            val token = root.text("accessToken")
            // The player can also make a token before the cookie counts; that one can't read a library.
            if (token.isNullOrBlank() || root.text("isAnonymous") == "true") return null
            val expiresAt = root.text("accessTokenExpirationTimestampMs")?.toLongOrNull()?.takeIf { it > now } ?: (now + DEFAULT_LIFETIME_MS)
            Triple(token, expiresAt, root.text("clientId"))
        }.getOrNull()

        /** Removes Spotify's cookies from the app's browser, and nobody else's. */
        fun clearCookies() {
            runCatching {
                val cookies = CookieManager.getInstance()
                for (url in listOf(SPOTIFY_WEB, ACCOUNTS)) {
                    cookies.getCookie(url)?.split(';').orEmpty().map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach { name ->
                        val gone = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
                        cookies.setCookie(url, gone)
                        cookies.setCookie(url, "$gone; Domain=.spotify.com")
                    }
                    WebStorage.getInstance().deleteOrigin(url)
                }
                cookies.flush()
            }
        }

        private const val ACCOUNTS = "https://accounts.spotify.com"

        /** Passes on Spotify's answers to the web player's own token request. */
        private val HOOK = """
            (function () {
              if (window.__nuvioTokenHook) return;
              window.__nuvioTokenHook = true;
              var report = function (body) { try { $BRIDGE.onToken(body); } catch (e) {} };
              var isToken = function (u) { try { return String(u).indexOf('/api/token') !== -1; } catch (e) { return false; } };
              var origFetch = window.fetch;
              if (origFetch) window.fetch = function (input, init) {
                var url = (input && input.url) ? input.url : input;
                var result = origFetch.apply(this, arguments);
                if (isToken(url)) result.then(function (res) { res.clone().text().then(report).catch(function () {}); }).catch(function () {});
                return result;
              };
              var origOpen = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function (method, url) { this.__nuvioUrl = url; return origOpen.apply(this, arguments); };
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.send = function () {
                var xhr = this;
                xhr.addEventListener('load', function () { if (isToken(xhr.__nuvioUrl)) { try { report(xhr.responseText); } catch (e) {} } });
                return origSend.apply(this, arguments);
              };
            })();
        """.trimIndent()
    }
}
