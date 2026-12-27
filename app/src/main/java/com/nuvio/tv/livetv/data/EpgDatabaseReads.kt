package com.nuvio.tv.livetv.data

import android.database.Cursor
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.data.EpgDatabase.Group
import com.nuvio.tv.livetv.data.EpgDatabase.Link

/**
 * Which guide channel each of these playlist channels points at ([keys] null: every channel).
 *
 * Read in pages small enough to come back in one go: a big playlist's channel list read in one
 * query is fetched in several pieces, and a guide update rewriting the list between pieces made
 * the next piece fail ("Couldn't read row … from CursorWindow"), closing the app. If the list
 * changed while it was being read (or a read still failed), it's read again.
 */
internal fun EpgDatabase.links(keys: Collection<String>?): List<Link> =
    readStableLinks(emptyList()) { readLinks(keys) }
internal inline fun <T : Any> EpgDatabase.readStableLinks(fallback: T, read: () -> T): T {
    repeat(LINK_READ_TRIES) { attempt ->
        val at = changes
        val got = try {
            read()
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (e: IllegalStateException) {
            null
        } catch (e: android.database.sqlite.SQLiteException) {
            null
        }
        if (got != null && changes == at) return got
        if (attempt < LINK_READ_TRIES - 1) Thread.sleep(LINK_READ_RETRY_MS)
    }
    // Still changing: the last complete read (or nothing this time) rather than closing the app.
    return try {
        read()
    } catch (cancelled: java.util.concurrent.CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        fallback
    } catch (_: android.database.sqlite.SQLiteException) {
        fallback
    }
}

private val hasListingSql = """EXISTS (SELECT 1 FROM listings l WHERE l.gid = c.gid
    AND l.start >= ? - c.sh AND l.stop > ? - c.sh)"""

/** Classify only the selected group, without decoding programme objects. */
internal fun EpgDatabase.listedKeys(atMs: Long, keys: List<String>, checkpoint: () -> Unit = {}): Set<String> {
    val earliest = (atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString()
    return buildSet {
        for (page in keys.asSequence().chunked(400)) {
            checkpoint()
            val marks = page.joinToString(",") { "?" }
            val sql = "SELECT c.ch FROM chan c WHERE c.ch IN ($marks) AND $hasListingSql"
            readableDatabase.rawQuery(sql, arrayOf(*page.toTypedArray(), earliest, atMs.toString())).use { cursor ->
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }
}

internal data class StoredCoverage(val hasListings: Boolean, val matchedWithListings: Int)

/**
 * Same indexed eligibility test as nowNext, including future-only and shifted channels.
 * A fresh guide only needs proof of one listing. When the hole check is due, count
 * aliases separately, in interruptible pages, without reading titles or building lists.
 * A changed revision is inconclusive, never evidence of a missing guide.
 */
internal fun EpgDatabase.storedCoverage(
    atMs: Long, countMatches: Boolean, checkpoint: () -> Unit = {}
): StoredCoverage? {
    val revision = changes
    val args = arrayOf((atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString(), atMs.toString())
    val eligible = hasListingSql
    var after = 0L
    var any = false
    var matched = 0
    val auto = if (countMatches) "EXISTS (SELECT 1 FROM auto a WHERE a.ch = c.ch)" else "0"
    // Keep LIMIT inside the subquery so even a completely expired guide yields
    // the connection between pages. The first page is small on a warm guide.
    val page = if (countMatches) LINK_PAGE else 128
    val query = """SELECT c.rowid, $eligible, $auto FROM
        (SELECT rowid AS rowid, ch, gid, sh FROM chan WHERE rowid > ? ORDER BY rowid LIMIT $page) c
        ORDER BY c.rowid"""
    while (true) {
        checkpoint()
        if (revision != changes) return null
        var rows = 0
        readableDatabase.rawQuery(query, arrayOf(*args, after.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                rows++
                after = cursor.getLong(0)
                if (cursor.getInt(1) == 0) continue
                any = true
                if (!countMatches) break
                if (cursor.getInt(2) != 0) matched++
            }
        }
        if (rows < page || (any && !countMatches)) break
    }
    checkpoint()
    return StoredCoverage(any, matched).takeIf { revision == changes }
}
internal inline fun EpgDatabase.forEachLinkRow(columns: String, consume: (Cursor) -> Unit) {
    val db = readableDatabase
    var after = 0L
    while (true) {
        var read = 0
        db.rawQuery(
            "SELECT rowid, $columns FROM chan WHERE rowid > ? ORDER BY rowid LIMIT $LINK_PAGE",
            arrayOf(after.toString())
        ).use { c ->
            while (c.moveToNext()) {
                after = c.getLong(0)
                consume(c)
                read++
            }
        }
        if (read < LINK_PAGE) break
    }
}
internal fun EpgDatabase.readLinks(keys: Collection<String>?): List<Link> {
    val out = ArrayList<Link>()
    if (keys == null) {
        forEachLinkRow("ch, gid, sh") { c -> out += Link(c.getString(1), c.getLong(2), c.getLong(3)) }
    } else {
        val db = readableDatabase
        keys.distinct().chunked(400).forEach { part ->
            db.rawQuery("SELECT ch, gid, sh FROM chan WHERE ch IN (" + part.joinToString(",") { "?" } + ")", part.toTypedArray()).use { c ->
                while (c.moveToNext()) out += Link(c.getString(0), c.getLong(1), c.getLong(2))
            }
        }
    }
    return out
}
internal fun EpgDatabase.groups(links: List<Link>): List<Group> =
    links.groupBy { it.sh }.map { (sh, list) ->
        val byGid = HashMap<Long, MutableList<String>>()
        list.forEach { byGid.getOrPut(it.gid) { ArrayList(1) } += it.ch }
        Group(sh, byGid)
    }
/**
 * Every channel's guide channel, grouped. Searches across the whole guide (Sports, Calendar)
 * come in bursts of many small ones, so the last answer is kept for as long as nothing has
 * been written, and only as long as memory allows (it's let go when memory runs short).
 */
internal fun EpgDatabase.allGroups(): List<Group> {
    val at = changes
    allGroupsCache?.let { (stamp, ref) -> if (stamp == at) ref.get()?.let { return it } }
    val built = readStableLinks(emptyList()) { readAllGroups() }
    if (changes == at && !PlaybackMemory.compact.value) allGroupsCache = at to java.lang.ref.SoftReference(built)
    return built
}
/**
 * Every channel's guide channel, grouped as it's read a page at a time: no list of every
 * link is built first (on huge playlists that list and the groups made from it were both in
 * memory at once, right after a guide update).
 */
internal fun EpgDatabase.readAllGroups(): List<Group> {
    val byShift = LinkedHashMap<Long, HashMap<Long, MutableList<String>>>()
    forEachLinkRow("ch, gid, sh") { c ->
        byShift.getOrPut(c.getLong(3)) { HashMap() }.getOrPut(c.getLong(2)) { ArrayList(1) } += c.getString(1)
    }
    return byShift.map { (sh, byGid) -> Group(sh, byGid) }
}

/** Read requested links directly into their identity groups in bounded, cancellable pages. */
internal fun EpgDatabase.nowNextGroups(keys: Collection<String>, checkpoint: (() -> Unit)?): List<Group> {
    val byShift = LinkedHashMap<Long, HashMap<Long, MutableList<String>>>()
    val db = readableDatabase
    val batch = ArrayList<String>(400)
    fun readBatch() {
        checkpoint?.invoke()
        val marks = batch.joinToString(",") { "?" }
        db.rawQuery("SELECT ch, gid, sh FROM chan WHERE ch IN ($marks)", batch.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                byShift.getOrPut(c.getLong(2)) { HashMap() }
                    .getOrPut(c.getLong(1)) { ArrayList(1) }.add(c.getString(0))
            }
        }
        batch.clear()
    }
    for (key in keys) {
        batch.add(key)
        if (batch.size == 400) readBatch()
    }
    if (batch.isNotEmpty()) readBatch()
    return byShift.map { (shift, byGid) -> Group(shift, byGid) }
}
/** Read just the mapped playlist keys so startup does not build the guide search groups. */
fun EpgDatabase.mappedChannels(): Set<String> = readStableLinks(emptySet()) {
    buildSet { forEachLinkRow("ch") { add(it.getString(1)) } }
}

/** Check saved priority channels without scanning the guide's entire channel map. */
internal fun EpgDatabase.mappedChannels(channels: List<String>): Set<String> =
    links(channels).mapTo(HashSet()) { it.ch }

internal fun EpgDatabase.releaseReadCache() { allGroupsCache = null }
/**
 * Listings in [fromMs, toMs), by channel, in time order.
 *  - [light]: just the parts the guide grid needs (title, times, episode, image), without
 *    descriptions and cast. Several times quicker to read and much smaller in memory;
 *    details are fetched for the show you're looking at ([program]).
 *  - [channels]: only these channels (the group on screen first, the rest afterwards).
 * Channels that share a guide channel (and time shift) get the very same list.
 */
fun EpgDatabase.range(
    fromMs: Long,
    toMs: Long,
    onlyChannel: String? = null,
    light: Boolean = false,
    channels: Collection<String>? = null,
    checkpoint: (() -> Unit)? = null
): Map<String, List<EpgProgram>> {
    // A guide file swapped in while this was reading (channels moved to new guide channel
    // rows, the old listings being deleted): read again, so nothing comes back half there.
    repeat(2) {
        val at = changes
        val got = rangeOnce(fromMs, toMs, onlyChannel, light, channels, checkpoint)
        if (changes == at) return got
    }
    return rangeOnce(fromMs, toMs, onlyChannel, light, channels, checkpoint)
}
/** At most two rows per guide identity/shift, shared by every alias. */
fun EpgDatabase.nowNext(
    atMs: Long,
    channels: Collection<String>? = null,
    reusableChannels: Collection<String> = emptyList(),
    reuse: Map<String, List<EpgProgram>> = emptyMap(),
    reuseRevision: Long = -1,
    checkpoint: (() -> Unit)? = null
): Map<String, List<EpgProgram>> {
    repeat(3) { attempt ->
        val revision = changes
        val known = if (revision == reuseRevision) reusableChannels.toHashSet() else emptySet()
        val out = HashMap<String, List<EpgProgram>>()
        val identities = ProgrammeIdentityPool()
        val wanted = if (channels == null) allGroups() else readStableLinks(emptyList()) {
            nowNextGroups(if (channels is Set<String>) channels else channels.toSet(), checkpoint)
        }
        wanted.forEach { group ->
            val unread = ArrayList<Long>()
            group.byGid.forEach { (gid, aliases) ->
                val reused = aliases.firstOrNull { it in known }
                if (reused == null) unread += gid
                else reuse[reused]?.takeIf { it.isNotEmpty() }?.let { rows -> aliases.forEach { out[it] = rows } }
            }
            val from = atMs - group.shiftMs
            // Bounded compound queries avoid one JNI/CursorWindow round-trip per identity.
            // Nested ordered LIMIT works on API24 SQLite; no window functions are needed.
            for (firstIndex in unread.indices step 60) {
                checkpoint?.invoke()
                val part = unread.subList(firstIndex, minOf(firstIndex + 60, unread.size))
                val query = part.joinToString(" UNION ALL ") {
                    "SELECT * FROM (SELECT $LIGHT_COLUMNS FROM listings WHERE gid = ? AND start >= ? AND stop > ? ORDER BY start LIMIT 2)"
                }
                val args = part.flatMap { listOf(it.toString(), (from - MAX_SHOW_MS - 3 * HOUR_MS).toString(), from.toString()) }.toTypedArray()
                val lists = HashMap<Long, ArrayList<EpgProgram>>()
                readableDatabase.rawQuery(query, args).use { c ->
                    while (c.moveToNext()) lists.getOrPut(c.getLong(0)) { ArrayList(2) } += lightProgram(c, group.shiftMs, identities)
                }
                for (gid in part) {
                    val first = lists[gid].orEmpty()
                    // Preserve Home's next = first start >= current.stop rule even for a
                    // provider archive containing overlapping rows.
                    val rows = if (first.size == 2 && first[1].startMs < first[0].stopMs) {
                        val next = readableDatabase.rawQuery(
                            "SELECT $LIGHT_COLUMNS FROM listings WHERE gid = ? AND start >= ? AND stop > ? ORDER BY start LIMIT 1",
                            arrayOf(gid.toString(), (first[0].stopMs - group.shiftMs).toString(), from.toString())
                        ).use { c -> if (c.moveToFirst()) lightProgram(c, group.shiftMs, identities) else null }
                        listOfNotNull(first[0], next)
                    } else first
                    if (rows.isNotEmpty()) group.byGid.getValue(gid).forEach { out[it] = rows }
                }
            }
        }
        if (changes == revision || attempt == 2) return out
    }
    error("Unreachable")
}

/** The earliest-starting listing still on at [atMs]. Shared aliases get the same model. */
internal fun EpgDatabase.currentProgramsAt(
    atMs: Long,
    channels: List<String>,
    checkpoint: (() -> Unit)? = null,
): Map<String, EpgProgram> {
    if (channels.isEmpty()) return emptyMap()
    val at = atMs.toString()
    val earliest = (atMs - MAX_SHOW_MS - 3 * HOUR_MS).toString()
    repeat(3) { attempt ->
        val revision = changes
        val out = HashMap<String, EpgProgram>()
        val identities = ProgrammeIdentityPool()
        val byShift = HashMap<Long, MutableMap<Long, EpgProgram>>()
        for (part in channels.chunked(300)) {
            checkpoint?.invoke()
            val placeholders = part.joinToString(",") { "?" }
            val query = """
                SELECT $LIGHT_COLUMNS, ch, shift_ms, listing_id FROM (
                    SELECT p.*, c.ch, c.sh AS shift_ms, p.rowid AS listing_id
                    FROM chan c JOIN listings p ON p.rowid = (
                        SELECT l.rowid FROM listings l
                        WHERE l.gid = c.gid AND l.start >= ? - c.sh
                        AND l.start <= ? - c.sh AND l.stop > ? - c.sh
                        ORDER BY l.start LIMIT 1
                    )
                    WHERE c.ch IN ($placeholders)
                )
            """.trimIndent()
            val args = arrayOf(earliest, at, at, *part.toTypedArray())
            readableDatabase.rawQuery(query, args).use { cursor ->
                val channelColumn = cursor.getColumnIndexOrThrow("ch")
                val shiftColumn = cursor.getColumnIndexOrThrow("shift_ms")
                val listingColumn = cursor.getColumnIndexOrThrow("listing_id")
                while (cursor.moveToNext()) {
                    val shift = cursor.getLong(shiftColumn)
                    val listings = byShift.getOrPut(shift) { HashMap() }
                    out[cursor.getString(channelColumn)] = listings.getOrPut(cursor.getLong(listingColumn)) {
                        lightProgram(cursor, shift, identities)
                    }
                }
            }
        }
        if (changes == revision || attempt == 2) return out
    }
    error("Unreachable")
}
/**
 * Search keeps its complete six-hour semantics without retaining that window globally.
 * Check titles before constructing programme models; SQLite NOCASE would lose Unicode
 * matches compared with the UI's existing String.contains(ignoreCase = true).
 */
fun EpgDatabase.titleMatches(
    fromMs: Long,
    toMs: Long,
    query: String,
    channels: Collection<String>,
    checkpoint: (() -> Unit)? = null
): Map<String, EpgProgram> {
    repeat(3) { attempt ->
        val revision = changes
        val out = HashMap<String, EpgProgram>()
        val identities = ProgrammeIdentityPool()
        for (group in groups(links(channels))) {
            val found = HashSet<Long>()
            val from = fromMs - group.shiftMs
            for (part in group.byGid.keys.chunked(GID_CHUNK)) {
                checkpoint?.invoke()
                readableDatabase.rawQuery(
                    "SELECT $LIGHT_COLUMNS FROM listings WHERE gid IN (${part.joinToString(",")}) AND start >= ? AND start < ? AND stop > ? ORDER BY gid, start",
                    arrayOf((from - MAX_SHOW_MS - 3 * HOUR_MS).toString(), (toMs - group.shiftMs).toString(), from.toString())
                ).use { c ->
                    var read = 0
                    while (c.moveToNext()) {
                        if (read++ % 256 == 0) checkpoint?.invoke()
                        val gid = c.getLong(0)
                        if (gid in found || !c.getString(3).contains(query, ignoreCase = true)) continue
                        found += gid
                        val p = lightProgram(c, group.shiftMs, identities)
                        group.byGid[gid]?.forEach { out[it] = p }
                    }
                }
            }
        }
        if (changes == revision || attempt == 2) return out
    }
    error("Unreachable")
}
/**
 * Every airing of a show whose title contains [query] between [fromMs] and [toMs], on
 * [channels], soonest first (at most [limit]): (channel key, show). A guide channel several
 * playlist channels share is listed once, under the first eligible one in [channels].
 */
fun EpgDatabase.titleAirings(
    fromMs: Long,
    toMs: Long,
    query: String,
    channels: List<String>,
    limit: Int,
    checkpoint: (() -> Unit)? = null,
    eligible: (String, EpgProgram) -> Boolean = { _, _ -> true },
): List<Pair<String, EpgProgram>> {
    val order = HashMap<String, Int>(channels.size * 2)
    channels.forEachIndexed { i, k -> order.putIfAbsent(k, i) }
    val out = ArrayList<Pair<String, EpgProgram>>()
    val identities = ProgrammeIdentityPool()
    // LIKE narrows it down inside SQLite (letters A-Z without case); contains() decides.
    val like = "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    for (group in groups(links(channels))) {
        val from = fromMs - group.shiftMs
        for (part in group.byGid.keys.chunked(GID_CHUNK)) {
            checkpoint?.invoke()
            readableDatabase.rawQuery(
                "SELECT $LIGHT_COLUMNS FROM listings WHERE gid IN (${part.joinToString(",")}) AND start < ? AND stop > ? AND title LIKE ? ESCAPE '\\'",
                arrayOf((toMs - group.shiftMs).toString(), from.toString(), like)
            ).use { c ->
                var read = 0
                while (c.moveToNext()) {
                    if (read++ % 256 == 0) checkpoint?.invoke()
                    if (!c.getString(3).contains(query, ignoreCase = true)) continue
                    // The first channel sharing this listing may have no replay, even if a sibling does.
                    val program = lightProgram(c, group.shiftMs, identities)
                    val key = group.byGid[c.getLong(0)]?.asSequence()?.filter { eligible(it, program) }
                        ?.minByOrNull { order[it] ?: Int.MAX_VALUE } ?: continue
                    out += key to program
                }
            }
        }
    }
    out.sortWith(compareBy<Pair<String, EpgProgram>> { it.second.startMs }.thenBy { order[it.first] ?: Int.MAX_VALUE })
    return if (out.size > limit) out.subList(0, limit).toList() else out
}
internal fun EpgDatabase.lightProgram(c: Cursor, shift: Long, identities: ProgrammeIdentityPool) = EpgProgram(
    startMs = c.getLong(1) + shift,
    stopMs = c.getLong(2) + shift,
    title = c.getString(3),
    episode = if (c.isNull(4)) null else XmltvParser.cleanEpisode(c.getString(4)),
    icon = if (c.isNull(5)) null else c.getString(5),
    providerProgramId = if (c.isNull(6)) null else c.getString(6),
    providerSourceIdentity = if (c.isNull(7)) null else identities.share(c.getString(7)),
    englishTitle = c.englishTitle(8),
    onlyNonEnglishTitles = c.getInt(9) != 0
)
internal fun EpgDatabase.rangeOnce(
    fromMs: Long,
    toMs: Long,
    onlyChannel: String?,
    light: Boolean,
    channels: Collection<String>?,
    checkpoint: (() -> Unit)?
): Map<String, List<EpgProgram>> {
    checkpoint?.invoke()
    val out = HashMap<String, List<EpgProgram>>()
    val providerIdentities = ProgrammeIdentityPool()
    val columns = if (light) LIGHT_COLUMNS else FULL_COLUMNS
    val wanted = when {
        onlyChannel != null -> groups(links(listOf(onlyChannel)))
        channels != null -> groups(links(channels))
        else -> allGroups()
    }
    for (group in wanted) {
        checkpoint?.invoke()
        val sh = group.shiftMs
        val lists = HashMap<Long, ArrayList<EpgProgram>>()
        // Read by start time: shows starting in the window, plus ones that started up to
        // [MAX_SHOW_MS] earlier and are still on.
        val timeArgs = arrayOf((fromMs - sh - MAX_SHOW_MS).toString(), (toMs - sh).toString(), (fromMs - sh).toString())
        group.byGid.keys.chunked(GID_CHUNK).forEach { part ->
            checkpoint?.invoke()
            val sql = "SELECT $columns FROM listings WHERE gid IN (${part.joinToString(",")}) AND start >= ? AND start < ? AND stop > ?"
            readableDatabase.rawQuery(sql, timeArgs).use { c ->
                var rows = 0
                while (c.moveToNext()) {
                    if (rows++ % 256 == 0) checkpoint?.invoke()
                    val p = if (light) lightProgram(c, sh, providerIdentities) else EpgProgram(
                        startMs = c.getLong(1) + sh,
                        stopMs = c.getLong(2) + sh,
                        title = c.getString(3),
                        description = if (c.isNull(4)) null else c.getString(4),
                        category = if (c.isNull(5)) null else c.getString(5),
                        episode = if (c.isNull(6)) null else XmltvParser.cleanEpisode(c.getString(6)),
                        icon = if (c.isNull(7)) null else c.getString(7),
                        year = if (c.isNull(8)) null else c.getInt(8),
                        people = if (c.isNull(9)) emptyList() else c.getString(9).split('\u001F'),
                        providerProgramId = if (c.isNull(10)) null else c.getString(10),
                        providerSourceIdentity = if (c.isNull(11)) null else providerIdentities.share(c.getString(11)),
                        englishTitle = c.englishTitle(12),
                        onlyNonEnglishTitles = c.getInt(13) != 0
                    )
                    lists.getOrPut(c.getLong(0)) { ArrayList() } += p
                }
            }
        }
        lists.forEach { (gid, list) ->
            checkpoint?.invoke()
            list.sortBy { it.startMs }
            list.trimToSize()
            group.byGid[gid]?.forEach { ch -> out[ch] = list }
        }
    }
    return out
}
/**
 * Sports: every listing starting in [fromMs, toMs) and still on after [minStopMs], one at a
 * time, read in a single pass (the caller picks out what it wants as the rows go by). A show
 * on a guide channel several playlist channels use is handed over once for each of them.
 */
fun EpgDatabase.scanListings(
    fromMs: Long,
    toMs: Long,
    minStopMs: Long,
    onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?) -> Unit
) = scanListingsGrouped(fromMs, toMs, minStopMs) { channels, start, stop, title, descr, cat ->
    for (ch in channels) onRow(ch, start, stop, title, descr, cat)
}
/** Stream provider titles and a show-details flag, without retrieving descriptions. */
internal fun EpgDatabase.scanCoverage(
    fromMs: Long,
    toMs: Long,
    checkpoint: () -> Unit,
    onRow: (channels: List<String>, title: String, hasShowDetails: Boolean) -> Unit
) {
    for (group in allGroups()) {
        val shift = group.shiftMs
        val args = arrayOf((toMs - shift).toString(), (fromMs - shift).toString())
        group.byGid.keys.chunked(GID_CHUNK).forEach { part ->
            checkpoint()
            val sql = """SELECT gid, title,
                (COALESCE(TRIM(descr), '') COLLATE NOCASE NOT IN ('', TRIM(title)) OR COALESCE(TRIM(ep), '') <> '')
                FROM listings WHERE gid IN (${part.joinToString(",")})
                AND start < ? AND stop > ? AND stop > start"""
            readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    if (c.position % 128 == 0) checkpoint()
                    val keys = group.byGid[c.getLong(0)] ?: continue
                    onRow(keys, c.getString(1), c.getInt(2) != 0)
                }
            }
        }
    }
}
/**
 * Sports: listings starting in [fromMs, toMs) and still on at [minStopMs] whose title (or, with
 * [inDescription], description) contains any of [words], ignoring case. Channel key -> show.
 * Asked in parts so a busy day's team names never go over SQLite's limit on placeholders.
 */
