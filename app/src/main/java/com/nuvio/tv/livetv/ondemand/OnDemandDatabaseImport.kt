package com.nuvio.tv.livetv.ondemand

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.ImportedItem
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalize

/** Category names, for parental locks on "Watch On Demand" results. */
fun OnDemandDatabase.categoryName(playlistId: String, kind: VodKind, id: String): String? =
    readableDatabase.rawQuery(
        "SELECT name FROM categories WHERE pl = ? AND kind = ? AND id = ?", arrayOf(playlistId, kind.key, id)
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

// ------------------------------------------------------------------ writing
/** A title's details as one number: the same number means nothing to write. */
internal fun OnDemandDatabase.fingerprint(it: VodItem): Long {
    var h = 1125899906842597L
    for (s in arrayOf(it.name, it.icon, it.categoryId, it.ext, it.tmdbId, it.year?.toString(), it.rating, it.addedSec.toString(), it.genre)) {
        h = 31 * h + (s?.hashCode() ?: 7)
    }
    // Keep existing Xtream fingerprints stable: the new optional fields do not rewrite old catalogues.
    if (it.stalkerRef != null) for (s in arrayOf(it.stalkerRef.encode(), it.stalkerSeriesVariant, it.providerPlot, it.providerDurationSeconds?.toString())) {
        h = 31 * h + (s?.hashCode() ?: 7)
    }
    return if (h == 0L) 1L else h
}
/**
 * Brings one provider's catalog of [kind] up to date in a single transaction. Only titles that
 * are new or changed are written, and titles the provider no longer lists are removed: every
 * import used to delete and write back the whole catalog (100,000+ titles), even when only a
 * few had changed. The first import of a catalog writes with the search indexes off and builds
 * them once at the end, which is much quicker than keeping them up to date title by title.
 */
fun OnDemandDatabase.replace(playlistId: String, kind: VodKind, categories: List<Pair<String, String>>, items: Sequence<VodItem>): Int {
    val db = writableDatabase
    val existing = HashMap<String, ImportedItem>()
    db.rawQuery("SELECT id, h FROM items WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use { c ->
        while (c.moveToNext()) existing[c.getString(0)] = ImportedItem(if (c.isNull(1)) 0L else c.getLong(1))
    }
    val bulk = existing.isEmpty()
    var unseen = existing.size
    var count = 0
    var written = 0
    var removed = 0
    browseTransaction(db) {
        if (bulk) {
            db.execSQL("DROP INDEX IF EXISTS items_cat")
            db.execSQL("DROP INDEX IF EXISTS items_norm")
            db.execSQL("DROP INDEX IF EXISTS items_tmdb")
            db.execSQL("DROP INDEX IF EXISTS items_added")
        }
        db.delete("categories", "pl = ? AND kind = ?", arrayOf(playlistId, kind.key))
        categories.forEachIndexed { i, (id, name) ->
            db.insertWithOnConflict("categories", null, ContentValues().apply {
                put("pl", playlistId); put("kind", kind.key); put("id", id); put("name", name); put("position", i)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        val adultCats = categories.filter { (_, name) -> com.nuvio.tv.livetv.parental.ParentalControls.isAdult(name) }.mapTo(HashSet()) { it.first }
        val stmt = db.compileStatement(
            "INSERT OR REPLACE INTO items (pl, kind, id, name, norm, icon, cat, ext, tmdb, year, rating, added, genre, h, stalker_ref, stalker_variant, provider_plot, provider_duration, ad) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
        )
        items.forEach { it ->
            count++
            val previous = existing[it.id]
            if (previous != null && !previous.seen) {
                previous.seen = true
                unseen--
            }
            val h = fingerprint(it)
            if (previous?.fingerprint == h) return@forEach // unchanged
            stmt.clearBindings()
            stmt.bindString(1, playlistId)
            stmt.bindString(2, kind.key)
            stmt.bindString(3, it.id)
            stmt.bindString(4, it.name)
            stmt.bindString(5, normalize(it.name))
            it.icon?.let { v -> stmt.bindString(6, v) } ?: stmt.bindNull(6)
            stmt.bindString(7, it.categoryId)
            it.ext?.let { v -> stmt.bindString(8, v) } ?: stmt.bindNull(8)
            it.tmdbId?.let { v -> stmt.bindString(9, v) } ?: stmt.bindNull(9)
            it.year?.let { v -> stmt.bindLong(10, v.toLong()) } ?: stmt.bindNull(10)
            it.rating?.let { v -> stmt.bindString(11, v) } ?: stmt.bindNull(11)
            stmt.bindLong(12, it.addedSec)
            it.genre?.let { v -> stmt.bindString(13, v) } ?: stmt.bindNull(13)
            stmt.bindLong(14, h)
            it.stalkerRef?.encode()?.let { v -> stmt.bindString(15, v) } ?: stmt.bindNull(15)
            it.stalkerSeriesVariant?.let { v -> stmt.bindString(16, v) } ?: stmt.bindNull(16)
            it.providerPlot?.let { v -> stmt.bindString(17, v) } ?: stmt.bindNull(17)
            it.providerDurationSeconds?.let { v -> stmt.bindLong(18, v) } ?: stmt.bindNull(18)
            // 2 = looks adult (its name or its group), checked properly by [tagAdultTitles]; null = not checked yet.
            if (it.categoryId in adultCats || com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle(it.name, it.genre)) stmt.bindLong(19, 2L) else stmt.bindNull(19)
            stmt.executeInsert()
            if (previous == null) existing[it.id] = ImportedItem(h, seen = true)
            else previous.fingerprint = h // identical duplicates are written once; changed ones keep the last value
            written++
        }
        // Titles the provider no longer lists.
        if (unseen > 0) {
            db.compileStatement("DELETE FROM items WHERE pl = ? AND kind = ? AND id = ?").use { del ->
                existing.forEach { (id, state) ->
                    if (!state.seen) {
                        del.clearBindings(); del.bindString(1, playlistId); del.bindString(2, kind.key); del.bindString(3, id)
                        removed += del.executeUpdateDelete()
                    }
                }
            }
        }
        if (bulk) {
            db.execSQL("CREATE INDEX IF NOT EXISTS items_cat ON items(kind, pl, cat)")
            db.execSQL("CREATE INDEX IF NOT EXISTS items_norm ON items(kind, norm)")
            db.execSQL("CREATE INDEX IF NOT EXISTS items_tmdb ON items(kind, tmdb)")
            db.execSQL("CREATE INDEX IF NOT EXISTS items_added ON items(kind, added)")
        }
    }
    lastChanges = written to removed
    return count
}
/** Drops every provider not in [keepPlaylistIds]; returns the ones it dropped. */
fun OnDemandDatabase.removeExcept(keepPlaylistIds: Set<String>): Set<String> {
    val db = writableDatabase
    val existing = HashSet<String>()
    db.rawQuery("SELECT DISTINCT pl FROM items UNION SELECT DISTINCT pl FROM categories", null).use { c ->
        while (c.moveToNext()) existing += c.getString(0)
    }
    db.rawQuery("SELECT DISTINCT pl FROM m3u_episodes", null).use { c ->
        while (c.moveToNext()) existing += c.getString(0)
    }
    val dropped = existing - keepPlaylistIds
    if (dropped.isNotEmpty()) mutateBrowseCache {
        dropped.forEach { pl ->
            db.delete("items", "pl = ?", arrayOf(pl))
            db.delete("categories", "pl = ?", arrayOf(pl))
            db.delete("m3u_episodes", "pl = ?", arrayOf(pl))
        }
    }
    return dropped
}

// ------------------------------------------------------------------ reading
