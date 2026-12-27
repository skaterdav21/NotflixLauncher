package com.nuvio.tv.livetv.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.data.EpgDatabase.GuideLink
import com.nuvio.tv.livetv.data.EpgDatabase.SourceState
import com.nuvio.tv.livetv.data.EpgDatabase.SourceWriter
import com.nuvio.tv.livetv.data.EpgDatabase.StagedMeta
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.DEAD
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.EMPTIED
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.LIVE
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.OWN_SOURCE
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.PENDING
import com.nuvio.tv.livetv.data.EpgDatabase.Companion.isEmptyListing

fun EpgDatabase.startSource(src: String): SourceWriter = SourceWriter(src)
/** Guide channel rows a read of [src] wrote but never finished: marked for deleting. */
internal fun EpgDatabase.markUnfinishedDead(db: SQLiteDatabase, src: String) {
    db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ? AND state = $PENDING", arrayOf<Any>(src))
}
/** A guide file as it was last read in, or null when it never was (or its read never finished). */
fun EpgDatabase.sourceState(src: String): SourceState? {
    val info = readableDatabase.rawQuery("SELECT stamp, made, listed FROM guide_src WHERE src = ?", arrayOf(src)).use { c ->
        if (c.moveToFirst()) Triple(c.getString(0), c.getLong(1), c.getInt(2)) else null
    } ?: return null
    val meta = HashMap<String, StagedMeta>()
    readableDatabase.rawQuery(
        "SELECT xid, cnt, last_stop, placeholders, state FROM guide_ch WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf(src)
    ).use { c ->
        while (c.moveToNext()) meta[c.getString(0)] = StagedMeta(c.getInt(1), c.getLong(2), c.getInt(3), hasRows = c.getInt(4) == LIVE)
    }
    return SourceState(info.first, info.second, meta, info.third)
}
/** Channel ids a read-in guide's shows mention that aren't in its channel list. */
fun EpgDatabase.sourceExtraIds(src: String): List<String> {
    val out = ArrayList<String>()
    readableDatabase.rawQuery("SELECT xid FROM guide_src_channels WHERE src = ? AND extra = 1", arrayOf(src)).use { c ->
        while (c.moveToNext()) out += c.getString(0)
    }
    return out
}
/** A read-in guide's own channel list, in the file's order: id, display names, logo. */
fun EpgDatabase.sourceChannels(src: String): List<Triple<String, List<String>, String?>> {
    val out = ArrayList<Triple<String, List<String>, String?>>()
    readableDatabase.rawQuery("SELECT xid, names, icon FROM guide_src_channels WHERE src = ? AND extra = 0 ORDER BY rowid", arrayOf(src)).use { c ->
        while (c.moveToNext()) out += Triple(
            c.getString(0),
            if (c.isNull(1)) emptyList() else c.getString(1).split('\u001F'),
            if (c.isNull(2)) null else c.getString(2)
        )
    }
    return out
}

// ------------------------------------------------------------ which guide each channel uses
/** Every guide channel that can be pointed at, as "guide file + NUL + channel id" -> its row and whether its listings are kept. */
internal fun EpgDatabase.guideChannels(db: SQLiteDatabase): HashMap<String, Pair<Long, Boolean>> {
    val out = HashMap<String, Pair<Long, Boolean>>()
    db.rawQuery("SELECT gid, src, xid, state FROM guide_ch WHERE state IN ($LIVE, $EMPTIED)", null).use { c ->
        while (c.moveToNext()) out[c.getString(1) + "\u0000" + c.getString(2)] = c.getLong(0) to (c.getInt(3) == LIVE)
    }
    return out
}
/**
 * Guide channels nobody points at any more: their listings aren't kept (only what's known
 * about them, so they can still be compared with other guides). Inside the caller's
 * transaction; [emptyOut] deletes the listings afterwards.
 */
internal fun EpgDatabase.releaseUnused(db: SQLiteDatabase) {
    db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE state = $LIVE AND src = ? AND gid NOT IN (SELECT gid FROM chan)", arrayOf<Any>(OWN_SOURCE))
    db.execSQL("UPDATE guide_ch SET state = $EMPTIED WHERE state = $LIVE AND gid NOT IN (SELECT gid FROM chan)")
}
/**
 * The guide after an update: every playlist channel in [links] points at its guide channel
 * (the listings themselves are already here, see [SourceWriter]); channels not in it have no
 * guide. Guide files not in [sources] are forgotten. Nothing is copied.
 */
