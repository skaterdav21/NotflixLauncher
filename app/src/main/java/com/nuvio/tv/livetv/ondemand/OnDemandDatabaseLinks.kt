package com.nuvio.tv.livetv.ondemand

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalizeWords

// ------------------------------------------------------------------ remembered links
/**
 * Which provider copy a title in Nuvio was opened or played from. title: the title's id ("tt…",
 * "tmdb:…"); name: the provider's name then (an id given to another title since doesn't count);
 * played: 1 = this copy was the last thing played for the title.
 */
internal fun OnDemandDatabase.createLinkTable(db: SQLiteDatabase) {
    db.execSQL(
        """CREATE TABLE IF NOT EXISTS links (
            kind TEXT NOT NULL, title TEXT NOT NULL, pl TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL,
            at INTEGER NOT NULL, played INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (kind, title, pl, id))"""
    )
    db.execSQL("CREATE INDEX IF NOT EXISTS links_copy ON links(kind, pl, id)")
}

/** A provider copy linked to a title, and whether it was the last thing played for it. */
internal data class LinkedCopy(val item: VodItem, val played: Boolean)

/**
 * Links [item] to the title known by [titles]. A copy belongs to one title: linking it to another
 * one (Fix match) forgets the first. [played]: it's now what was last played for the title.
 */
