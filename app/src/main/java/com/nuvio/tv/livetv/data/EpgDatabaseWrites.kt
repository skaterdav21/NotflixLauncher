package com.nuvio.tv.livetv.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.DEAD
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.EMPTIED
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.LIVE
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.OWN_SOURCE
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.PENDING
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.isEmptyListing

/**
 * Adds a channel's listings for a time span (Xtream catch-up archive), replacing what's
 * stored for it at the times they cover. They go to the guide channel it points at (so channels sharing
 * that guide channel get them too); a channel with no guide gets a guide channel of its own.
 */
fun EpgDatabase.putChannelRange(ch: String, fromMs: Long, toMs: Long, all: List<EpgProgram>) {
    // An empty entry from a catch-up list mustn't take a real show's place either.
    val programs = all.filterNot { isEmptyListing(it) }
    if (programs.isEmpty()) return
    changes++
    try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var gid: Long? = null
            var sh = 0L
            db.rawQuery("SELECT gid, sh FROM chan WHERE ch = ?", arrayOf(ch)).use { c ->
                if (c.moveToFirst()) { gid = c.getLong(0); sh = c.getLong(1) }
            }
            val id = gid ?: run {
                var own: Long? = null
                db.rawQuery("SELECT gid FROM guide_ch WHERE src = ? AND xid = ? AND state = $LIVE LIMIT 1", arrayOf(OWN_SOURCE, ch)).use { c ->
                    if (c.moveToFirst()) own = c.getLong(0)
                }
                val made = own ?: db.insertOrThrow("guide_ch", null, ContentValues().apply {
                    put("src", OWN_SOURCE); put("xid", ch); put("state", LIVE)
                })
                db.insertWithOnConflict("chan", null, ContentValues().apply { put("ch", ch); put("gid", made); put("sh", 0L) },
                    SQLiteDatabase.CONFLICT_REPLACE)
                made
            }
            // Only what these shows cover is replaced: a catch-up list with gaps (some
            // providers leave hours out) keeps the shows already stored in between.
            db.compileStatement("DELETE FROM listings WHERE gid = ? AND start < ? AND stop > ?").use { remove ->
                programs.forEach { p ->
                    remove.clearBindings()
                    remove.bindLong(1, id); remove.bindLong(2, p.stopMs - sh); remove.bindLong(3, p.startMs - sh)
                    remove.executeUpdateDelete()
                }
            }
            val stmt = db.compileStatement(
                "INSERT INTO listings ($FULL_COLUMNS) VALUES $LISTING_VALUES"
            )
            programs.forEach { p ->
                bindListing(stmt, id, p, sh)
                stmt.executeInsert()
            }
            stmt.close()
            putRevision(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    } finally {
        changes++
    }
}
/** These channels no longer have a guide (channels hidden in every profile). */
fun EpgDatabase.deleteChannels(channels: Collection<String>) {
    changes++
    try {
        if (channels.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            channels.forEach { ch -> db.delete("chan", "ch = ?", arrayOf(ch)) }
            releaseUnused(db)
            putRevision(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    } finally {
        changes++
    }
    clearUpLater()
}

// ------------------------------------------------------------ clearing up
/**
 * Deletes guide channel rows marked for deleting and their listings, a small batch at a time
 * with a short break after each, at low priority: on a slower box a big clear-up (an update
 * cut short by the app closing or updating) otherwise kept the processor busy at full speed
 * for a long while, right when the app was opening.
 */
internal fun EpgDatabase.purgeDead() {
    gently { purgeDeadNow() }
}
internal fun EpgDatabase.purgeDeadNow() {
    val db = writableDatabase
    while (true) {
        val gids = ArrayList<Long>()
        db.rawQuery("SELECT gid FROM guide_ch WHERE state = $DEAD LIMIT $PURGE_BATCH", null).use { c -> while (c.moveToNext()) gids += c.getLong(0) }
        if (gids.isEmpty()) return
        val list = gids.joinToString(",")
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM listings WHERE gid IN ($list)")
            db.execSQL("DELETE FROM guide_ch WHERE gid IN ($list)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (gids.size == PURGE_BATCH) Thread.sleep(PURGE_PAUSE_MS)
    }
}
/** Deletes the listings of guide channels nobody points at any more ([releaseUnused]), a batch at a time. */
internal fun EpgDatabase.emptyOut() {
    gently { emptyOutNow() }
}
internal fun EpgDatabase.emptyOutNow() {
    val db = writableDatabase
    val gids = ArrayList<Long>()
    db.rawQuery(
        "SELECT gid FROM guide_ch WHERE state = $EMPTIED AND EXISTS (SELECT 1 FROM listings WHERE listings.gid = guide_ch.gid)", null
    ).use { c -> while (c.moveToNext()) gids += c.getLong(0) }
    gids.chunked(PURGE_BATCH).forEachIndexed { i, part ->
        if (i > 0) Thread.sleep(PURGE_PAUSE_MS)
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM listings WHERE gid IN (${part.joinToString(",")})")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
/** Runs [block] with this thread at low priority, then puts its priority back. */
internal inline fun EpgDatabase.gently(block: () -> Unit) {
    val tid = android.os.Process.myTid()
    val before = runCatching { android.os.Process.getThreadPriority(tid) }.getOrNull()
    if (before != null && before < android.os.Process.THREAD_PRIORITY_BACKGROUND) {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
    }
    try {
        block()
    } finally {
        if (before != null && before < android.os.Process.THREAD_PRIORITY_BACKGROUND) {
            runCatching { android.os.Process.setThreadPriority(before) }
        }
    }
}
/**
 * Clears up what's marked for deleting in the background, after a short wait, instead of
 * making whoever stored the guide wait for it (the new guide goes on screen first).
 */
internal fun EpgDatabase.clearUpLater() {
    if (!clearUpQueued.compareAndSet(false, true)) return
    runCatching {
        clearUpThread.execute {
            try {
                Thread.sleep(CLEAR_UP_DELAY_MS)
                clearUpQueued.set(false)
                runCatching { purgeDead(); emptyOut() }
            } catch (_: InterruptedException) {
                clearUpQueued.set(false)
            }
        }
    }.onFailure { clearUpQueued.set(false) }
}
/**
 * Finishes any clearing up an earlier run was interrupted in. Only the quick part (marking
 * what an abandoned read left) happens now; the deleting happens in the background.
 */
fun EpgDatabase.tidy() {
    runCatching {
        // Only called when no guide file is being read in: anything still unfinished was abandoned.
        writableDatabase.execSQL("UPDATE guide_ch SET state = $DEAD WHERE state = $PENDING")
    }
    clearUpLater()
}
internal fun EpgDatabase.bindListing(stmt: android.database.sqlite.SQLiteStatement, gid: Long, p: EpgProgram, shiftMs: Long) {
    stmt.clearBindings()
    bindListingValues(stmt, 0, gid, p, shiftMs)
}
internal fun EpgDatabase.bindListingValues(stmt: android.database.sqlite.SQLiteStatement, offset: Int, gid: Long, p: EpgProgram, shiftMs: Long) {
    stmt.bindLong(offset + 1, gid)
    stmt.bindLong(offset + 2, p.startMs - shiftMs); stmt.bindLong(offset + 3, p.stopMs - shiftMs); stmt.bindString(offset + 4, p.title)
    p.description?.let { stmt.bindString(offset + 5, it) } ?: stmt.bindNull(offset + 5)
    p.category?.let { stmt.bindString(offset + 6, it) } ?: stmt.bindNull(offset + 6)
    p.episode?.let { stmt.bindString(offset + 7, it) } ?: stmt.bindNull(offset + 7)
    p.icon?.let { stmt.bindString(offset + 8, it) } ?: stmt.bindNull(offset + 8)
    p.year?.let { stmt.bindLong(offset + 9, it.toLong()) } ?: stmt.bindNull(offset + 9)
    if (p.people.isEmpty()) stmt.bindNull(offset + 10) else stmt.bindString(offset + 10, p.people.joinToString("\u001F"))
    p.providerProgramId?.let { stmt.bindString(offset + 11, it) } ?: stmt.bindNull(offset + 11)
    p.providerSourceIdentity?.let { stmt.bindString(offset + 12, it) } ?: stmt.bindNull(offset + 12)
    p.englishTitle?.let { stmt.bindString(offset + 13, if (it == p.title) "" else it) } ?: stmt.bindNull(offset + 13)
    stmt.bindLong(offset + 14, if (p.onlyNonEnglishTitles) 1L else 0L)
}

// ------------------------------------------------------------ sports shows
//
// The guide's shows that name a sport, a competition or a team (with their text
// already cleaned up for matching), so Sports' channel search reads a few thousand rows instead
// of the whole guide. Built by SportsMatcher from one read of the guide, and only good for the
// guide [revision] it was built from. Its tables are made the first time they're used.
/**
 * Gives back space left empty by deleted listings (see [SqliteCompact]), but only when most
 * of the file is empty (a guide removed, far fewer days kept). The space an updated guide's
 * old listings leave is used again by its next update, so the file isn't rewritten for that.
 */
fun EpgDatabase.compact(): Long {
    // Anything still waiting to be cleared up goes first, so its space is given back too.
    runCatching { purgeDead(); emptyOut() }
    return SqliteCompact.compactIfWasteful(writableDatabase, "guide", emptyShare = 0.6)
}
fun EpgDatabase.clear() {
    changes++
    try {
        val db = writableDatabase
        db.delete("listings", null, null)
        db.delete("guide_ch", null, null)
        db.delete("guide_src", null, null)
        db.delete("guide_src_channels", null, null)
        db.delete("chan", null, null)
        db.delete("auto", null, null)
        db.delete("meta", null, null)
        runCatching { db.delete("sports_rows", null, null); db.delete("sports_words", null, null) }
    } finally {
        changes++
    }
}
