package com.nuvio.tv.livetv.calendar

import com.squareup.moshi.JsonReader
import okio.BufferedSink
import okio.BufferedSource

/**
 * One entry of Fribb's anime-list: the ids a show has on each anime site, and where its TMDB and IMDb
 * ids come from. Anything missing is null (or empty for [imdbIds]).
 *
 * [season] and [offset] are the TMDB numbering: a show's AniList episode N is TMDB episode N + [offset]
 * within TMDB [season]. The offset is taken from Fribb's `episode_offset`, which the repo does not document,
 * so it is checked against real split-cour shows before it is relied on (see AnimeIdMap).
 */
internal data class AnimeMapRow(
    val anidb: Long?,
    val anilist: Long?,
    val mal: Long?,
    val kitsu: Long?,
    val tmdbTv: Int?,
    val tmdbMovie: Int?,
    val imdbIds: List<String>,
    val season: Int?,
    val offset: Int,
) {
    /** The first IMDb id, which is what the Calendar shows and looks up. */
    val imdb: String? get() = imdbIds.firstOrNull()

    /** Every key this entry can be found under, in the form [animeLookupKeys] builds. */
    fun keys(): List<String> = buildList {
        anilist?.let { add("a:$it") }
        mal?.let { add("m:$it") }
        kitsu?.let { add("k:$it") }
        anidb?.let { add("d:$it") }
        tmdbTv?.let { add("t:$it") }
        tmdbMovie?.let { add("v:$it") }
        imdbIds.forEach { add("i:$it") }
    }
}

/**
 * Reads Fribb's anime-list (a JSON array) one entry at a time, so the whole 7.5 MB file is never held in memory.
 * Entries with no id at all are skipped. Every other entry is kept, not only those with an AniList id: a Kitsu
 * or MAL title still needs its TMDB link to find its trailer and its episodes.
 */
internal fun parseFribbList(source: BufferedSource, onRow: (AnimeMapRow) -> Unit) {
    val reader = JsonReader.of(source)
    reader.beginArray()
    while (reader.hasNext()) {
        readEntry(reader)?.let(onRow)
    }
    reader.endArray()
}

private fun readEntry(reader: JsonReader): AnimeMapRow? {
    if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
        reader.skipValue()
        return null
    }
    var anidb: Long? = null
    var anilist: Long? = null
    var mal: Long? = null
    var kitsu: Long? = null
    var tmdbTv: Int? = null
    var tmdbMovie: Int? = null
    var imdbIds: List<String> = emptyList()
    var season: Map<String, Long> = emptyMap()
    var offset: Map<String, Long> = emptyMap()
    reader.beginObject()
    while (reader.hasNext()) {
        when (reader.nextName()) {
            "anidb_id" -> anidb = reader.nextLongOrNull()
            "anilist_id" -> anilist = reader.nextLongOrNull()
            "mal_id" -> mal = reader.nextLongOrNull()
            "kitsu_id" -> kitsu = reader.nextLongOrNull()
            "imdb_id" -> imdbIds = reader.readStringList()
            "themoviedb_id" -> {
                val ids = reader.readNumberObject()
                tmdbTv = ids["tv"]?.toInt()
                tmdbMovie = ids["movie"]?.toInt()
            }
            "season" -> season = reader.readNumberObject()
            "episode_offset" -> offset = reader.readNumberObject()
            else -> reader.skipValue()
        }
    }
    reader.endObject()
    if (anidb == null && anilist == null && mal == null && kitsu == null &&
        tmdbTv == null && tmdbMovie == null && imdbIds.isEmpty()
    ) return null
    return AnimeMapRow(
        anidb = anidb,
        anilist = anilist,
        mal = mal,
        kitsu = kitsu,
        tmdbTv = tmdbTv,
        tmdbMovie = tmdbMovie,
        imdbIds = imdbIds,
        // TMDB's numbering first, TheTVDB's when TMDB has none.
        season = (season["tmdb"] ?: season["tvdb"])?.toInt(),
        offset = (offset["tmdb"] ?: offset["tvdb"] ?: 0L).toInt(),
    )
}

/**
 * One row of the on-device index, as a JSON array: anidb, anilist, mal, kitsu, tmdb tv, tmdb movie, season, offset,
 * then the IMDb ids. Numbers are null when unknown. Written by [writeIndexRow] and read back by [readIndexRow].
 */
