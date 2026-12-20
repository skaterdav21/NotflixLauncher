package com.nuvio.tv.livetv.ondemand

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.isForeignLanguage
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.languageKey
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.latestYear
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalize
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.releaseYearInName
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.yearInTitle

/** Keep only the mutation/version bookkeeping under the cache monitor, never SQLite I/O. */
internal inline fun <T> OnDemandDatabase.mutateBrowseCache(affectedClause: String? = null, block: () -> T): T {
    browseCache.beginMutation()
    return try { block() } finally { browseCache.endMutation(affectedClause) }
}
internal inline fun OnDemandDatabase.browseTransaction(db: SQLiteDatabase, affectedClause: String? = null, block: () -> Unit) =
    mutateBrowseCache(affectedClause) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
internal fun OnDemandDatabase.createTidyGenreTable(db: SQLiteDatabase) {
    // nuvio-data's genre file: k = kind key, tmdb = TMDB id, norm = [normalize]d title (one row
    // per title, a second for its original title), bits = [TidyGenres] bits.
    db.execSQL("CREATE TABLE IF NOT EXISTS tidy_genres (k TEXT NOT NULL, tmdb TEXT NOT NULL, norm TEXT, year INTEGER, bits INTEGER NOT NULL)")
    db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_tmdb ON tidy_genres(k, tmdb)")
    db.execSQL("CREATE INDEX IF NOT EXISTS tidy_genres_norm ON tidy_genres(k, norm)")
}
internal fun OnDemandDatabase.createMatchTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS matches (uid TEXT PRIMARY KEY, meta TEXT NOT NULL, detailed INTEGER NOT NULL DEFAULT 0)")
}
internal fun OnDemandDatabase.createLanguageTable(db: SQLiteDatabase) {
    // k: the title's key ([languageKey]); lang: its original language ("en", "fr"…), or "" when
    // TMDB didn't know it (asked again after a month).
    db.execSQL("CREATE TABLE IF NOT EXISTS langs (k TEXT PRIMARY KEY, lang TEXT NOT NULL, checked INTEGER NOT NULL)")
}

// ------------------------------------------------------------------ saved addon matches
/** Saved matches (see [VodMatchJson]) for these titles, by uid, with whether they're complete. */
fun OnDemandDatabase.savedMatches(uids: Collection<String>): Map<String, Pair<String, Boolean>> {
    if (uids.isEmpty()) return emptyMap()
    val out = HashMap<String, Pair<String, Boolean>>()
    uids.distinct().chunked(400).forEach { part ->
        readableDatabase.rawQuery(
            "SELECT uid, meta, detailed FROM matches WHERE uid IN (${part.joinToString(",") { "?" }})",
            part.toTypedArray()
        ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getString(1) to (c.getInt(2) != 0) }
    }
    return out
}
fun OnDemandDatabase.saveMatch(uid: String, meta: String, detailed: Boolean) {
    writableDatabase.insertWithOnConflict("matches", null, ContentValues().apply {
        put("uid", uid); put("meta", meta); put("detailed", if (detailed) 1 else 0)
    }, SQLiteDatabase.CONFLICT_REPLACE)
}

// ------------------------------------------------------------------ original languages
/**
 * Titles not checked yet (or not found a month ago), one per title: titles set aside only on a
 * guess (a language group or label) first, so an English one among them comes back quickly,
 * then the newest.
 */
fun OnDemandDatabase.needingLanguage(limit: Int, retryBefore: Long): List<VodItem> =
    query(
        "SELECT * FROM items WHERE (fl IS NULL OR fl = $FL_GUESS) AND NOT EXISTS (SELECT 1 FROM langs l WHERE l.k = items.kind || $DUP_KEY AND (l.lang != '' OR l.checked > ?)) " +
            "GROUP BY items.kind || $DUP_KEY ORDER BY MAX(IFNULL(fl, 0)) DESC, MAX(added) DESC LIMIT $limit",
        arrayListOf(retryBefore.toString())
    )
