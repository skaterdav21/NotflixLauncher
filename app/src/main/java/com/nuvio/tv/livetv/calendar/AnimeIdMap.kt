package com.nuvio.tv.livetv.calendar

import android.util.Log
import com.nuvio.tv.livetv.data.ForkHttp
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Fribb's anime-list kept on the TV, so an anime show's ids on the other sites (Kitsu, MAL, AniList, AniDB)
 * can be turned into the TMDB and IMDb ids the Calendar already works with.
 *
 * The list is downloaded at most once a week (with its ETag) and streamed into one compact JSON file:
 * `{"keys": {"k:265": 0, ...}, "rows": [[...], ...]}`. Each entry is stored once in `rows`, and `keys` maps every
 * lookup key to its row. The raw download is never saved, so the index is the only copy on the TV (about 3 MB for
 * every usable entry). A lookup streams the file and keeps only the rows it asks for. A failed download keeps the last
 * index; with no index at all, anime is simply not matched.
 *
 * Fribb's repository publishes no licence, so the list is fetched on the device and never bundled or republished.
 *
 * Episode offsets: Fribb's `episode_offset` is undocumented. The formula used is
 * TMDB episode = AniList episode + offset, within TMDB season [AnimeMapRow.season]. It has not yet been checked against
 * split-cour shows; that check is step 6 of the anime calendar plan, and its result goes in this comment.
 */
internal class AnimeIdMap(
    private val dir: File,
    private val http: OkHttpClient = ForkHttp.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val url: String = FRIBB_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val indexFile = File(dir, INDEX_NAME)
    private val metaFile = File(dir, META_NAME)
    private val lock = Any()

    init {
        dir.mkdirs()
    }

    /**
     * Downloads the list if it is older than a week or [force] is set. Returns true when a new index was written.
     * Throws on a network or write failure; the caller decides whether that matters (the old index stays either way).
     */
    suspend fun refreshIfDue(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val meta = readMeta()
        if (!force && indexFile.exists() && clock() - meta.at < REFRESH_MS) return@withContext false
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NuvioTV")
            .apply { meta.etag?.let { header("If-None-Match", it) } }
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 304 -> {
                    saveMeta(meta.etag, clock())
                    false
                }
                !response.isSuccessful -> {
                    Log.w(TAG, "Fribb list: HTTP ${response.code}, keeping the last index")
                    false
                }
                else -> {
                    val body = response.body ?: return@use false
                    writeIndex(body.source())
                    saveMeta(response.header("ETag"), clock())
                    Log.i(TAG, "Fribb list: index rebuilt")
                    true
                }
            }
        }
    }

    /** The entries a Calendar show can be found under, from the keys [animeLookupKeys] builds. */
    suspend fun entriesFor(tmdb: Int?, imdb: String?, contentId: String): List<AnimeMapRow> =
        lookup(animeLookupKeys(tmdb, imdb, contentId)).values.distinct()

    /** The TMDB show and season for a MyAnimeList id, when Fribb has one. */
    suspend fun tmdbForMal(mal: Int): Pair<Int, Int>? {
        val row = lookup(listOf("m:$mal"))["m:$mal"] ?: return null
        return row.tmdbTv?.let { it to (row.season ?: 1) }
    }

    /**
     * The row each of [keys] leads to, for the keys that have one. One pass over the index file: the `keys` part is read
     * first to find the rows wanted, then only those rows are parsed.
     */
    suspend fun lookup(keys: Collection<String>): Map<String, AnimeMapRow> = withContext(Dispatchers.IO) {
        val wanted = keys.toSet()
        if (wanted.isEmpty() || !indexFile.exists()) return@withContext emptyMap()
        val wantedKeysByRow = HashMap<Int, MutableList<String>>()
        val found = HashMap<String, AnimeMapRow>()
        indexFile.source().buffer().use { source ->
            val reader = JsonReader.of(source)
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "keys" -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val key = reader.nextName()
                            val row = reader.nextInt()
                            if (key in wanted) wantedKeysByRow.getOrPut(row) { ArrayList() } += key
                        }
                        reader.endObject()
                    }
                    "rows" -> {
                        reader.beginArray()
                        var index = 0
                        while (reader.hasNext()) {
                            val rowKeys = wantedKeysByRow[index]
                            if (rowKeys != null) {
                                val row = readIndexRow(reader)
                                rowKeys.forEach { found[it] = row }
                            } else {
                                reader.skipValue()
                            }
                            index++
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }
        found
    }

    /**
     * Builds the index from a stream of Fribb's list. The rows and the keys are written to two temporary files as the list
     * streams past, then joined into the index. The join happens on a side file, so an interrupted download leaves the
     * previous index untouched.
     */
    internal fun writeIndex(source: BufferedSource) {
        val rowsTmp = File(dir, "$INDEX_NAME.rows.tmp")
        val keysTmp = File(dir, "$INDEX_NAME.keys.tmp")
        val out = File(dir, "$INDEX_NAME.tmp")
        try {
            var rowCount = 0
            var keyCount = 0
            rowsTmp.sink().buffer().use { rows ->
                keysTmp.sink().buffer().use { keys ->
                    rows.writeUtf8("[")
                    parseFribbList(source) { row ->
                        if (rowCount > 0) rows.writeUtf8(",")
                        writeIndexRow(rows, row)
                        for (key in row.keys()) {
                            if (keyCount > 0) keys.writeUtf8(",")
                            keys.writeUtf8("\"$key\":$rowCount")
                            keyCount++
                        }
                        rowCount++
                    }
                    rows.writeUtf8("]")
                }
            }
            out.sink().buffer().use { sink ->
                sink.writeUtf8("{\"keys\":{")
                keysTmp.source().buffer().use { sink.writeAll(it) }
                sink.writeUtf8("},\"rows\":")
                rowsTmp.source().buffer().use { sink.writeAll(it) }
                sink.writeUtf8("}")
            }
            synchronized(lock) {
                if (!out.renameTo(indexFile)) {
                    indexFile.delete()
                    out.renameTo(indexFile)
                }
            }
        } finally {
            rowsTmp.delete()
            keysTmp.delete()
            out.delete()
        }
    }

    private data class Meta(val etag: String?, val at: Long)

    private fun readMeta(): Meta = runCatching {
        val o = JSONObject(metaFile.readText())
        Meta(etag = o.optString("etag").ifBlank { null }, at = o.optLong("at"))
    }.getOrDefault(Meta(etag = null, at = 0L))

    private fun saveMeta(etag: String?, at: Long) {
        runCatching {
            metaFile.writeText(JSONObject().put("etag", etag ?: "").put("at", at).toString())
        }
    }

    companion object {
        private const val TAG = "AnimeIds"
        const val FRIBB_URL = "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-full.json"
        private const val INDEX_NAME = "anime_ids.json"
        private const val META_NAME = "anime_ids_meta.json"
        private const val REFRESH_MS = 7L * 24 * 60 * 60 * 1000
    }
}
