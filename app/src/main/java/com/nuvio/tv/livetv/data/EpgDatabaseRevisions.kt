package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.data.EpgDatabase.Companion.EMPTIED
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.LIVE
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

internal fun EpgDatabase.addColumnIfMissing(db: SQLiteDatabase, table: String, column: String, definition: String) {
    val present = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        val nameIdx = c.getColumnIndexOrThrow("name")
        generateSequence { if (c.moveToNext()) c.getString(nameIdx) else null }.any { it == column }
    }
    if (!present) db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
}
/** Stores the fingerprint, and its parts (or clears stale parts), inside the caller's transaction. */
internal fun EpgDatabase.putFingerprint(db: SQLiteDatabase, fingerprint: String, parts: String?, listingsChanged: Boolean = true) {
    if (listingsChanged) putRevision(db)
    db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "fingerprint"); put("v", fingerprint) },
        SQLiteDatabase.CONFLICT_REPLACE)
    if (parts != null) {
        db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "parts"); put("v", parts) },
            SQLiteDatabase.CONFLICT_REPLACE)
    } else {
        db.delete("meta", "k = ?", arrayOf("parts"))
    }
}
/** What the stored guide was built from, in parts, or null. */
fun EpgDatabase.parts(): String? =
    readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'parts'", null).use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
/**
 * A stamp for the stored listings that changes with every write and, unlike [changes], is kept
 * in the database: what Sports works out from the guide can be saved and used again after a
 * restart, as long as the guide is the same.
 */
fun EpgDatabase.revision(): Long {
    val at = changes
    revCache?.let { (c, r) -> if (c == at) return r }
    fun read(): Long? = readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'rev'", null).use { c ->
        if (c.moveToFirst()) c.getString(0)?.toLongOrNull() else null
    }
    val r = read() ?: run {
        writableDatabase.insertWithOnConflict("meta", null, ContentValues().apply {
            put("k", "rev"); put("v", newRevision().toString())
        }, SQLiteDatabase.CONFLICT_IGNORE)
        read() ?: 0L
    }
    if (changes == at) revCache = at to r
    return r
}

private class SourceRevision(val previous: Long, val starts: List<LongRange>)
private val sourceRevisions = LinkedHashMap<Long, SourceRevision>()

/**
 * Changed listing start times between two revisions, or null when any step could have
 * changed the entire guide. A matcher only uses this for caches kept in this process.
 */
internal fun EpgDatabase.changedSourceStarts(previous: Long, current: Long): List<LongRange>? =
    synchronized(sourceRevisions) {
        val starts = ArrayList<LongRange>()
        var rev = current
        while (rev != previous) {
            val update = sourceRevisions[rev] ?: return@synchronized null
            starts.addAll(update.starts)
            rev = update.previous
        }
        starts
    }
/** A new [revision], inside the caller's transaction. */
internal fun EpgDatabase.putRevision(db: SQLiteDatabase, sourceStarts: List<LongRange>? = null) {
    val next = newRevision()
    if (sourceStarts != null) {
        val previous = db.rawQuery("SELECT v FROM meta WHERE k = 'rev'", null).use { c ->
            if (c.moveToFirst()) c.getString(0)?.toLongOrNull() else null
        }
        if (previous != null) synchronized(sourceRevisions) {
            sourceRevisions[next] = SourceRevision(previous, sourceStarts)
            if (sourceRevisions.size > 8) sourceRevisions.remove(sourceRevisions.keys.first())
        }
    }
    db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "rev"); put("v", next.toString()) },
        SQLiteDatabase.CONFLICT_REPLACE)
}

/** Indexed first/last listing per linked guide channel, including every alias time shift. */
internal fun EpgDatabase.linkedSourceStarts(db: SQLiteDatabase, source: String): LongRange? = db.rawQuery(
    """
    SELECT MIN((SELECT start FROM listings WHERE gid = g.gid ORDER BY start LIMIT 1) +
               (SELECT MIN(sh) FROM chan WHERE gid = g.gid)),
           MAX((SELECT start FROM listings WHERE gid = g.gid ORDER BY start DESC LIMIT 1) +
               (SELECT MAX(sh) FROM chan WHERE gid = g.gid))
    FROM guide_ch AS g WHERE src = ? AND state IN ($LIVE, $EMPTIED)
    """.trimIndent(), arrayOf(source)
).use { c -> if (c.moveToFirst() && !c.isNull(0) && !c.isNull(1)) c.getLong(0)..c.getLong(1) else null }
internal fun EpgDatabase.newRevision(): Long = kotlin.random.Random.nextLong().let { if (it == 0L) 1L else it }
fun EpgDatabase.fingerprint(): String? =
    readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'fingerprint'", null).use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
fun EpgDatabase.hasPendingTitleMigration(): Boolean = readableDatabase.rawQuery(
    "SELECT 1 FROM guide_src WHERE stamp = '' LIMIT 1", null
).use { it.moveToFirst() }

// ------------------------------------------------------------ reading