/** Which of these keys already have an answer (any language; "" counts only if recent). */
fun OnDemandDatabase.knownLanguages(keys: Collection<String>, retryBefore: Long): Set<String> {
    if (keys.isEmpty()) return emptySet()
    val out = HashSet<String>()
    keys.distinct().chunked(400).forEach { part ->
        readableDatabase.rawQuery(
            "SELECT k FROM langs WHERE (lang != '' OR checked > ?) AND k IN (${part.joinToString(",") { "?" }})",
            (listOf(retryBefore.toString()) + part).toTypedArray()
        ).use { c -> while (c.moveToNext()) out += c.getString(0) }
    }
    return out
}
/**
 * Saves original languages ([languageKey] to "en", "fr"…, or "" for unknown) and marks every
 * copy of a title in another language, so lists leave it out from now on; an English title
 * set aside on a guess (its group or label) is put back. Returns how many titles changed.
 */
fun OnDemandDatabase.saveLanguages(found: Map<String, String>): Int {
    if (found.isEmpty()) return 0
    val db = writableDatabase
    val now = System.currentTimeMillis()
    var marked = 0
    browseTransaction(db, " AND fl IS NULL") {
        val put = db.compileStatement("INSERT OR REPLACE INTO langs (k, lang, checked) VALUES (?,?,?)")
        // Another language: marked for sure (a guess becomes certain). English: a guess is undone.
        val markTmdb = db.compileStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND tmdb = ?")
        val markName = db.compileStatement("UPDATE items SET fl = $FL_SURE WHERE (fl IS NULL OR fl = $FL_GUESS) AND kind = ? AND norm = ? AND items.kind || $DUP_KEY = ?")
        val backTmdb = db.compileStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND tmdb = ?")
        val backName = db.compileStatement("UPDATE items SET fl = NULL WHERE fl = $FL_GUESS AND kind = ? AND norm = ? AND items.kind || $DUP_KEY = ?")
        for ((k, lang) in found) {
            put.clearBindings(); put.bindString(1, k); put.bindString(2, lang); put.bindLong(3, now); put.executeInsert()
            val foreign = isForeignLanguage(lang)
            if (!foreign && !lang.equals("en", ignoreCase = true)) continue
            val kind = if (k.startsWith(VodKind.SERIES.key)) VodKind.SERIES.key else VodKind.MOVIE.key
            val rest = k.removePrefix(kind)
            if (rest.startsWith("t")) {
                val stmt = if (foreign) markTmdb else backTmdb
                stmt.clearBindings(); stmt.bindString(1, kind); stmt.bindString(2, rest.substring(1))
                marked += stmt.executeUpdateDelete()
            } else if (rest.startsWith("n")) {
                val norm = rest.substring(1).substringBeforeLast('|')
                val stmt = if (foreign) markName else backName
                stmt.clearBindings(); stmt.bindString(1, kind); stmt.bindString(2, norm); stmt.bindString(3, k)
                marked += stmt.executeUpdateDelete()
            }
        }
    }
    return marked
}
/**
 * Marks one provider's titles that are in another language: from saved languages, from its
 * group names ("FR | Films", "Bollywood") and from its own title labels ("DE - …"). Run after
 * every import (an import writes changed titles afresh, without their mark).
 */