fun EpgDatabase.applyGuide(
    fingerprint: String,
    links: Map<String, GuideLink>,
    auto: Map<String, EpgAssignment>,
    parts: String?,
    sources: Collection<String>
) {
    changes++
    try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val gone = HashSet<String>()
            db.rawQuery("SELECT src FROM guide_src", null).use { c -> while (c.moveToNext()) gone += c.getString(0) }
            db.rawQuery("SELECT DISTINCT src FROM guide_ch WHERE state IN ($LIVE, $EMPTIED)", null).use { c -> while (c.moveToNext()) gone += c.getString(0) }
            gone -= sources.toSet()
            gone -= OWN_SOURCE
            gone.forEach { src -> forgetSource(db, src) }
            val known = guideChannels(db)
            val linksChanged = try {
                !sameGuideLinks(db, links, known)
            } catch (e: RuntimeException) {
                // CursorWindowAllocationException was hidden from the public SDK before API 33.
                if (e !is android.database.sqlite.SQLiteException &&
                    e.javaClass.name != "android.database.CursorWindowAllocationException") throw e
                true
            }
            if (linksChanged) {
                db.delete("chan", null, null)
                db.compileStatement("INSERT OR REPLACE INTO chan (ch, gid, sh) VALUES (?,?,?)").use { ins ->
                    links.forEach { (ch, link) ->
                        val gid = known[link.sourceId + "\u0000" + link.xmltvId]?.first ?: return@forEach
                        ins.clearBindings(); ins.bindString(1, ch); ins.bindLong(2, gid); ins.bindLong(3, link.shiftMs)
                        ins.executeInsert()
                    }
                }
            }
            db.delete("auto", null, null)
            putAuto(db, auto)
            releaseUnused(db)
            // SourceWriter has already revised any programmes it published. When the links
            // also stay the same, metadata alone doesn't invalidate cached Sports matches.
            putFingerprint(db, fingerprint, parts, listingsChanged = linksChanged || gone.isNotEmpty())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    } finally {
        changes++
    }
    clearUpLater()
}

internal fun EpgDatabase.sameGuideLinks(db: SQLiteDatabase, links: Map<String, GuideLink>, known: Map<String, Pair<Long, Boolean>>): Boolean =
    db.rawQuery("SELECT ch, gid, sh FROM chan ORDER BY rowid", null).use { cursor ->
        // Row order matters because grouped Sports reads preserve the order of channel aliases.
        for ((channel, link) in links) {
            val (gid, live) = known[link.sourceId + "\u0000" + link.xmltvId] ?: continue
            // An emptied guide can still have rows waiting for background cleanup.
            if (!live) return@use false
            if (!cursor.moveToNext() || cursor.getString(0) != channel || cursor.getLong(1) != gid ||
                cursor.getLong(2) != link.shiftMs) return@use false
        }
        !cursor.moveToNext()
}
internal fun EpgDatabase.putAuto(db: SQLiteDatabase, auto: Map<String, EpgAssignment>) {
    if (auto.isEmpty()) return
    val stmt = db.compileStatement("INSERT OR REPLACE INTO auto (ch, source, xmltv) VALUES (?,?,?)")
    auto.forEach { (ch, a) ->
        stmt.clearBindings(); stmt.bindString(1, ch); stmt.bindString(2, a.sourceId); stmt.bindString(3, a.xmltvId)
        stmt.executeInsert()
    }
    stmt.close()
}
/** A guide file that's no longer used: everything read from it goes (inside the caller's transaction). */
internal fun EpgDatabase.forgetSource(db: SQLiteDatabase, src: String) {
    db.execSQL("DELETE FROM chan WHERE gid IN (SELECT gid FROM guide_ch WHERE src = ?)", arrayOf<Any>(src))
    db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ?", arrayOf<Any>(src))
    db.delete("guide_src", "src = ?", arrayOf(src))
    db.delete("guide_src_channels", "src = ?", arrayOf(src))
}
/**
 * Changes just these channels' guides (Assign EPG: unassigned, given another guide channel,
 * or back to automatic), drops their automatic matches, and stores the new fingerprint, in
 * one go. Channels in [channels] but not in [links] end up with no guide. [listings]: the
 * shows of guide channels that may not be stored yet ("guide file + NUL + channel id" ->
 * shows, in the guide's own times); ones already stored are left as they are.
 */
