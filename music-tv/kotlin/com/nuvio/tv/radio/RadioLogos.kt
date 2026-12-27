package com.nuvio.tv.radio

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.music.MusicNoteTile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Sharper station logos. Radio Browser's logo is whatever "favicon" a station listed, often a 32 to
 * 128 px website icon. Most station sites also publish a large logo for phones and link previews
 * (apple-touch-icon, a big icon, og:image), so the site is read once per station and the best
 * one is kept on the device. A station with no sharp logo shows the small one it has, and only a station
 * with no logo that works gets a [MusicNoteTile].
 */
object RadioLogos {
    private const val PREFS_NAME = "nuvio_radio_logos_2"
    /** The checks made before pictures were really read: "works" there can still be a blank card. */
    private const val OLD_PREFS_NAME = "nuvio_radio_logos"
    /** A picture this small is a blank tracking dot, not a logo. */
    private const val DOT_PX = 2
    /** Saved for a station whose site had nothing better, so it isn't read again. */
    private const val NONE = ""
    private const val MAX_PAGE_BYTES = 512L * 1024
    /** Key prefix for the check of a station's own logo: [SHOWS], [UNREADABLE] or [DOT]. */
    internal const val OWN = "logo:"
    internal const val SHOWS = "1"
    /** Not read here, but the cards may still manage (an SVG, a server that only turned this check away). */
    internal const val UNREADABLE = "0"
    internal const val DOT = "dot"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(3)
    private val asked = HashSet<String>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null

    /** Station id -> the larger logo found on its site ("" when there was none), and own-logo checks. */
    private val _found = MutableStateFlow<Map<String, String>>(emptyMap())
    val found: StateFlow<Map<String, String>> = _found.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        context.applicationContext.deleteSharedPreferences(OLD_PREFS_NAME)
        appContext = context.applicationContext
        _found.value = store.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    }

    /**
     * The best logo known for [station]: its own when it looks like a real logo, else the site's, else its own
     * however small, else the music note tile (which the cards also show when a logo doesn't load). Its own wins when it isn't a website icon, because sister stations share
     * one site ("1.FM Deep House" and "1.FM Jazz") and would all get the same picture.
     */
    fun logoFor(station: RadioStation, found: Map<String, String> = _found.value): String {
        // A pinned station can carry the tile it had when it was pinned: not a logo.
        val own = station.logoUrl?.takeIf { found[OWN + station.id] != DOT && !MusicNoteTile.isTile(it) }
        val site = found[station.id]?.takeIf { it.isNotBlank() }
        return when {
            own != null && !looksLikeWebsiteIcon(own) && found[OWN + station.id] != UNREADABLE -> own
            else -> site ?: own ?: appContext?.let { MusicNoteTile.uri(it, station.name) }.orEmpty()
        }
    }

    /** A favicon-style link: an .ico, a "favicon" file, or a size of 64 px or less in its name. */
    internal fun looksLikeWebsiteIcon(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".ico") || "favicon" in path ||
            Regex("""(?<![0-9])(16|24|32|48|57|64)x?(16|24|32|48|57|64)?(?![0-9])""").containsMatchIn(path.substringAfterLast('/'))
    }

    /**
     * Checks the own logos and looks up the sites of [stations] not looked at yet, a few at a time.
     * A site is only read when the own logo is missing, a website icon, or broken.
     */
    fun prefetch(stations: List<RadioStation>) {
        val found = _found.value
        val todo = synchronized(asked) {
            stations.filter { it.id !in found || (it.logoUrl != null && OWN + it.id !in found) }
                .filter { asked.add(it.id) }
        }
        todo.forEach { station ->
            scope.launch {
                val own = station.logoUrl
                var ownOk = own != null && !looksLikeWebsiteIcon(own)
                if (own != null && OWN + station.id !in _found.value) {
                    // No answer (offline, a timeout) isn't saved, so it's checked again next time.
                    val check = permits.withPermit { runCatching { checkPicture(own) }.getOrNull() }
                    if (check != null) save(OWN + station.id, check)
                    if (check != null && check != SHOWS) ownOk = false
                }
                if (!ownOk && station.homepage.isNotBlank() && station.id !in _found.value) {
                    save(station.id, permits.withPermit { runCatching { fromSite(station.homepage) }.getOrNull() } ?: NONE)
                }
            }
        }
    }

    private fun save(key: String, value: String) {
        _found.update { it + (key to value) }
        prefs?.edit()?.putString(key, value)?.apply()
    }

    /** Reads the picture's size at [url], whatever the server calls the file: [SHOWS], [UNREADABLE] or [DOT]. */
    private fun checkPicture(url: String): String {
        val request = Request.Builder().url(url)
            .header("User-Agent", "NuvioTVLauncher/${BuildConfig.VERSION_NAME}")
            .build()
        return http.newCall(request).execute().use { response ->
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (response.isSuccessful) response.body?.byteStream()?.let { BitmapFactory.decodeStream(it, null, size) }
            when {
                size.outWidth <= 0 || size.outHeight <= 0 -> UNREADABLE
                size.outWidth <= DOT_PX || size.outHeight <= DOT_PX -> DOT
                else -> SHOWS
            }
        }
    }

    private fun fromSite(homepage: String): String? {
        val request = Request.Builder().url(homepage)
            .header("User-Agent", "NuvioTVLauncher/${BuildConfig.VERSION_NAME}")
            .build()
        val (html, base) = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            body.source().apply { request(MAX_PAGE_BYTES) }.buffer.clone().readUtf8() to response.request.url.toString()
        }
        return bestLogo(html, base)?.takeIf { checkPicture(it) == SHOWS }
    }

    /** The largest logo [html] names, as an absolute http(s) link. */
    internal fun bestLogo(html: String, base: String): String? {
        val head = html.substringBefore("</head>", html)
        val candidates = mutableListOf<Pair<Int, String>>()
        TAG.findAll(head).forEach { match ->
            val tag = match.value
            val name = "<" + match.groupValues[1].lowercase()
            val rel = attr(tag, "rel")?.lowercase().orEmpty()
            val property = (attr(tag, "property") ?: attr(tag, "name"))?.lowercase().orEmpty()
            val size = attr(tag, "sizes")?.substringBefore('x')?.trim()?.toIntOrNull() ?: 0
            when {
                name == "<link" && "apple-touch-icon" in rel ->
                    attr(tag, "href")?.let { candidates += (1000 + maxOf(size, 180)) to it }
                name == "<link" && "icon" in rel.split(' ') && size >= 128 ->
                    attr(tag, "href")?.let { candidates += (1000 + size) to it }
                name == "<meta" && property == "og:image" ->
                    attr(tag, "content")?.let { candidates += 500 to it }
            }
        }
        return candidates.sortedByDescending { it.first }
            .firstNotNullOfOrNull { (_, href) -> absolute(href, base) }
    }

    private fun attr(tag: String, name: String): String? =
        Regex("""\b$name\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE).find(tag)
            ?.groupValues?.let { g -> g[2].ifEmpty { g[3] }.ifEmpty { g[4] } }
            ?.trim()?.replace("&amp;", "&")?.takeIf { it.isNotBlank() }

    private fun absolute(href: String, base: String): String? =
        runCatching { URI(base).resolve(href.replace(" ", "%20")).toString() }.getOrNull()
            ?.takeIf { it.startsWith("http") && !it.endsWith(".svg", ignoreCase = true) }

    private val TAG = Regex("""<(link|meta)\b[^>]*>""", RegexOption.IGNORE_CASE)
}
