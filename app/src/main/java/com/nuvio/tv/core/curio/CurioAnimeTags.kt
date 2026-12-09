package com.nuvio.tv.core.curio

import android.content.Context
import com.nuvio.tv.livetv.data.ForkHttp
import com.squareup.moshi.JsonReader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Genre tags per Kitsu anime, from the anime-offline-database weekly release.
 *
 * That database is under the ODbL, which requires attribution: https://github.com/cedya77/anime-offline-database
 *
 * Only titles with a Kitsu id are kept, one line each on the TV: "<kitsuId>\t<tag>|<tag>". The release is streamed,
 * so its 60 MB JSON is never held in memory. Refreshed at most weekly; a failed refresh keeps the last file.
 */
@Singleton
class CurioAnimeTags @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dir = File(context.filesDir, "curio").apply { mkdirs() }
    private val file = File(dir, FILE_NAME)
    private val metaFile = File(dir, META_NAME)
    private val http = ForkHttp.builder()
        .followRedirects(true)
        .build()

    /** Downloads the release when the stored copy is older than a week. Returns true when the file was rebuilt. */
    suspend fun refreshIfDue(): Boolean = withContext(Dispatchers.IO) {
        val at = runCatching { metaFile.readText().trim().toLong() }.getOrDefault(0L)
        if (file.exists() && System.currentTimeMillis() - at < REFRESH_MS) return@withContext false
        val request = Request.Builder().url(RELEASE_URL).header("User-Agent", "NuvioTV").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use false
            val body = response.body ?: return@use false
            write(body.source())
            metaFile.writeText(System.currentTimeMillis().toString())
            true
        }
    }

    /** The tags of each Kitsu id in [kitsuIds] that the file has, keyed by the id as a string. One pass over the file. */
    suspend fun tagsFor(kitsuIds: Collection<String>): Map<String, List<String>> = withContext(Dispatchers.IO) {
        val wanted = kitsuIds.toSet()
        if (wanted.isEmpty() || !file.exists()) return@withContext emptyMap()
        val out = HashMap<String, List<String>>()
        file.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEach
                val id = line.substring(0, tab)
                if (id in wanted) out[id] = line.substring(tab + 1).split('|')
            }
        }
        out
    }

    private fun write(source: okio.BufferedSource) {
        val tmp = File(dir, "$FILE_NAME.tmp")
        tmp.delete()
        try {
            tmp.sink().buffer().use { sink ->
                val reader = JsonReader.of(source)
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() == "data") {
                        reader.beginArray()
                        while (reader.hasNext()) writeEntry(reader, sink)
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                reader.endObject()
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } finally {
            tmp.delete()
        }
    }

    /** One entry: its Kitsu id from its sources, and its tags. Entries with no Kitsu id or no tags are skipped. */
    private fun writeEntry(reader: JsonReader, sink: okio.BufferedSink) {
        var kitsuId: String? = null
        var tags: List<String> = emptyList()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "sources" -> kitsuId = readStrings(reader).firstNotNullOfOrNull { KITSU_SOURCE.find(it)?.groupValues?.get(1) }
                "tags" -> tags = readStrings(reader).map { it.trim().lowercase() }.filter { it.isNotEmpty() && '|' !in it && '\t' !in it }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        if (kitsuId != null && tags.isNotEmpty()) {
            sink.writeUtf8("$kitsuId\t${tags.distinct().joinToString("|")}\n")
        }
    }

    private fun readStrings(reader: JsonReader): List<String> {
        if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
            reader.skipValue()
            return emptyList()
        }
        val out = ArrayList<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonReader.Token.STRING) out += reader.nextString() else reader.skipValue()
        }
        reader.endArray()
        return out
    }

    private companion object {
        const val RELEASE_URL = "https://github.com/cedya77/anime-offline-database/releases/latest/download/anime-offline-database-minified.json"
        const val FILE_NAME = "anime_tags.tsv"
        const val META_NAME = "anime_tags_meta.txt"
        const val REFRESH_MS = 7L * 24 * 60 * 60 * 1000
        val KITSU_SOURCE = Regex("""kitsu\.(?:app|io)/anime/(\d+)""")
    }
}