fun EpgDatabase.findByWords(
    fromMs: Long,
    toMs: Long,
    minStopMs: Long,
    words: Collection<String>,
    inDescription: Boolean = true,
    limit: Int = 4_000
): List<Pair<String, EpgProgram>> {
    val clean = words.map { it.trim() }.filter { it.length >= 3 }.distinct()
    if (clean.isEmpty()) return emptyList()
    // Read again if a guide file was swapped in meanwhile (see [range]).
    repeat(2) {
        val at = changes
        val got = findByWordsOnce(fromMs, toMs, minStopMs, clean, inDescription, limit)
        if (changes == at) return got
    }
    return findByWordsOnce(fromMs, toMs, minStopMs, clean, inDescription, limit)
}
internal fun EpgDatabase.findByWordsOnce(
    fromMs: Long,
    toMs: Long,
    minStopMs: Long,
    clean: List<String>,
    inDescription: Boolean,
    limit: Int
): List<Pair<String, EpgProgram>> {
    val out = ArrayList<Pair<String, EpgProgram>>()
    val seen = HashSet<String>()
    fun like(w: String) = "%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
    val all = allGroups()
    clean.chunked(if (inDescription) 180 else 360).forEach { part ->
        val conds = part.flatMap { w ->
            if (inDescription) listOf("title LIKE ? ESCAPE '\\'", "descr LIKE ? ESCAPE '\\'") else listOf("title LIKE ? ESCAPE '\\'")
        }.joinToString(" OR ")
        val wordArgs = part.flatMap { w -> if (inDescription) listOf(like(w), like(w)) else listOf(like(w)) }
        for (group in all) {
            val sh = group.shiftMs
            val args = (listOf((fromMs - sh).toString(), (toMs - sh).toString(), (minStopMs - sh).toString()) + wordArgs).toTypedArray()
            for (gids in group.byGid.keys.chunked(GID_CHUNK)) {
                if (out.size >= limit) return out
                val sql = "SELECT gid, start, stop, title, descr, cat FROM listings WHERE gid IN (${gids.joinToString(",")}) " +
                    "AND start >= ? AND start < ? AND stop > ? AND ($conds)"
                readableDatabase.rawQuery(sql, args).use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        val chans = group.byGid[c.getLong(0)] ?: continue
                        val start = c.getLong(1) + sh
                        var program: EpgProgram? = null
                        for (ch in chans) {
                            if (out.size >= limit) break
                            if (!seen.add("$ch|$start")) continue
                            val p = program ?: EpgProgram(
                                startMs = start,
                                stopMs = c.getLong(2) + sh,
                                title = c.getString(3),
                                description = if (c.isNull(4)) null else c.getString(4),
                                category = if (c.isNull(5)) null else c.getString(5)
                            ).also { program = it }
                            out += ch to p
                        }
                    }
                }
            }
        }
    }
    return out
}
/** One show's full details (description, cast…), for the show you're looking at. */
fun EpgDatabase.program(ch: String, startMs: Long): EpgProgram? =
    range(startMs, startMs + 1, onlyChannel = ch)[ch]?.firstOrNull { it.startMs == startMs }
