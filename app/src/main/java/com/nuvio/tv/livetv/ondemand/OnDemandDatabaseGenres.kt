package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.GenreFileRow
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.TitlePick
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalize

/** Titles still waiting for genres that have a TMDB id, newest first. */
fun OnDemandDatabase.needingGenres(limit: Int): List<VodItem> =
    query("SELECT * FROM items WHERE genre IS NULL AND tmdb IS NOT NULL ORDER BY added DESC LIMIT $limit", arrayListOf())
fun OnDemandDatabase.countNeedingGenres(): Int =
    readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE genre IS NULL AND tmdb IS NOT NULL", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }
/** Marks a title as looked up even when no genres were found (so it isn't retried). */
fun OnDemandDatabase.setGenre(item: VodItem, genres: String) = mutateBrowseCache(" AND genre LIKE ?") {
    writableDatabase.execSQL(
        "UPDATE items SET genre = ? WHERE pl = ? AND kind = ? AND id = ? AND genre IS NULL",
        arrayOf(genres, item.playlistId, item.kind.key, item.id)
    )
}
/** Fills in genres from your addons' match, when the provider didn't send any. */
fun OnDemandDatabase.fillGenre(item: VodItem, genres: String) = mutateBrowseCache(" AND genre LIKE ?") {
    writableDatabase.execSQL(
        "UPDATE items SET genre = ? WHERE pl = ? AND kind = ? AND id = ? AND (genre IS NULL OR genre = '')",
        arrayOf(genres, item.playlistId, item.kind.key, item.id)
    )
}
/** Genres across a kind's catalog, most common first ("Action" 1,204…). */
fun OnDemandDatabase.genres(kind: VodKind): List<Pair<String, Int>> {
    val counts = HashMap<String, Int>()
    val display = HashMap<String, String>()
    readableDatabase.rawQuery("SELECT genre FROM items WHERE kind = ? AND genre IS NOT NULL AND genre != ''", arrayOf(kind.key)).use { c ->
        while (c.moveToNext()) {
            c.getString(0).split(',', '/', '|', '&', ';').map { it.trim() }.filter { it.length in 2..30 }.distinct().forEach { g ->
                val k = g.lowercase()
                counts[k] = (counts[k] ?: 0) + 1
                display.putIfAbsent(k, g.replaceFirstChar { ch -> ch.uppercase() })
            }
        }
    }
    return counts.entries.filter { it.value >= 3 }.sortedByDescending { it.value }.map { display[it.key]!! to it.value }
}

