package com.nuvio.tv.livetv.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nuvio.tv.livetv.model.EpgProgram
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The TV guide on the device, TiviMate style: every listing is stored here after a guide
 * update, and the app reads only the hours it needs (what's on screen, plus a margin), so Live
 * TV opens straight away however big the guide is, and uses far less memory.
 *
 * Each listing is stored once, under the guide channel it came from ([GUIDE_CH]: one row per
 * guide file + channel id in it). Playlist channels only point at a guide channel ([CHAN]), with
 * their own time shift. So:
 *  - a guide file that hasn't changed isn't read again (its listings are already here);
 *  - channels sharing a guide channel (HD / SD / backups, the same channel in two playlists)
 *    share one copy of its listings instead of each having their own;
 *  - changing which guide a channel uses is a one-row change, nothing is copied.
 * Before, every guide update wrote the whole guide to a working table, copied it per playlist
 * channel, deleted the working copy and then rewrote the database file to give the space back.
 */
@Singleton
class EpgDatabase @Inject constructor(@ApplicationContext context: Context) :
    SQLiteOpenHelper(context, "livetv_guide2.db", null, 5) {

    /**
     * Goes up whenever listings are written or removed: things worked out from the guide (Sports'
     * channel search) can tell they still hold without reading it again.
     */
    private val _writeEvents = MutableStateFlow(1L)
    internal val writeEvents = _writeEvents.asStateFlow()
    @Volatile var changes: Long = 1L
        internal set(value) { synchronized(_writeEvents) {
            field = maxOf(field + 1, value)
            _writeEvents.value = field
        } }

    init {
        // Readers don't wait for writers: the guide stays readable (scrolling, catch-up) while a
        // guide update is being stored, instead of stalling until it finishes.
        setWriteAheadLoggingEnabled(true)
        // The guide as earlier versions stored it (a copy of the listings for every playlist
        // channel). It's only a copy of what the guide files say, so it's simply removed, which
        // gives its space back at once; the guide is read from the saved guide files once more.
        runCatching { context.deleteDatabase("livetv_guide.db") }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE listings (
                gid INTEGER NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
                descr TEXT, cat TEXT, ep TEXT, icon TEXT, year INTEGER, people TEXT, provider_id TEXT, provider_source TEXT,
                english_title TEXT, only_non_english INTEGER NOT NULL DEFAULT 0)"""
        )
        // The only index: a guide channel's listings in time order. Listings arrive a guide
        // channel at a time, so it grows in step with the table (cheap to keep up to date).
        db.execSQL("CREATE INDEX listings_gid_start ON listings(gid, start)")
        db.execSQL(
            """CREATE TABLE guide_ch (
                gid INTEGER PRIMARY KEY AUTOINCREMENT, src TEXT NOT NULL, xid TEXT NOT NULL,
                cnt INTEGER NOT NULL DEFAULT 0, last_stop INTEGER NOT NULL DEFAULT 0,
                placeholders INTEGER NOT NULL DEFAULT 0, state INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX guide_ch_src_xid ON guide_ch(src, xid)")
        db.execSQL("CREATE INDEX guide_ch_state ON guide_ch(state)")
        db.execSQL("CREATE TABLE guide_src (src TEXT PRIMARY KEY, stamp TEXT NOT NULL, made INTEGER NOT NULL, listed INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE guide_src_channels (src TEXT NOT NULL, xid TEXT NOT NULL, names TEXT, icon TEXT, extra INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX guide_src_channels_src ON guide_src_channels(src)")
        db.execSQL("CREATE TABLE chan (ch TEXT PRIMARY KEY, gid INTEGER NOT NULL, sh INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX chan_gid ON chan(gid)")
        db.execSQL("CREATE TABLE auto (ch TEXT PRIMARY KEY, source TEXT NOT NULL, xmltv TEXT NOT NULL)")
        db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Add archive identifiers without discarding any cached guide or channel assignments.
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE listings ADD COLUMN provider_id TEXT")
            db.execSQL("ALTER TABLE listings ADD COLUMN provider_source TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE listings ADD COLUMN english_title TEXT")
            db.execSQL("ALTER TABLE listings ADD COLUMN only_non_english INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            // The previous parser could store a localized sports heading as the English alternative.
            // Keep the guide live while each retained XMLTV file is read again for its other titles.
            db.execSQL("UPDATE guide_src SET stamp = ''")
        }
        // Version 5, as 1.2.5 beta 9 stored it: Android won't open a newer database, so updates from it would lose the
        // guide. Adds the English-title columns where missing (rows keep their values) and reads the saved XMLTV again.
        if (oldVersion < 5) {
            addColumnIfMissing(db, "listings", "english_title", "TEXT")
            addColumnIfMissing(db, "listings", "only_non_english", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE guide_src SET stamp = ''")
        }
    }

    /** A playlist channel's guide: a guide file ([sourceId]), a channel in it, and how far its times are moved. */
    class GuideLink(val sourceId: String, val xmltvId: String, val shiftMs: Long = 0L)

    // ------------------------------------------------------------ fingerprint, revision

    @Volatile internal var revCache: Pair<Long, Long>? = null

    /** A playlist channel and the guide channel it points at. */
    internal class Link(val ch: String, val gid: Long, val sh: Long)

    /**
     * Channels that share a time shift, by guide channel: each guide channel is read once and its
     * listings handed to every channel pointing at it.
     */
    internal class Group(val shiftMs: Long, val byGid: Map<Long, List<String>>)

    @Volatile internal var allGroupsCache: Pair<Long, java.lang.ref.SoftReference<List<Group>>>? = null

    // The empty string reuses the primary title (column 3) when it was explicitly tagged English.
    internal fun Cursor.englishTitle(index: Int): String? = getString(index)?.ifEmpty { getString(3) }

    /** A guide show is read once even when many playlist channels share it. */
    fun scanListingsGrouped(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit
    ) {
        for (group in allGroups()) {
            val sh = group.shiftMs
            val args = arrayOf((fromMs - sh).toString(), (toMs - sh).toString(), (minStopMs - sh).toString())
            group.byGid.keys.chunked(GID_CHUNK).forEach { part ->
                val sql = "SELECT gid, start, stop, title, descr, cat FROM listings WHERE gid IN (${part.joinToString(",")}) AND start >= ? AND start < ? AND stop > ?"
                readableDatabase.rawQuery(sql, args).use { c ->
                    while (c.moveToNext()) {
                        val chans = group.byGid[c.getLong(0)] ?: continue
                        val start = c.getLong(1) + sh
                        val stop = c.getLong(2) + sh
                        val title = c.getString(3)
                        val descr = if (c.isNull(4)) null else c.getString(4)
                        val cat = if (c.isNull(5)) null else c.getString(5)
                        onRow(chans, start, stop, title, descr, cat)
                    }
                }
            }
        }
    }

    /**
     * What's known about one guide channel: how many listings it had, how far ahead they go and
     * how many are placeholders ("Programming"…). [hasRows] false: the listings themselves aren't
     * kept (no playlist channel uses this guide channel), only these numbers.
     */
    class StagedMeta(val count: Int, val lastStop: Long, val placeholders: Int, val hasRows: Boolean = true)

    /**
     * A guide file as it was last read: its stamp, when, the guide channels kept from it, and
     * how many channels it [listed] before its first show (those were matched by their names and
     * ids; 0: none, so its shows were matched by their channel ids alone).
     */
    class SourceState(val stamp: String, val made: Long, val meta: Map<String, StagedMeta>, val listed: Int)

    /** One guide file being read in: [add] each guide channel's shows, then [finish] (or [abort]). */
    inner class SourceWriter internal constructor(private val src: String) {
        private val db = writableDatabase
        private var fullStatement: android.database.sqlite.SQLiteStatement? = null
        private var tailStatement: android.database.sqlite.SQLiteStatement? = null
        private var tailSize = 0
        // Pack a fixed-size INSERT across guide channels without allocating a wrapper per listing.
        private val pendingGids = LongArray(SOURCE_INSERT_ROWS)
        private val pendingPrograms = arrayOfNulls<EpgProgram>(SOURCE_INSERT_ROWS)
        private var pendingSize = 0
        private var rows = 0
        private val gids = HashMap<String, Long>()
        private val meta = HashMap<String, LongArray>() // count, lastStop, placeholders
        private val countedOnly = HashSet<String>()
        /** Guide channels the file listed in more than one part (see [oneSchedule]). */
        private val repeated = HashSet<String>()
        private var open = true
        /** [finish] went all the way through: nothing left for [abort] to clear. */
        private var stored = false

        init {
            // A read that never finished (the app was closed part-way): what it left goes first.
            markUnfinishedDead(db, src)
            purgeDead()
            db.beginTransaction()
        }

        private fun statement(size: Int): android.database.sqlite.SQLiteStatement {
            check(open) { "Source writer is closed" }
            fun compile() = db.compileStatement(
                "INSERT INTO listings ($FULL_COLUMNS) VALUES " + List(size) { LISTING_VALUES }.joinToString(",")
            )
            if (size == SOURCE_INSERT_ROWS) return fullStatement ?: compile().also { fullStatement = it }
            if (tailSize != size) {
                tailStatement?.close()
                tailStatement = null
                tailSize = size
            }
            return tailStatement ?: compile().also { tailStatement = it }
        }

        private fun closeStatements() {
            runCatching { fullStatement?.close() }; fullStatement = null
            runCatching { tailStatement?.close() }; tailStatement = null
        }

        private fun flushListings() {
            if (pendingSize == 0) return
            val stmt = statement(pendingSize)
            try {
                for (index in 0 until pendingSize) {
                    bindListingValues(stmt, index * LISTING_COLUMNS, pendingGids[index], checkNotNull(pendingPrograms[index]), 0L)
                }
                stmt.executeInsert()
            } finally {
                stmt.clearBindings()
            }
            clearPendingListings()
        }

        private fun clearPendingListings() {
            pendingPrograms.fill(null, toIndex = pendingSize)
            pendingSize = 0
        }

        private fun gidFor(xid: String): Long = gids.getOrPut(xid) {
            db.insertOrThrow("guide_ch", null, ContentValues().apply { put("src", src); put("xid", xid); put("state", PENDING) })
        }

        /**
         * [keepRows] false: the shows are only counted (how many, how far ahead, how many
         * placeholders), not stored. For a guide channel no playlist channel used last time: it
         * can still be compared with other guides, without its listings being written and then
         * deleted again at every update.
         */
        /** How many shows this read has stored so far, and when the last of them ends. */
        fun progress(): Pair<Long, Long> {
            var count = 0L
            var lastStop = 0L
            meta.forEach { (xid, m) ->
                if (xid in countedOnly) return@forEach // only counted, not stored
                count += m[0]; if (m[1] > lastStop) lastStop = m[1]
            }
            return count to lastStop
        }

        fun add(xid: String, programs: List<EpgProgram>, isPlaceholder: (String) -> Boolean, keepRows: Boolean = true) {
            if (programs.isEmpty()) return
            check(open) { "Guide source is closed" }
            if (keepRows && meta[xid]?.let { it[0] > 0 } == true) repeated += xid
            val gid = gidFor(xid)
            val m = meta.getOrPut(xid) { LongArray(3) }
            if (!keepRows) countedOnly += xid
            // Counted as the file gives them (picking between guides goes by these), empty
            // entries included; but those aren't stored: the guide shows a gap the same way.
            for (p in programs) {
                m[0]++
                if (p.stopMs > m[1]) m[1] = p.stopMs
                if (isPlaceholder(p.title)) m[2]++
                if (keepRows && !isEmptyListing(p)) {
                    pendingGids[pendingSize] = gid
                    pendingPrograms[pendingSize++] = p
                    if (pendingSize == SOURCE_INSERT_ROWS) flushListings()
                }
            }
            if (!keepRows) return
            rows += programs.size
            // Written in parts, so the database's pending changes stay small on big guides.
            if (rows >= 50_000) {
                flushListings()
                rows = 0
                db.setTransactionSuccessful(); db.endTransaction(); db.beginTransaction()
            }
        }

        /**
         * The file is in: the playlist channels using this guide move over to the new listings,
         * and the file's stamp and channel list are stored. [kept]: every guide channel this
         * read was meant to keep, with or without listings in the hours kept (so next time it's
         * clear they were looked for). [listed]: see [SourceState]. [extraIds]: channel ids its
         * shows mention that aren't in its channel list. Returns what was read for each guide
         * channel.
         */
        fun finish(
            stamp: String,
            channels: List<Triple<String, List<String>, String?>>,
            kept: Collection<String>,
            listed: Int = channels.size,
            extraIds: Collection<String> = emptyList(),
            /** Start of the hours kept ("Past Shows Kept"): shows from before still in it are carried over. 0: none. */
            keepFrom: Long = 0L,
            isPlaceholder: (String) -> Boolean = { false }
        ): Map<String, StagedMeta> {
            flushListings()
            kept.forEach { gidFor(it) }
            if (repeated.isNotEmpty()) runCatching { oneSchedule() }
                .onFailure { if (it is android.database.sqlite.SQLiteFullException) throw it }
            val upd = db.compileStatement("UPDATE guide_ch SET cnt = ?, last_stop = ?, placeholders = ? WHERE gid = ?")
            meta.forEach { (xid, m) ->
                upd.clearBindings()
                upd.bindLong(1, m[0]); upd.bindLong(2, m[1]); upd.bindLong(3, m[2]); upd.bindLong(4, gids.getValue(xid))
                upd.executeUpdateDelete()
            }
            upd.close()
            changes++
            var ok = false
            try {
                val previousStarts = linkedSourceStarts(db, src)
                // The guide channels this file had before: channels pointing at them now point at
                // the new ones (or at nothing, when the file no longer has that guide channel).
                val old = ArrayList<Pair<Long, String>>()
                db.rawQuery("SELECT gid, xid FROM guide_ch WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf(src)).use { c ->
                    while (c.moveToNext()) old += c.getLong(0) to c.getString(1)
                }
                // Shows that already aired and the new file no longer has (many guides start at
                // "now", or put "No information" over yesterday): kept, so the guide and catch-up
                // still show them for as long as Past Shows Kept says.
                if (keepFrom > 0L) runCatching { carryPastShows(old, keepFrom, System.currentTimeMillis(), isPlaceholder) }
                    .onFailure { if (it is android.database.sqlite.SQLiteFullException) throw it }
                val move = db.compileStatement("UPDATE chan SET gid = ? WHERE gid = ?")
                val drop = db.compileStatement("DELETE FROM chan WHERE gid = ?")
                old.forEach { (oldGid, xid) ->
                    val now = gids[xid]
                    if (now != null) { move.clearBindings(); move.bindLong(1, now); move.bindLong(2, oldGid); move.executeUpdateDelete() }
                    else { drop.clearBindings(); drop.bindLong(1, oldGid); drop.executeUpdateDelete() }
                }
                move.close(); drop.close()
                db.execSQL("UPDATE guide_ch SET state = $DEAD WHERE src = ? AND state IN ($LIVE, $EMPTIED)", arrayOf<Any>(src))
                db.execSQL("UPDATE guide_ch SET state = $LIVE WHERE src = ? AND state = $PENDING", arrayOf<Any>(src))
                countedOnly.forEach { xid ->
                    db.execSQL("UPDATE guide_ch SET state = $EMPTIED WHERE gid = ?", arrayOf<Any>(gids.getValue(xid)))
                }
                db.delete("guide_src_channels", "src = ?", arrayOf(src))
                val ch = db.compileStatement("INSERT INTO guide_src_channels (src, xid, names, icon) VALUES (?,?,?,?)")
                channels.forEach { (id, names, icon) ->
                    ch.clearBindings()
                    ch.bindString(1, src); ch.bindString(2, id)
                    if (names.isEmpty()) ch.bindNull(3) else ch.bindString(3, names.joinToString("\u001F"))
                    icon?.let { ch.bindString(4, it) } ?: ch.bindNull(4)
                    ch.executeInsert()
                }
                ch.close()
                if (extraIds.isNotEmpty()) {
                    val ex = db.compileStatement("INSERT INTO guide_src_channels (src, xid, extra) VALUES (?,?,1)")
                    extraIds.forEach { id -> ex.clearBindings(); ex.bindString(1, src); ex.bindString(2, id); ex.executeInsert() }
                    ex.close()
                }
                db.insertWithOnConflict("guide_src", null, ContentValues().apply {
                    put("src", src); put("stamp", stamp); put("made", System.currentTimeMillis()); put("listed", listed)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                putRevision(db, listOfNotNull(previousStarts, linkedSourceStarts(db, src)))
                db.setTransactionSuccessful()
                ok = true
            } finally {
                open = false
                try { db.endTransaction() } finally { changes++ }
            }
            // Only once the save really went through (it can still fail here when storage is full).
            stored = ok
            closeStatements()
            // The listings this file had before, a batch at a time.
            runCatching { purgeDead() }
            return gids.keys.associateWith { xid ->
                val m = meta[xid]
                StagedMeta(m?.get(0)?.toInt() ?: 0, m?.get(1) ?: 0L, m?.get(2)?.toInt() ?: 0, hasRows = xid !in countedOnly)
            }
        }

        /**
         * Some guide files list a channel several times over, further down the file: the same
         * schedule again, a copy an hour early, another source's titles. Each part was tidied on
         * its own, so they ended up on top of each other (two shows on at once, and each screen
         * picking its own). Here each such channel is left with one schedule: times the file
         * gives most often win, then the part listed first; a show running into the next by up
         * to 5 minutes still counts as following it. Only these channels are looked at again.
         */
        private fun oneSchedule() {
            val drop = db.compileStatement("DELETE FROM listings WHERE rowid = ?")
            var fixed = 0
            try {
                for (xid in repeated) {
                    val gid = gids[xid] ?: continue
                    // start, stop -> how often listed, first rowid; every rowid in order.
                    class Slot(val start: Long, val stop: Long, val first: Long) { var listed = 0; val rows = ArrayList<Long>(2) }
                    val slots = LinkedHashMap<Pair<Long, Long>, Slot>()
                    db.rawQuery("SELECT rowid, start, stop FROM listings WHERE gid = ? ORDER BY rowid", arrayOf(gid.toString())).use { c ->
                        while (c.moveToNext()) {
                            val start = c.getLong(1); val stop = c.getLong(2)
                            val slot = slots.getOrPut(start to stop) { Slot(start, stop, c.getLong(0)) }
                            slot.listed++; slot.rows += c.getLong(0)
                        }
                    }
                    val kept = java.util.TreeMap<Long, Long>() // start -> stop
                    var changed = false
                    for (slot in slots.values.sortedWith(compareByDescending<Slot> { it.listed }.thenBy { it.first })) {
                        val soft = minOf(5 * 60_000L, (slot.stop - slot.start) / 2)
                        val prev = kept.floorEntry(slot.start)
                        val next = kept.ceilingEntry(slot.start)
                        val clash = (prev != null && prev.value - minOf(5 * 60_000L, (prev.value - prev.key) / 2) > slot.start) ||
                            (next != null && next.key < slot.stop - soft) ||
                            kept.subMap(slot.start, false, slot.stop - soft, false).isNotEmpty()
                        val extra = if (clash) slot.rows else slot.rows.drop(1)
                        if (!clash) kept[slot.start] = slot.stop
                        extra.forEach { id -> drop.clearBindings(); drop.bindLong(1, id); drop.executeUpdateDelete(); changed = true }
                    }
                    if (changed) fixed++
                }
            } finally {
                runCatching { drop.close() }
            }
            if (fixed > 0) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide: $fixed channels listed more than once in the file now have one schedule")
        }

        /**
         * For each guide channel the file had before and still has: the shows from before that
         * ended between [from] and [until] go to the new listings wherever the new file has no
         * real show at that time (a placeholder there gives way, unless it runs on past [until]).
         * Inside the read's transaction, a few hundred guide channels at a time.
         */
        private fun carryPastShows(old: List<Pair<Long, String>>, from: Long, until: Long, isPlaceholder: (String) -> Boolean) {
            val pairs = old.mapNotNull { (oldGid, xid) ->
                val now = gids[xid]
                if (now == null || xid in countedOnly) null else oldGid to now
            }
            if (pairs.isEmpty()) return
            // Moved, not copied: the old guide channels are thrown away right after (in the same
            // transaction), so there's no need to write each show a second time.
            val copy = db.compileStatement("UPDATE listings SET gid = ? WHERE rowid = ?")
            val drop = db.compileStatement("DELETE FROM listings WHERE rowid = ?")
            try {
                for (part in pairs.chunked(200)) {
                    val newOf = HashMap<Long, Long>(part.size * 2)
                    part.forEach { (o, n) -> newOf[o] = n }
                    // The new file's shows in those hours: rowid, start, stop, 1 = placeholder.
                    val fresh = HashMap<Long, ArrayList<LongArray>>()
                    db.rawQuery(
                        "SELECT gid, rowid, start, stop, title FROM listings WHERE gid IN (${part.joinToString(",") { it.second.toString() }}) AND start < ? AND stop > ?",
                        arrayOf(until.toString(), from.toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            fresh.getOrPut(c.getLong(0)) { ArrayList() } +=
                                longArrayOf(c.getLong(1), c.getLong(2), c.getLong(3), if (isPlaceholder(c.getString(4))) 1L else 0L)
                        }
                    }
                    // Moved once the read is done (a cursor reads in windows, and rows moving out from
                    // under it would make it skip some).
                    val moves = ArrayList<LongArray>()
                    db.rawQuery(
                        "SELECT gid, rowid, start, stop, title FROM listings WHERE gid IN (${part.joinToString(",") { it.first.toString() }}) AND stop > ? AND stop <= ? ORDER BY gid, start",
                        arrayOf(from.toString(), until.toString())
                    ).use { c ->
                        while (c.moveToNext()) {
                            if (isPlaceholder(c.getString(4))) continue
                            val newGid = newOf[c.getLong(0)] ?: continue
                            val start = c.getLong(2); val stop = c.getLong(3)
                            val rows = fresh.getOrPut(newGid) { ArrayList() }
                            // A real show then, or a placeholder still running after now: the new file wins.
                            if (rows.any { it[1] < stop && it[2] > start && (it[3] == 0L || it[2] > until) }) continue
                            rows.removeAll { r ->
                                val gone = r[3] == 1L && r[1] < stop && r[2] > start
                                if (gone && r[0] > 0L) { drop.clearBindings(); drop.bindLong(1, r[0]); drop.executeUpdateDelete() }
                                gone
                            }
                            moves += longArrayOf(newGid, c.getLong(1))
                            rows += longArrayOf(0L, start, stop, 0L)
                        }
                    }
                    for (m in moves) { copy.clearBindings(); copy.bindLong(1, m[0]); copy.bindLong(2, m[1]); copy.executeUpdateDelete() }
                }
            } finally {
                runCatching { copy.close() }; runCatching { drop.close() }
            }
        }

        /** Something went wrong: what this read wrote is dropped, and the guide stays as it was. */
        fun abort() {
            // Also after a [finish] that failed part-way (storage full): its new rows were left
            // waiting to be deleted until the next update, taking up the space that ran out.
            if (stored) return
            clearPendingListings()
            val wasOpen = open
            open = false
            if (wasOpen) runCatching { db.endTransaction() }
            closeStatements()
            runCatching { markUnfinishedDead(db, src); purgeDead() }
        }
    }

    /** A clear-up is waiting to run or running, so asking again doesn't queue another. */
    internal val clearUpQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    /** One low-priority thread of its own, so a clear-up never takes a thread guide updates need. */
    internal val clearUpThread by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "nuvio-tidy").apply { isDaemon = true }
        }
    }

    /** What the sports-shows table holds: the guide it came from, the time span read, how many shows. */
    class SportsRowsInfo(
        val stamp: String, val rev: Long, val fromMs: Long, val toMs: Long, val rows: Int,
        val formatVersion: Int, val textBytes: Long, val wordCount: Int, val wordTextBytes: Long
    )

    /**
     * Rebuilds the sports-shows table: [add] each show, then [finish] (or [abort]). Shows are written
     * a couple of thousand at a time in short steps, so a guide update never waits long behind it.
     */
    inner class SportsRowsWriter internal constructor() {
        private val db = writableDatabase
        private val startedAt = changes
        private val buffer = ArrayList<Array<Any?>>(BATCH)
        private var bufferedTextBytes = 0L
        private var totalTextBytes = 0L
        private var open = true
        var rows = 0
            private set

        init {
            db.beginTransaction()
            try {
                ensureSportsTables(db)
                // Cleared first: a table that's half rebuilt is never taken for a finished one.
                db.delete("meta", "k = ?", arrayOf("sports_rows"))
                db.delete("sports_rows", null, null)
                db.delete("sports_words", null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        fun add(ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
            buffer += arrayOf(ch, start, stop, title, descr, cat, nt, nd)
            val textBytes = (ch.length.toLong() + title.length + (descr?.length ?: 0) +
                (cat?.length ?: 0) + nt.length + nd.length) * 2
            bufferedTextBytes += textBytes
            totalTextBytes += textBytes
            rows++
            if (buffer.size >= BATCH || bufferedTextBytes >= 2L * 1024 * 1024) {
                db.beginTransaction(); try { flush(); db.setTransactionSuccessful() } finally { db.endTransaction() }
            }
        }

        /** Writes what's waiting, inside the caller's transaction. */
        private fun flush() {
            if (buffer.isEmpty()) return
            val stmt = db.compileStatement("INSERT INTO sports_rows (ch, start, stop, title, descr, cat, nt, nd) VALUES (?,?,?,?,?,?,?,?)")
            for (r in buffer) {
                stmt.clearBindings()
                stmt.bindString(1, r[0] as String); stmt.bindLong(2, r[1] as Long); stmt.bindLong(3, r[2] as Long)
                stmt.bindString(4, r[3] as String)
                (r[4] as String?)?.let { stmt.bindString(5, it) } ?: stmt.bindNull(5)
                (r[5] as String?)?.let { stmt.bindString(6, it) } ?: stmt.bindNull(6)
                stmt.bindString(7, r[6] as String); stmt.bindString(8, r[7] as String)
                stmt.executeInsert()
            }
            stmt.close()
            buffer.clear()
            bufferedTextBytes = 0L
        }

        /** Marks the table finished for guide [rev] — unless the guide changed while it was read (then it's left unfinished, never used). */
        fun finish(rev: Long, fromMs: Long, toMs: Long, words: Collection<String>): Boolean {
            if (!open) return false
            open = false
            db.beginTransaction()
            try {
                flush()
                val ok = changes == startedAt
                if (ok) {
                    val w = db.compileStatement("INSERT OR IGNORE INTO sports_words (w) VALUES (?)")
                    words.forEach { w.clearBindings(); w.bindString(1, it); w.executeInsert() }
                    w.close()
                    db.insertWithOnConflict("meta", null, ContentValues().apply {
                        put("k", "sports_rows")
                        put("v", "$rev|$fromMs|$toMs|$rows|${System.currentTimeMillis()}|$SPORTS_ROWS_FORMAT|$totalTextBytes|${words.size}|${words.sumOf { it.length.toLong() * 2 }}")
                    }, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
                return ok
            } finally {
                db.endTransaction()
            }
        }

        /** Something went wrong: the table stays unfinished (never used) until the next rebuild. */
        fun abort() {
            open = false
            buffer.clear()
            bufferedTextBytes = 0L
        }
    }

    /** [scanListings] over the sports-shows table, with each show's cleaned-up title and description. */
    fun scanSportsRows(
        fromMs: Long,
        toMs: Long,
        minStopMs: Long,
        onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) -> Unit
    ) {
        // Keep the original guide traversal order (the insertion order), including aliases and
        // ties, so which duplicate listing names an event stays the same as the full scan.
        val sql = "SELECT ch, start, stop, title, descr, cat, nt, nd FROM sports_rows INDEXED BY sports_rows_start WHERE start >= ? AND start < ? AND stop > ? ORDER BY rowid"
        readableDatabase.rawQuery(sql, arrayOf(fromMs.toString(), toMs.toString(), minStopMs.toString())).use { c ->
            while (c.moveToNext()) {
                onRow(
                    c.getString(0), c.getLong(1), c.getLong(2), c.getString(3),
                    if (c.isNull(4)) null else c.getString(4),
                    if (c.isNull(5)) null else c.getString(5),
                    c.getString(6), c.getString(7)
                )
            }
        }
    }

    companion object {
        /**
         * Entries that only say there's nothing listed ("No information", "No Program Guide
         * Available"…, with no description): not stored, since the guide shows a gap the same
         * way. Narrower than the placeholders guide picking counts ("To be announced", "Paid
         * programming" are still stored).
         */
        private val EMPTY_TITLES = Regex(
            """(no information|no info|no program information|no programme information|no data|no epg|""" +
                """not available|information not available|no program guide available|no programme guide available)\.?"""
        )

        fun isEmptyListing(p: EpgProgram): Boolean =
            p.description.isNullOrBlank() && p.title.length < 40 && EMPTY_TITLES.matches(p.title.trim().lowercase())

        /** Published sports index includes measured capacity metadata; legacy tables rebuild lazily. */
        internal const val SPORTS_ROWS_FORMAT = 2
        /** A guide channel made for one playlist channel's own listings (Xtream archive, no guide file). */
        const val OWN_SOURCE = "__own__"

        // A guide channel row's state.
        /** Being written by a read that hasn't finished: nothing points at it yet. */
        internal const val PENDING = 0
        /** In use, with its listings stored. */
        internal const val LIVE = 1
        /** Read, but no playlist channel uses it: its listings aren't kept. */
        internal const val EMPTIED = 2
        /** To be deleted with its listings (replaced by a newer read, or its guide file is gone). */
        internal const val DEAD = 3
    }
}

/** Longest single listing assumed when reading a time window (longer ones are very rare). */
internal const val HOUR_MS = 60L * 60 * 1000
internal const val MAX_SHOW_MS = 6 * HOUR_MS
internal const val LIGHT_COLUMNS = "gid, start, stop, title, ep, icon, provider_id, provider_source, english_title, only_non_english"
internal const val FULL_COLUMNS = "gid, start, stop, title, descr, cat, ep, icon, year, people, provider_id, provider_source, english_title, only_non_english"

/** Sports shows written to their table at a time (see [EpgDatabase.SportsRowsWriter]). */
private const val BATCH = 2_000

private const val LISTING_COLUMNS = 14
internal const val LISTING_VALUES = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
/** Keep each batch below the 999-variable limit on older Android SQLite builds. */
private const val SOURCE_INSERT_ROWS = 999 / LISTING_COLUMNS

/** Guide channels asked for in one query. */
internal const val GID_CHUNK = 400

/** Guide channels whose listings are deleted in one step. */
internal const val PURGE_BATCH = 40
/** Channel links read per query: well inside one read's worth, however long the channel names. */
internal const val LINK_PAGE = 1000
internal const val LINK_READ_TRIES = 3
internal const val LINK_READ_RETRY_MS = 150L
/** Break between clear-up steps, so the screen and guide reads get the processor and the database. */
internal const val PURGE_PAUSE_MS = 30L
/** How long a background clear-up waits first, so it doesn't land while the app is opening. */
internal const val CLEAR_UP_DELAY_MS = 20_000L