internal fun OnDemandDatabase.saveLink(item: VodItem, titles: Set<String>, played: Boolean) {
    if (titles.isEmpty()) return
    val db = writableDatabase
    db.beginTransaction()
    try {
        val before = HashSet<String>()
        var wasPlayed = false
        db.rawQuery("SELECT title, played FROM links WHERE kind = ? AND pl = ? AND id = ?", copyArgs(item)).use { c ->
            while (c.moveToNext()) { before += c.getString(0); if (c.getInt(1) != 0) wasPlayed = true }
        }
        val same = before.any { it in titles }
        val all = if (same) before + titles else titles
        db.delete("links", "kind = ? AND pl = ? AND id = ?", copyArgs(item))
        if (played) clearPlayed(item.kind, all)
        val now = System.currentTimeMillis()
        all.forEach { title ->
            db.insertWithOnConflict("links", null, ContentValues().apply {
                put("kind", item.kind.key); put("title", title); put("pl", item.playlistId); put("id", item.id)
                put("name", item.name); put("at", now); put("played", if (played || (same && wasPlayed)) 1 else 0)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

private fun copyArgs(item: VodItem) = arrayOf(item.kind.key, item.playlistId, item.id)

internal fun OnDemandDatabase.removeLink(item: VodItem) {
    writableDatabase.delete("links", "kind = ? AND pl = ? AND id = ?", copyArgs(item))
}

/** Something else was played for the title: its copies stay linked, but none is resumed directly. */
internal fun OnDemandDatabase.clearPlayed(kind: VodKind, titles: Set<String>) {
    if (titles.isEmpty()) return
    writableDatabase.execSQL(
        "UPDATE links SET played = 0 WHERE kind = ? AND played = 1 AND title IN (${titles.joinToString(",") { "?" }})",
        (listOf(kind.key) + titles).toTypedArray()
    )
}

internal fun OnDemandDatabase.hasPlayedLinks(): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM links WHERE played = 1 LIMIT 1", null).use { it.moveToFirst() }

/** The copies linked to a title that are still in the catalog, last played first, then last opened. */
internal fun OnDemandDatabase.linkedCopies(kind: VodKind, titles: Set<String>): List<LinkedCopy> {
    if (titles.isEmpty()) return emptyList()
    val out = ArrayList<LinkedCopy>()
    readableDatabase.rawQuery(
        """SELECT items.*, links.name AS link_name, links.played AS link_played
           FROM links JOIN items ON items.pl = links.pl AND items.kind = links.kind AND items.id = links.id
           WHERE links.kind = ? AND links.title IN (${titles.joinToString(",") { "?" }})
           ORDER BY links.played DESC, links.at DESC""",
        (listOf(kind.key) + titles).toTypedArray()
    ).use { c ->
        while (c.moveToNext()) {
            val item = c.toItem()
            val name = c.getString(c.getColumnIndexOrThrow("link_name"))
            val same = name == item.name || VodTitleKeys.of(name, kind, item.year).core == VodTitleKeys.of(item).core
            if (same) out += LinkedCopy(item, c.getInt(c.getColumnIndexOrThrow("link_played")) != 0)
        }
    }
    return out.distinctBy { it.item.uid }
}

/** Forgets the links of playlists that no longer exist (one only switched off keeps its links). */
internal fun OnDemandDatabase.removeLinksExcept(playlistIds: Set<String>) {
    val linked = HashSet<String>()
    readableDatabase.rawQuery("SELECT DISTINCT pl FROM links", null).use { c -> while (c.moveToNext()) linked += c.getString(0) }
    (linked - playlistIds).forEach { writableDatabase.delete("links", "pl = ?", arrayOf(it)) }
}

// ------------------------------------------------------------------ title keys
/** Indexes on each title's [VodTitleKeys] (columns core, alt and alt2 of items). */
internal fun OnDemandDatabase.createTitleKeyIndexes(db: SQLiteDatabase) {
    db.execSQL("CREATE INDEX IF NOT EXISTS items_core ON items(kind, core)")
    db.execSQL("CREATE INDEX IF NOT EXISTS items_alt ON items(kind, alt) WHERE alt IS NOT NULL")
    db.execSQL("CREATE INDEX IF NOT EXISTS items_alt2 ON items(kind, alt2) WHERE alt2 IS NOT NULL")
}

/**
 * Works out the keys of up to [limit] titles that have none yet (new or changed ones, and all of
 * them once after the update that added keys). Returns how many: 0 when there are none left.
 */
internal fun OnDemandDatabase.fillTitleKeys(limit: Int): Int {
    ensurePrefixes()
    val db = writableDatabase
    var done = 0
    db.beginTransaction()
    try {
        // Read inside the transaction: an import or a VACUUM can give rows other row ids.
        val rows = ArrayList<Pair<Long, VodTitleKeys.Keys>>()
        for (kind in VodKind.entries) {
            if (rows.size >= limit) break
            db.rawQuery("SELECT rowid, name, year FROM items WHERE kind = ? AND core IS NULL LIMIT ${limit - rows.size}", arrayOf(kind.key)).use { c ->
                while (c.moveToNext()) rows += c.getLong(0) to VodTitleKeys.of(c.getString(1), kind, if (c.isNull(2)) null else c.getInt(2))
            }
        }
        db.compileStatement("UPDATE items SET core = ?, alt = ?, alt2 = ? WHERE rowid = ?").use { st ->
            for ((row, keys) in rows) {
                st.clearBindings()
                st.bindString(1, keys.core)
                keys.alts.getOrNull(0)?.let { st.bindString(2, it) } ?: st.bindNull(2)
                keys.alts.getOrNull(1)?.let { st.bindString(3, it) } ?: st.bindNull(3)
                st.bindLong(4, row)
                st.executeUpdateDelete()
            }
        }
        done = rows.size
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    return done
}

/** The learned title tags [changed]: keys of titles with one of them are worked out again. */
internal fun OnDemandDatabase.forgetTitleKeys(changed: Set<String>) {
    if (changed.isEmpty()) return
    val db = writableDatabase
    db.beginTransaction()
    try {
        val rows = ArrayList<Long>()
        db.rawQuery("SELECT rowid, name FROM items WHERE core IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1).lowercase()
                if (changed.any { it in name }) rows += c.getLong(0)
            }
        }
        db.compileStatement("UPDATE items SET core = NULL, alt = NULL, alt2 = NULL WHERE rowid = ?").use { st ->
            rows.forEach { st.clearBindings(); st.bindLong(1, it); st.executeUpdateDelete() }
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

/**
 * The catalog's titles that could be [wanted]: by TMDB id, by name and by title key, all from
 * indexes. [WantedTitle.fit] says which of them are. Nothing is merged or cut here, so a hidden
 * copy never stands in for one you can see.
 */
internal fun OnDemandDatabase.couldBe(wanted: WantedTitle): List<VodItem> {
    fun by(column: String, keys: Collection<String>): List<VodItem> = keys.chunked(400).flatMap { part ->
        query("SELECT * FROM items WHERE kind = ? AND $column IN (${part.joinToString(",") { "?" }})", listOf(wanted.kind.key) + part)
    }
    return (by("tmdb", listOfNotNull(wanted.tmdbId)) + by("norm", wanted.norms) + by("core", wanted.keys) +
        by("alt", wanted.keys) + by("alt2", wanted.keys) + withoutKeysYet(wanted)).distinctBy { it.uid }
}

/** Titles whose keys aren't worked out yet (just imported or updated), found by the longest word of each main name (TMDB's original one included). */
private fun OnDemandDatabase.withoutKeysYet(wanted: WantedTitle): List<VodItem> {
    val names = wanted.names.take(4)
    val keys = names.map { VodTitleKeys.wanted(it, wanted.kind, wanted.year) }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
    val words = names.mapNotNull { name -> normalizeWords(name).filter { it != "and" }.maxByOrNull { it.length } }.distinct()
    if (keys.isEmpty() || words.isEmpty()) return emptyList()
    val rows = ArrayList<Long>()
    readableDatabase.rawQuery("SELECT rowid, name FROM items WHERE kind = ? AND core IS NULL AND (${words.joinToString(" OR ") { "instr(norm, ?) > 0" }})",
        (listOf(wanted.kind.key) + words).toTypedArray()).use { c ->
        while (c.moveToNext()) {
            val folded = VodTitleMatch.fold(c.getString(1))
            if (keys.any { it in folded }) rows += c.getLong(0)
        }
    }
    return rows.chunked(400).flatMap { part -> query("SELECT * FROM items WHERE rowid IN (${part.joinToString(",")})", emptyList()) }
        .filter { item -> VodTitleKeys.of(item).let { k -> k.core in keys || k.alts.any { it in keys } } }
}