// ------------------------------------------------------------------ Tidy View's genres
/** Replaces the saved genre file with [rows] (read as they're written). */
fun OnDemandDatabase.replaceGenreFile(rows: Sequence<GenreFileRow>): Int {
    val db = writableDatabase
    var n = 0
    db.beginTransaction()
    try {
        db.execSQL("DROP INDEX IF EXISTS tidy_genres_tmdb")
        db.execSQL("DROP INDEX IF EXISTS tidy_genres_norm")
        db.delete("tidy_genres", null, null)
        val stmt = db.compileStatement("INSERT INTO tidy_genres (k, tmdb, norm, year, bits) VALUES (?,?,?,?,?)")
        fun add(r: GenreFileRow, title: String) {
            val norm = normalize(title)
            stmt.clearBindings()
            stmt.bindString(1, r.kind.key)
            stmt.bindString(2, r.tmdb)
            if (norm.isEmpty()) stmt.bindNull(3) else stmt.bindString(3, norm)
            r.year?.let { stmt.bindLong(4, it.toLong()) } ?: stmt.bindNull(4)
            stmt.bindLong(5, r.bits.toLong())
            stmt.executeInsert()
        }
        rows.forEach { r ->
            add(r, r.title)
            r.original?.takeIf { it.isNotBlank() && !it.equals(r.title, ignoreCase = true) }?.let { add(r, it) }
            n++
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_tmdb ON tidy_genres(k, tmdb)")
        db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_norm ON tidy_genres(k, norm)")
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    return n
}
fun OnDemandDatabase.hasGenreFile(): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM tidy_genres LIMIT 1", null).use { it.moveToFirst() }
/** Titles whose Tidy View genres aren't worked out yet (or only guessed, when [orGuessed]). */
fun OnDemandDatabase.needsTidyGenres(orGuessed: Boolean): Boolean {
    val guessed = if (orGuessed) " OR (tg & ${TidyGenres.GUESS}) != 0" else ""
    val open = readableDatabase.rawQuery("SELECT 1 FROM items WHERE tg IS NULL$guessed LIMIT 1", null).use { it.moveToFirst() }
    return open || hasMatchGenresToUse()
}
/** Guessed titles whose poster match (from your addons or TMDB) has saved genres to take instead. */
internal fun OnDemandDatabase.hasMatchGenresToUse(): Boolean =
    readableDatabase.rawQuery(
        "SELECT 1 FROM items JOIN $matchJoin WHERE (items.tg & ${TidyGenres.GUESS}) != 0 AND m.meta LIKE '%\"g\":[%' LIMIT 1", null
    ).use { it.moveToFirst() }
/**
 * Works out Tidy View's genres for every title that doesn't have them yet: from the genre
 * file by TMDB id, else by the same name within a year; titles the file doesn't have (or with
 * no file yet) from the provider's genre text and the name of their group, marked as guessed
 * so a genre file can replace them. A few seconds even for a big catalog. Returns titles done.
 */
fun OnDemandDatabase.tagTidyGenres(): Int = mutateBrowseCache {
    val db = writableDatabase
    var done = 0
    val open = "(tg IS NULL OR (tg & ${TidyGenres.GUESS}) != 0)"
    val hasFile = hasGenreFile()
    db.beginTransaction()
    try {
        if (hasFile) {
            done += db.compileStatement(
                """UPDATE items SET tg = (SELECT g.bits FROM tidy_genres g WHERE g.k = items.kind AND g.tmdb = items.tmdb LIMIT 1)
                   WHERE $open AND tmdb IS NOT NULL AND tmdb != ''
                   AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND g.tmdb = items.tmdb)"""
            ).use { it.executeUpdateDelete() }
            val sameName = """g.k = items.kind AND g.norm = items.norm
                   AND (items.year IS NULL OR g.year IS NULL OR g.year BETWEEN items.year - 1 AND items.year + 1)"""
            done += db.compileStatement(
                """UPDATE items SET tg = (SELECT g.bits FROM tidy_genres g WHERE $sameName ORDER BY g.year IS NULL LIMIT 1)
                   WHERE $open AND norm != '' AND EXISTS (SELECT 1 FROM tidy_genres g WHERE $sameName)"""
            ).use { it.executeUpdateDelete() }
        }
        // Titles already matched for their poster (your addons or TMDB) carry real genres.
        val fromMatch = ArrayList<Pair<Long, Int>>()
        db.rawQuery(
            "SELECT items.rowid, m.meta FROM items JOIN $matchJoin WHERE (items.tg IS NULL OR (items.tg & ${TidyGenres.GUESS}) != 0) AND m.meta LIKE '%\"g\":[%'", null
        ).use { c ->
            while (c.moveToNext()) {
                val genres = runCatching { org.json.JSONObject(c.getString(1)).optJSONArray("g") }.getOrNull() ?: continue
                val bits = TidyGenres.fromText((0 until genres.length()).joinToString(", ") { genres.optString(it) })
                if (bits != 0) fromMatch += c.getLong(0) to bits
            }
        }
        if (fromMatch.isNotEmpty()) {
            val set = db.compileStatement("UPDATE items SET tg = ? WHERE rowid = ?")
            for ((row, bits) in fromMatch) {
                set.clearBindings(); set.bindLong(1, bits.toLong()); set.bindLong(2, row)
                done += set.executeUpdateDelete()
            }
            set.close()
        }
        // The rest: the provider's genre text and the group's name, once per group and text.
        val groups = HashMap<String, String>()
        db.rawQuery("SELECT pl, kind, id, name FROM categories", null).use { c ->
            while (c.moveToNext()) groups["${c.getString(0)}|${c.getString(1)}|${c.getString(2)}"] = c.getString(3)
        }
        val update = db.compileStatement(
            "UPDATE items SET tg = ? WHERE tg IS NULL AND pl = ? AND kind = ? AND cat = ? AND IFNULL(genre, '') = ?"
        )
        // Read first, then written (a list being read mustn't change under it).
        val todo = ArrayList<Array<String>>()
        db.rawQuery("SELECT DISTINCT pl, kind, cat, IFNULL(genre, '') FROM items WHERE tg IS NULL", null).use { c ->
            while (c.moveToNext()) todo += arrayOf(c.getString(0), c.getString(1), c.getString(2), c.getString(3))
        }
        val fromGroup = HashMap<String, Int>()
        for ((pl, kind, cat, genre) in todo) {
            var bits = TidyGenres.fromText(genre)
            if (bits == 0) bits = fromGroup.getOrPut("$pl|$kind|$cat") { TidyGenres.fromText(groups["$pl|$kind|$cat"]) }
            update.clearBindings()
            update.bindLong(1, (bits or TidyGenres.GUESS).toLong())
            update.bindString(2, pl); update.bindString(3, kind); update.bindString(4, cat); update.bindString(5, genre)
            done += update.executeUpdateDelete()
        }
        update.close()
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    done
}
/**
 * How many titles of [kind] are in each of [TidyGenres.ALL] (by bit), and in none ([TidyGenres.ALL].size):
 * with the same playlist, hidden groups and language as the folders' own lists.
 */
fun OnDemandDatabase.tidyGenreCounts(kind: VodKind, excludeCategories: Set<String>, playlist: String?, hideForeign: Boolean): IntArray {
    val out = IntArray(TidyGenres.ALL.size + 1)
    val where = StringBuilder("kind = ?")
    val args = arrayListOf(kind.key)
    if (hideForeign) where.append(" AND fl IS NULL")
    if (playlist != null) { where.append(" AND pl = ?"); args += playlist }
    excludeCategories.sorted().forEach { uid ->
        val parts = uid.split(':', limit = 3)
        if (parts.size == 3 && parts[0] == kind.key) {
            where.append(" AND NOT (pl = ? AND cat = ?)")
            args += parts[1]; args += parts[2]
        }
    }
    where.append(" AND IFNULL(ad, 0) = 0")
    readableDatabase.rawQuery("SELECT IFNULL(tg, 0), COUNT(*) FROM items WHERE $where GROUP BY tg", args.toTypedArray()).use { c ->
        while (c.moveToNext()) {
            val tg = c.getInt(0); val n = c.getInt(1)
            if (tg and TidyGenres.ANY == 0) out[TidyGenres.ALL.size] += n
            else TidyGenres.ALL.forEach { g -> if (tg and g.mask != 0) out[g.bit] += n }
        }
    }
    return out
}
/**
 * Marks this week's trending titles of [kind] with their place (1st, 2nd…), for genre rows that
 * start with what's trending: every copy, by TMDB id, else the same name within a year.
 */
fun OnDemandDatabase.setTrendRanks(kind: VodKind, picks: List<TitlePick>) = mutateBrowseCache {
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.execSQL("UPDATE items SET tr = NULL WHERE kind = ? AND tr IS NOT NULL", arrayOf(kind.key))
        val byTmdb = db.compileStatement("UPDATE items SET tr = ? WHERE kind = ? AND tmdb = ? AND tr IS NULL")
        val byName = db.compileStatement(
            "UPDATE items SET tr = ? WHERE kind = ? AND norm = ? AND tr IS NULL AND (tmdb IS NULL OR tmdb = '') AND (year IS NULL OR year BETWEEN ? AND ?)"
        )
        picks.forEachIndexed { i, p ->
            p.tmdbId?.takeIf { it.isNotBlank() }?.let { id ->
                byTmdb.clearBindings(); byTmdb.bindLong(1, i.toLong()); byTmdb.bindString(2, kind.key); byTmdb.bindString(3, id)
                byTmdb.executeUpdateDelete()
            }
            val norm = normalize(p.title)
            if (norm.isNotEmpty()) {
                val y = p.year
                byName.clearBindings(); byName.bindLong(1, i.toLong()); byName.bindString(2, kind.key); byName.bindString(3, norm)
                byName.bindLong(4, ((y ?: 0) - 1).toLong()); byName.bindLong(5, (if (y == null) 9999 else y + 1).toLong())
                byName.executeUpdateDelete()
            }
        }
        byTmdb.close(); byName.close()
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}