/** One channel's listings across [fromMs, toMs) (overlay mode's full schedule, catch-up). */
fun EpgDatabase.channelRange(ch: String, fromMs: Long, toMs: Long): List<EpgProgram> =
    range(fromMs, toMs, ch)[ch].orEmpty()
/** Archive extensions compare against the complete stored guide, not a UI cache window. */
fun EpgDatabase.channelEnd(ch: String): Long? = readableDatabase.rawQuery(
    "SELECT MAX(l.stop + c.sh) FROM chan c JOIN listings l ON l.gid = c.gid WHERE c.ch = ?", arrayOf(ch)
).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
fun EpgDatabase.autoMatches(): Map<String, EpgAssignment> {
    val out = HashMap<String, EpgAssignment>()
    readableDatabase.rawQuery("SELECT ch, source, xmltv FROM auto", null).use { c ->
        while (c.moveToNext()) out[c.getString(0)] = EpgAssignment(c.getString(1), c.getString(2))
    }
    return out
}

// ------------------------------------------------------------ guide files as they're read
//
// A guide file's listings (for the guide channels a playlist channel could use) are written
// here while the file is read, a guide channel at a time, instead of being held in memory.
// They're written under new guide channel rows nobody points at yet, so the guide on screen
// stays as it was until the whole file is in; then the playlist channels are moved over to
// the new rows in one short step and the old listings are deleted a batch at a time.