fun OnDemandDatabase.markForeign(playlistId: String) {
    val db = writableDatabase
    browseTransaction(db, " AND fl IS NULL") {
        db.execSQL(
            "UPDATE items SET fl = $FL_SURE WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS) AND items.kind || $DUP_KEY IN (SELECT k FROM langs WHERE lang != '' AND lang != 'en')",
            arrayOf(playlistId)
        )
        val foreignGroups = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT kind, id, name FROM categories WHERE pl = ?", arrayOf(playlistId)).use { c ->
            while (c.moveToNext()) if (VodLanguageTags.groupIsForeign(c.getString(2))) foreignGroups += c.getString(0) to c.getString(1)
        }
        foreignGroups.forEach { (kind, cat) ->
            // Only a guess: a group can hold the odd English title (an Australian film in "Netflix Asia").
            db.execSQL("UPDATE items SET fl = $FL_GUESS WHERE pl = ? AND kind = ? AND cat = ? AND fl IS NULL", arrayOf(playlistId, kind, cat))
        }
        run {
            val rows = ArrayList<Pair<Long, Int>>()
            db.rawQuery("SELECT rowid, name, fl FROM items WHERE pl = ? AND (fl IS NULL OR fl = $FL_GUESS)", arrayOf(playlistId)).use { c ->
                while (c.moveToNext()) {
                    val signal = VodLanguageTags.titleSignal(c.getString(1))
                    val current = if (c.isNull(2)) 0 else c.getInt(2)
                    if (signal == VodLanguageTags.SURE || (signal == VodLanguageTags.GUESS && current == 0)) rows += c.getLong(0) to signal
                }
            }
            if (rows.isNotEmpty()) {
                val stmt = db.compileStatement("UPDATE items SET fl = ? WHERE rowid = ?")
                rows.forEach { (id, fl) -> stmt.clearBindings(); stmt.bindLong(1, fl.toLong()); stmt.bindLong(2, id); stmt.executeUpdateDelete() }
            }
        }
        // Guesses TMDB has already said are English stay on the lists.
        db.execSQL(
            "UPDATE items SET fl = NULL WHERE pl = ? AND fl = $FL_GUESS AND items.kind || $DUP_KEY IN (SELECT k FROM langs WHERE lang = 'en')",
            arrayOf(playlistId)
        )
    }
}
/** Every provider's titles, as [markForeign] (when the setting is switched on). */
fun OnDemandDatabase.markForeignAll() {
    val ids = ArrayList<String>()
    readableDatabase.rawQuery("SELECT DISTINCT pl FROM categories", null).use { c -> while (c.moveToNext()) ids += c.getString(0) }
    ids.forEach { runCatching { markForeign(it) } }
}
internal fun OnDemandDatabase.fixYearsFromNames(db: SQLiteDatabase) {
    val firstAny = Regex("(19|20)\\d{2}")
    val fixes = ArrayList<Pair<Long, Int?>>()
    db.rawQuery("SELECT rowid, name, year FROM items WHERE year IS NOT NULL", null).use { c ->
        while (c.moveToNext()) {
            val name = c.getString(1) ?: continue
            val year = c.getInt(2)
            val fromNameBefore = setOfNotNull(
                firstAny.find(name)?.value?.toIntOrNull(),
                yearInTitle(name)
            )
            val proper = releaseYearInName(name)
            // Only years that came from the title: a year the provider sent is left alone.
            if (year in fromNameBefore && proper != year) fixes += c.getLong(0) to proper
            else if (year > latestYear()) fixes += c.getLong(0) to proper
        }
    }
    if (fixes.isEmpty()) return
    browseTransaction(db) {
        val stmt = db.compileStatement("UPDATE items SET year = ? WHERE rowid = ?")
        fixes.forEach { (rowid, y) ->
            stmt.clearBindings()
            if (y == null) stmt.bindNull(1) else stmt.bindLong(1, y.toLong())
            stmt.bindLong(2, rowid)
            stmt.executeUpdateDelete()
        }
    }
}
/**
 * Titles with no release year, given the year in their name ("Movie (2019)", "Movie 2019").
 * Many providers send an empty year field, and the year in the name was never tried after
 * an empty one, so Newest and Oldest Release had nothing to sort by. Returns how many.
 */
/** Gives back space left empty by removed titles (see SqliteCompact). */
fun OnDemandDatabase.compact(): Long = mutateBrowseCache {
    // VACUUM can renumber rowids: this table's primary key is text, not INTEGER.
    com.nuvio.tv.livetv.data.SqliteCompact.compactIfWasteful(writableDatabase, "On Demand")
}
fun OnDemandDatabase.fillMissingYears(): Int {
    if (yearsFilledMark.exists()) return 0
    val n = fillMissingYearsOnce()
    runCatching { yearsFilledMark.createNewFile() }
    return n
}
internal fun OnDemandDatabase.fillMissingYearsOnce(): Int {
    val db = writableDatabase
    val found = ArrayList<Pair<Long, Int>>()
    db.rawQuery("SELECT rowid, name FROM items WHERE year IS NULL", null).use { c ->
        while (c.moveToNext()) {
            val y = releaseYearInName(c.getString(1) ?: continue) ?: continue
            found += c.getLong(0) to y
        }
    }
    if (found.isEmpty()) return 0
    browseTransaction(db) {
        val stmt = db.compileStatement("UPDATE items SET year = ? WHERE rowid = ?")
        found.forEach { (rowid, y) ->
            stmt.clearBindings(); stmt.bindLong(1, y.toLong()); stmt.bindLong(2, rowid); stmt.executeUpdateDelete()
        }
    }
    return found.size
}