internal fun writeIndexRow(sink: BufferedSink, row: AnimeMapRow) {
    sink.writeUtf8("[")
    listOf(
        row.anidb,
        row.anilist,
        row.mal,
        row.kitsu,
        row.tmdbTv?.toLong(),
        row.tmdbMovie?.toLong(),
        row.season?.toLong(),
        row.offset.toLong(),
    ).forEach { value -> sink.writeUtf8(value?.toString() ?: "null").writeUtf8(",") }
    // IMDb ids are letters and digits only, so they need no escaping; anything else is dropped.
    val imdb = row.imdbIds.filter { id -> id.isNotEmpty() && id.all { it.isLetterOrDigit() } }
    sink.writeUtf8("[").writeUtf8(imdb.joinToString(",") { "\"$it\"" }).writeUtf8("]]")
}

internal fun readIndexRow(reader: JsonReader): AnimeMapRow {
    reader.beginArray()
    val anidb = reader.nextLongOrNull()
    val anilist = reader.nextLongOrNull()
    val mal = reader.nextLongOrNull()
    val kitsu = reader.nextLongOrNull()
    val tmdbTv = reader.nextLongOrNull()?.toInt()
    val tmdbMovie = reader.nextLongOrNull()?.toInt()
    val season = reader.nextLongOrNull()?.toInt()
    val offset = reader.nextLongOrNull()?.toInt() ?: 0
    val imdbIds = reader.readStringList()
    reader.endArray()
    return AnimeMapRow(anidb, anilist, mal, kitsu, tmdbTv, tmdbMovie, imdbIds, season, offset)
}

/** A number, or null for a JSON null; anything else (a string, an object) is skipped and read as null. */
internal fun JsonReader.nextLongOrNull(): Long? = when (peek()) {
    JsonReader.Token.NUMBER -> nextLong()
    JsonReader.Token.STRING -> nextString().toLongOrNull()
    JsonReader.Token.NULL -> {
        nextNull<Any>()
        null
    }
    else -> {
        skipValue()
        null
    }
}

/** IMDb ids come as one string or as a list of them. */
internal fun JsonReader.readStringList(): List<String> = when (peek()) {
    JsonReader.Token.STRING -> listOf(nextString())
    JsonReader.Token.BEGIN_ARRAY -> {
        val out = ArrayList<String>()
        beginArray()
        while (hasNext()) {
            if (peek() == JsonReader.Token.STRING) out += nextString() else skipValue()
        }
        endArray()
        out
    }
    else -> {
        skipValue()
        emptyList()
    }
}

/** An object of numbers such as `{"tv": 26209}` or `{"tmdb": 1, "tvdb": 1}`. Anything else is read as empty. */
private fun JsonReader.readNumberObject(): Map<String, Long> {
    if (peek() != JsonReader.Token.BEGIN_OBJECT) {
        skipValue()
        return emptyMap()
    }
    val out = HashMap<String, Long>()
    beginObject()
    while (hasNext()) {
        val name = nextName()
        nextLongOrNull()?.let { out[name] = it }
    }
    endObject()
    return out
}

/**
 * The index keys to look a Calendar show up by: its TMDB id (`t:`), its IMDb id (`i:`) and any anime-addon id in its
 * content id. An addon id such as `kitsu:265:3` is read as the Kitsu id 265; the number after it is an episode and is ignored.
 */
internal fun animeLookupKeys(tmdb: Int?, imdb: String?, contentId: String): List<String> = buildList {
    tmdb?.let { add("t:$it") }
    imdb?.takeIf { it.startsWith("tt") }?.let { add("i:$it") }
    animeAddonKey(contentId)?.let { add(it) }
}

/** The index key for an anime-addon content id ("kitsu:265", "mal:290", "anilist:290", "anidb:1"), or null for any other. */
internal fun animeAddonKey(contentId: String): String? {
    val parts = contentId.split(':')
    if (parts.size < 2) return null
    val number = parts[1].toLongOrNull() ?: return null
    val letter = when (parts[0].lowercase()) {
        "kitsu" -> "k"
        "mal" -> "m"
        "anilist" -> "a"
        "anidb" -> "d"
        else -> return null
    }
    return "$letter:$number"
}

/** Whether a content id names a show on an anime addon, so it has no IMDb or TMDB id of its own. */
internal fun isAnimeContentId(contentId: String): Boolean = animeAddonKey(contentId) != null
