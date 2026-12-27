package com.nuvio.tv.livetv.ondemand

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.displayTitle
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.knownPrefixes
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.leadingSegment

internal fun OnDemandDatabase.createPrefixTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS prefixes (pl TEXT NOT NULL, prefix TEXT NOT NULL, PRIMARY KEY (pl, prefix))")
}

// ------------------------------------------------------------------ provider title tags
/**
 * Works out a provider's own title tags from its catalog: a short bit before " - ", " | "
 * or ": " that starts many titles ("4K-D+ - Toy Story 5", "4k-NF - Roommates", "EN - …")
 * is a tag, not part of the name. Every provider labels things its own way, so this is
 * learned rather than listed.
 */
fun OnDemandDatabase.learnPrefixes(playlistId: String) {
    val before = savedPrefixes()
    val counts = HashMap<String, Int>()
    var total = 0
    readableDatabase.rawQuery("SELECT name FROM items WHERE pl = ?", arrayOf(playlistId)).use { c ->
        while (c.moveToNext()) {
            total++
            leadingSegment(c.getString(0))?.let { counts[it] = (counts[it] ?: 0) + 1 }
        }
    }
    val threshold = maxOf(15, total / 500)
    val learned = counts.filter { (seg, n) -> n >= threshold && seg.split(' ').size <= 4 }.keys
    val db = writableDatabase
    db.beginTransaction()
    try {
        db.delete("prefixes", "pl = ?", arrayOf(playlistId))
        learned.forEach { p ->
            db.insertWithOnConflict("prefixes", null, ContentValues().apply { put("pl", playlistId); put("prefix", p) },
                SQLiteDatabase.CONFLICT_IGNORE)
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    loadPrefixes()
    // Titles are cleaned with these tags, so their keys change with them.
    val after = savedPrefixes()
    forgetTitleKeys((before - after) + (after - before))
}
fun OnDemandDatabase.hasLearnedPrefixes(playlistId: String): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM prefixes WHERE pl = ? LIMIT 1", arrayOf(playlistId)).use { it.moveToFirst() }
/** Loads every provider's learned tags into memory (used by [displayTitle]). */
fun OnDemandDatabase.loadPrefixes() {
    val saved = runCatching { savedPrefixes() }
    knownPrefixes = saved.getOrDefault(emptySet())
    prefixesLoaded = saved.isSuccess
}
/** The learned tags, loaded now if start-up hasn't yet (the first look-up can come before it). */
internal fun OnDemandDatabase.ensurePrefixes() {
    if (!prefixesLoaded) loadPrefixes()
}
private fun OnDemandDatabase.savedPrefixes(): Set<String> {
    val set = HashSet<String>()
    readableDatabase.rawQuery("SELECT prefix FROM prefixes", null).use { c -> while (c.moveToNext()) set += c.getString(0) }
    return set
}
internal fun OnDemandDatabase.createPosterFixTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS poster_fix (uid TEXT PRIMARY KEY, title TEXT NOT NULL, year INTEGER)")
}
/** The name (and year) you typed for a title with "Fix poster", if any. */
fun OnDemandDatabase.posterFix(uid: String): Pair<String, Int?>? =
    readableDatabase.rawQuery("SELECT title, year FROM poster_fix WHERE uid = ?", arrayOf(uid)).use { c ->
        if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) null else c.getInt(1)) else null
    }
/** Sets (or with a blank [title], clears) a title's "Fix poster" name, and forgets its old poster. */
fun OnDemandDatabase.setPosterFix(uid: String, title: String, year: Int?) {
    val db = writableDatabase
    if (title.isBlank()) db.delete("poster_fix", "uid = ?", arrayOf(uid))
    else db.insertWithOnConflict("poster_fix", null, ContentValues().apply {
        put("uid", uid); put("title", title.trim()); if (year != null) put("year", year) else putNull("year")
    }, SQLiteDatabase.CONFLICT_REPLACE)
    db.delete("posters", "uid = ?", arrayOf(uid))
    db.delete("matches", "uid = ?", arrayOf(uid))
}
internal fun OnDemandDatabase.createPosterTable(db: SQLiteDatabase) {
    db.execSQL("CREATE TABLE IF NOT EXISTS posters (uid TEXT PRIMARY KEY, poster TEXT, checked INTEGER NOT NULL, title TEXT)")
}

// ------------------------------------------------------------------ poster cache
/**
 * Posters found in your addons, remembered between app starts so On Demand doesn't look
 * them up again every time. An empty value means "none of your addons had it" (retried
 * after a week).
 */
fun OnDemandDatabase.cachedPoster(uid: String): Pair<String, Long>? =
    readableDatabase.rawQuery("SELECT poster, checked FROM posters WHERE uid = ?", arrayOf(uid)).use { c ->
        if (c.moveToFirst()) (c.getString(0) ?: "") to c.getLong(1) else null
    }
fun OnDemandDatabase.cachePoster(uid: String, poster: String?, title: String? = null) {
    writableDatabase.insertWithOnConflict("posters", null, ContentValues().apply {
        put("uid", uid); put("poster", poster ?: ""); put("checked", System.currentTimeMillis())
        if (title != null) put("title", title)
    }, SQLiteDatabase.CONFLICT_REPLACE)
}
fun OnDemandDatabase.cachedPosters(uids: Collection<String>): Map<String, String> {
    val out = HashMap<String, String>()
    uids.distinct().chunked(400).forEach { part ->
        readableDatabase.rawQuery(
            "SELECT uid, poster FROM posters WHERE uid IN (${part.joinToString(",") { "?" }}) AND poster != ''",
            part.toTypedArray()
        ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getString(1) }
    }
    return out
}
/** The proper name from your addons' match ("A View to a Kill"), if one was found. */
fun OnDemandDatabase.cachedTitle(uid: String): String? =
    readableDatabase.rawQuery("SELECT title FROM posters WHERE uid = ?", arrayOf(uid)).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
    }