fun EpgDatabase.setChannels(
    fingerprint: String,
    channels: Set<String>,
    links: Map<String, GuideLink>,
    listings: Map<String, List<EpgProgram>>,
    isPlaceholder: (String) -> Boolean,
    /** Automatic matches found for these channels (kept for next time). */
    auto: Map<String, EpgAssignment> = emptyMap(),
    parts: String? = null
) {
    changes++
    try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            channels.forEach { ch ->
                db.delete("chan", "ch = ?", arrayOf(ch))
                db.delete("auto", "ch = ?", arrayOf(ch))
            }
            val ins = db.compileStatement("INSERT OR REPLACE INTO chan (ch, gid, sh) VALUES (?,?,?)")
            links.forEach { (ch, link) ->
                val gid = ensureGuideChannel(db, link.sourceId, link.xmltvId, listings[link.sourceId + "\u0000" + link.xmltvId], isPlaceholder)
                    ?: return@forEach
                ins.clearBindings(); ins.bindString(1, ch); ins.bindLong(2, gid); ins.bindLong(3, link.shiftMs)
                ins.executeInsert()
            }
            ins.close()
            putAuto(db, auto)
            releaseUnused(db)
            putFingerprint(db, fingerprint, parts)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    } finally {
        changes++
    }
    clearUpLater()
}
/**
 * The row of guide channel [xid] of guide file [src] with its listings stored: as it is when
 * they already are, otherwise filled from [programs] (null and not stored: no row, null).
 * Inside the caller's transaction.
 */
internal fun EpgDatabase.ensureGuideChannel(
    db: SQLiteDatabase,
    src: String,
    xid: String,
    programs: List<EpgProgram>?,
    isPlaceholder: (String) -> Boolean
): Long? {
    var gid: Long? = null
    var state = -1
    db.rawQuery("SELECT gid, state FROM guide_ch WHERE src = ? AND xid = ? AND state IN ($LIVE, $EMPTIED) LIMIT 1", arrayOf(src, xid)).use { c ->
        if (c.moveToFirst()) { gid = c.getLong(0); state = c.getInt(1) }
    }
    if (gid != null && state == LIVE) return gid
    if (programs == null) return null
    val id = gid ?: db.insertOrThrow("guide_ch", null, ContentValues().apply { put("src", src); put("xid", xid); put("state", LIVE) })
    // Emptied before: whatever a cleanup hadn't got to yet goes, so nothing is stored twice.
    db.delete("listings", "gid = ?", arrayOf(id.toString()))
    val stmt = db.compileStatement(
        "INSERT INTO listings ($FULL_COLUMNS) VALUES $LISTING_VALUES"
    )
    var lastStop = 0L
    var placeholders = 0L
    programs.forEach { p ->
        if (!isEmptyListing(p)) {
            bindListing(stmt, id, p, 0L)
            stmt.executeInsert()
        }
        if (p.stopMs > lastStop) lastStop = p.stopMs
        if (isPlaceholder(p.title)) placeholders++
    }
    stmt.close()
    db.execSQL(
        "UPDATE guide_ch SET cnt = ?, last_stop = ?, placeholders = ?, state = $LIVE WHERE gid = ?",
        arrayOf<Any>(programs.size.toLong(), lastStop, placeholders, id)
    )
    return id
}
/**
 * A playlist turned off or removed: its channels no longer point at a guide (every channel
 * key starts with its playlist's id and "|"), nor do [channels]; guide files in [sources]
 * went with it. Stores the new fingerprint, in one go. Nothing else in the guide changes, so
 * no guide has to be read again.
 */
fun EpgDatabase.dropPlaylists(
    playlistIds: Collection<String>,
    channels: Collection<String>,
    fingerprint: String,
    parts: String,
    sources: Collection<String> = emptyList()
) {
    changes++
    try {
        val db = writableDatabase
        db.beginTransaction()
        try {
            playlistIds.forEach { id ->
                val prefix = "$id|"
                val args = arrayOf(prefix.length.toString(), prefix)
                db.delete("chan", "substr(ch, 1, ?) = ?", args)
                db.delete("auto", "substr(ch, 1, ?) = ?", args)
            }
            channels.forEach { ch ->
                db.delete("chan", "ch = ?", arrayOf(ch))
                db.delete("auto", "ch = ?", arrayOf(ch))
            }
            sources.forEach { src -> forgetSource(db, src) }
            releaseUnused(db)
            putFingerprint(db, fingerprint, parts)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    } finally {
        changes++
    }
    clearUpLater()
}
