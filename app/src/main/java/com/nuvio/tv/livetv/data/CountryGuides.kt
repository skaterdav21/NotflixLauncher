package com.nuvio.tv.livetv.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The Nuvio country guide database (nuvio-epg-db): TV guides per country, built on the server
 * from public XMLTV and iptv-org data. Used as a fill-in: a channel gets a listing from it only
 * when none of the guides the user already has covers that channel, and only from the country it
 * belongs to. The countries are chosen per device and are not synced.
 *
 * Each country is written out as an ordinary XMLTV guide (gzipped), so the guide pipeline reads it
 * and matches it like any other guide file.
 */
internal object CountryGuides {
    /** A guide target's address for a country: "country:<code>". */
    const val PREFIX = "country:"

    private const val BASE = "https://raw.githubusercontent.com/zoga2o3-ops/nuvio-epg-db/main/"
    private const val PREFS = "livetv_country_guides"
    private const val KEY_COUNTRIES = "countries"
    private const val EXPIRED = "expired"

    private val prefixCountry = Regex("""^\s*([A-Za-z]{2})\s*:""")
    private val idSuffixCountry = Regex("""\.([a-z]{2})(?:@.*)?$""", RegexOption.IGNORE_CASE)

    /** One country in index.json. [windowEnd] is unix seconds. */
    data class Country(
        val code: String,
        val name: String,
        val file: String,
        val sha256: String,
        val windowEnd: Long,
    )

    // ------------------------------------------------------------------ this device's choice

    /** The country codes this device fills in from. Stored on the device only (never synced). */
    fun selected(context: Context): Set<String> = try {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_COUNTRIES, emptySet()).orEmpty().toSet()
    } catch (e: Exception) {
        emptySet()
    }

    fun setSelected(context: Context, codes: Set<String>) {
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_COUNTRIES, codes.toSet()).apply()
        } catch (_: Exception) {
            // Not saved: the choice is asked for again next time.
        }
    }

    // ------------------------------------------------------------------ the server's files

    /** The countries the database holds (index.json). Throws when it can't be reached. */
    suspend fun index(http: Call.Factory): List<Country> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        parseIndex(String(fetch(http, BASE + "index.json"), Charsets.UTF_8))
    }

    internal fun parseIndex(text: String): List<Country> {
        val arr = JSONObject(text).optJSONArray("countries") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val code = o.optString("code").trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Country(
                code = code,
                name = o.optString("name").ifBlank { code.uppercase(Locale.ROOT) },
                file = o.optString("file").ifBlank { "$code.json.gz" },
                sha256 = o.optString("sha256").lowercase(Locale.ROOT),
                windowEnd = o.optLong("windowEnd", 0L),
            )
        }
    }

    /**
     * Brings [file] up to date with [code]'s guide. Returns true when the file changed.
     *
     * Only downloads when the server's sha256 for the country differs from the copy kept here.
     * A download that doesn't match its sha256 is refused (the copy kept stays). A country whose
     * window has already ended is written as an empty guide, since its listings are stale.
     * When the index can't be reached, the copy kept stays as it is.
     */
    suspend fun refresh(http: Call.Factory, code: String, file: File, now: Long = System.currentTimeMillis()): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val countries = try {
                parseIndex(String(fetch(http, BASE + "index.json"), Charsets.UTF_8))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (file.exists()) return@withContext false
                throw e
            }
            val country = countries.firstOrNull { it.code == code } ?: return@withContext false
            val expired = country.windowEnd > 0 && country.windowEnd * 1000L < now
            val want = if (expired) EXPIRED else country.sha256
            val marker = File(file.parentFile, file.name + ".sha256")
            if (file.exists() && runCatching { marker.readText().trim() }.getOrNull() == want) {
                file.setLastModified(now)
                return@withContext false
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            try {
                tmp.outputStream().use { raw ->
                    GZIPOutputStream(raw.buffered(64 * 1024)).use { gz ->
                        if (expired) {
                            gz.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n</tv>\n".toByteArray(Charsets.UTF_8))
                        } else {
                            val bytes = fetch(http, BASE + country.file)
                            if (!sha256Hex(bytes).equals(country.sha256, ignoreCase = true)) {
                                throw IOException("Country guide ${country.code}: the download doesn't match the database's checksum")
                            }
                            val json = JSONObject(String(GZIPInputStream(bytes.inputStream()).use { it.readBytes() }, Charsets.UTF_8))
                            writeXmltv(json, gz)
                        }
                    }
                }
                if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
                marker.writeText(want)
                return@withContext true
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }

    private fun fetch(http: Call.Factory, url: String): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", "Nuvio").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Country guide database: HTTP ${response.code}")
            return response.body?.bytes() ?: throw IOException("Country guide database: empty response")
        }
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Writes one country's JSON as XMLTV. Times in the file are minutes since the epoch; each
     * channel keeps its own id (so a playlist's tvg-id can match it), and a repeated id gets its
     * position added so no channel is lost.
     */
    internal fun writeXmltv(json: JSONObject, out: OutputStream) {
        val channels = json.optJSONArray("channels") ?: JSONArray()
        val programmes = json.optJSONArray("programmes") ?: JSONArray()
        val ids = channelIds(channels)
        val w = out.bufferedWriter(Charsets.UTF_8)
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n")
        for (i in 0 until channels.length()) {
            val c = channels.optJSONObject(i) ?: continue
            val icon = c.optString("icon").trim()
            w.write("<channel id=\"${escape(ids[i])}\"><display-name>${escape(c.optString("name"))}</display-name>")
            if (icon.startsWith("https://") || icon.startsWith("http://")) w.write("<icon src=\"${escape(icon)}\"/>")
            w.write("</channel>\n")
        }
        val fmt = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        for (i in 0 until programmes.length()) {
            val p = programmes.optJSONArray(i) ?: continue
            val idx = p.optInt(0, -1)
            if (idx < 0 || idx >= ids.size) continue
            val start = p.optLong(1) * 60_000L
            val stop = p.optLong(2) * 60_000L
            if (stop <= start) continue
            w.write("<programme start=\"${fmt.format(java.util.Date(start))}\" stop=\"${fmt.format(java.util.Date(stop))}\" channel=\"${escape(ids[idx])}\">")
            w.write("<title lang=\"en\">${escape(p.optString(3))}</title></programme>\n")
        }
        w.write("</tv>\n")
        w.flush()
    }

    private fun channelIds(channels: JSONArray): List<String> {
        val seen = HashSet<String>()
        return (0 until channels.length()).map { i ->
            val base = channels.optJSONObject(i)?.optString("id")?.trim().orEmpty().ifBlank { "ch$i" }
            if (seen.add(base)) base else "$base#$i".also { seen.add(it) }
        }
    }

    private fun escape(s: String): String = buildString(s.length) {
        for (ch in s) when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
        }
    }

    // ------------------------------------------------------------------ which country a channel is in

    /**
     * The country a channel belongs to, from its name's prefix ("BR : Globo") or its tvg-id
     * suffix ("Globo.br"). "gb" counts as "uk". Null when it doesn't say, so it gets no fill-in.
     */
    internal fun countryOf(name: String, tvgId: String?): String? {
        prefixCountry.find(name)?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.let { return areaOf(it) }
        tvgId?.trim()?.let { id ->
            idSuffixCountry.find(id)?.groupValues?.get(1)?.lowercase(Locale.ROOT)?.let { return areaOf(it) }
        }
        return null
    }

    private fun areaOf(code: String): String = if (code == "gb") "uk" else code
}
