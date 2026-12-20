package com.nuvio.tv.livetv.data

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
internal fun EpgDatabase.putFingerprint(db: SQLiteDatabase, fingerprint: String, parts: String?) {
    putRevision(db)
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
/** A new [revision], inside the caller's transaction. */
internal fun EpgDatabase.putRevision(db: SQLiteDatabase) {
    db.insertWithOnConflict("meta", null, ContentValues().apply { put("k", "rev"); put("v", newRevision().toString()) },
        SQLiteDatabase.CONFLICT_REPLACE)
}
internal fun EpgDatabase.newRevision(): Long = kotlin.random.Random.nextLong().let { if (it == 0L) 1L else it }
fun EpgDatabase.fingerprint(): String? =
    readableDatabase.rawQuery("SELECT v FROM meta WHERE k = 'fingerprint'", null).use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
fun EpgDatabase.hasPendingTitleMigration(): Boolean = readableDatabase.rawQuery(
    "SELECT 1 FROM guide_src WHERE stamp = '' LIMIT 1", null
).use { it.moveToFirst() }

// ------------------------------------------------------------ reading
