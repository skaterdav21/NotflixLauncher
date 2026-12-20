package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.TitlePick
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalize
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.normalizeWords
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase.Companion.ADULT_RULES

/** How many titles of [kind] one provider has. */
fun OnDemandDatabase.count(playlistId: String, kind: VodKind): Int =
    readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }
fun OnDemandDatabase.hasAny(): Boolean =
    readableDatabase.rawQuery("SELECT 1 FROM items LIMIT 1", null).use { it.moveToFirst() }
fun OnDemandDatabase.count(kind: VodKind): Int =
    readableDatabase.rawQuery("SELECT COUNT(*) FROM items WHERE kind = ?", arrayOf(kind.key)).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }
fun OnDemandDatabase.categories(kind: VodKind, hideForeign: Boolean = false): List<VodCategory> {
    val out = ArrayList<VodCategory>()
    val foreign = if (hideForeign) " AND i.fl IS NULL" else ""
    readableDatabase.rawQuery(
        """SELECT c.pl, c.id, c.name, (SELECT COUNT(*) FROM items i WHERE i.pl = c.pl AND i.kind = c.kind AND i.cat = c.id$foreign)
           FROM categories c WHERE c.kind = ? ORDER BY c.pl, c.position""",
        arrayOf(kind.key)
    ).use { c ->
        while (c.moveToNext()) {
            val n = c.getInt(3)
            if (n > 0) out += VodCategory(c.getString(0), kind, c.getString(1), c.getString(2), n)
        }
    }
    return out
}
/**
 * Tidy View: the catalog's copy of each of [picks] (with the pick's place), in the picks' order (by TMDB id, else the
 * same name within a year), one card per title, at most [limit]. Titles in [excludeCategories]
 * (hidden, locked, another playlist's) are left out; [playlist] keeps to one playlist.
 */
fun OnDemandDatabase.inOrder(
    kind: VodKind,
    picks: List<TitlePick>,
    excludeCategories: Set<String>,
    playlist: String?,
    hideForeign: Boolean,
    limit: Int,
    signal: android.os.CancellationSignal? = null
): List<Pair<Int, VodItem>> {
    // Read in a few batches (by TMDB id, then by name), not one query per pick: with the
    // playlist in the query, SQLite chose the playlist index and went through the whole
    // playlist for every pick (minutes on a big catalog). "+pl" keeps it on the id/name index.
    val extra = StringBuilder(" AND IFNULL(ad, 0) = 0")
    val extraArgs = ArrayList<String>()
    if (hideForeign) extra.append(" AND fl IS NULL")
    if (playlist != null) { extra.append(" AND +pl = ?"); extraArgs += playlist }
    val norms = picks.map { normalize(it.title) }
    fun readBy(column: String, keys: Collection<String>): Map<String, List<VodItem>> {
        val out = HashMap<String, MutableList<VodItem>>()
        keys.chunked(400).forEach { chunk ->
            signal?.throwIfCanceled()
            val marks = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 3).apply { add(kind.key); addAll(chunk); addAll(extraArgs) }
            // Keyed by the stored column (not worked out again from the name).
            readableDatabase.rawQuery("SELECT * FROM items WHERE kind = ? AND $column IN ($marks)$extra",
                args.toTypedArray(), signal).use { c ->
                val at = c.getColumnIndexOrThrow(column)
                while (c.moveToNext()) out.getOrPut(c.getString(at).orEmpty()) { ArrayList() } += c.toItem()
            }
        }
        return out
    }
    val byTmdb = readBy("tmdb", picks.mapNotNullTo(HashSet()) { it.tmdbId?.takeIf { t -> t.isNotBlank() } })
    val byNorm = readBy("norm", norms.filterTo(HashSet()) { it.isNotEmpty() })
    val out = ArrayList<Pair<Int, VodItem>>()
    val seenTmdb = HashSet<String>()
    val seenNames = HashSet<String>()
    for ((index, pick) in picks.withIndex()) {
        if (out.size >= limit) break
        val norm = norms[index]
        val tmdb = pick.tmdbId?.takeIf { it.isNotBlank() }
        if (norm.isEmpty() && tmdb == null) continue
        if ((tmdb != null && tmdb in seenTmdb) || (norm.isNotEmpty() && norm in seenNames)) continue
        val y = pick.year
        val sameName = if (norm.isEmpty()) emptyList() else byNorm[norm].orEmpty()
            .filter { y == null || it.year == null || it.year in (y - 1)..(y + 1) }
        val found = ((if (tmdb != null) byTmdb[tmdb].orEmpty() else emptyList()) + sameName)
            .distinctBy { it.uid }
            .take(40)
            .filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
        if (found.isEmpty()) continue
        // Prefer the copy the provider tied to the same TMDB title.
        val best = found.firstOrNull { tmdb != null && it.tmdbId == tmdb } ?: found.first()
        out += index to best.copy(copies = found.size)
        tmdb?.let { seenTmdb += it }
        best.tmdbId?.takeIf { it.isNotBlank() }?.let { seenTmdb += it }
        if (norm.isNotEmpty()) seenNames += norm
    }
    return out
}
/** Movies with a TMDB id from the provider, newest first (for finding directors). */
fun OnDemandDatabase.moviesWithTmdb(limit: Int): List<VodItem> =
    query("SELECT * FROM items WHERE kind = ? AND tmdb IS NOT NULL AND tmdb != '' AND IFNULL(ad, 0) = 0 GROUP BY tmdb ORDER BY MAX(added) DESC LIMIT $limit", arrayListOf(VodKind.MOVIE.key))
/**
 * Titles matching [text]. Quick even with several big providers: the matches are found in
 * the small name index (not the whole table), titles that start with what was typed first
 * (an instant range in the index), then titles with every word anywhere in the name. Only
 * those are then read in full, merged and sorted. [signal] stops a search that's no longer
 * wanted (the next letter was typed).
 */
fun OnDemandDatabase.search(
    kind: VodKind, text: String, excludeCategories: Set<String>, limit: Int = 300,
    sort: VodSort = VodSort.DEFAULT, merge: Boolean = true, signal: android.os.CancellationSignal? = null,
    hideForeign: Boolean = false
): List<VodItem> {
    val foreign = if (hideForeign) " AND fl IS NULL" else ""
    val words = normalizeWords(text)
    if (words.isEmpty()) return emptyList()
    try {
        val joined = words.joinToString("")
        val starts = rowids(
            "SELECT rowid FROM items WHERE kind = ? AND norm >= ? AND norm < ? LIMIT 1500",
            listOf(kind.key, joined, joined + "\uFFFF"), signal
        )
        val anywhere = rowids(
            "SELECT rowid FROM items WHERE kind = ? AND " + words.joinToString(" AND ") { "instr(norm, ?) > 0" } + " LIMIT 4000",
            listOf(kind.key) + words, signal
        )
        val ids = LinkedHashSet<Long>(starts).apply { addAll(anywhere) }
        if (ids.isEmpty()) return emptyList()
        val group = if (merge) " GROUP BY $DUP_KEY" else ""
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        // Best first: what you typed at the start of the name, then the shortest names.
        val first = if (sort == VodSort.DEFAULT && starts.isNotEmpty()) "(rowid IN (${starts.joinToString(",")})) DESC, " else ""
        return query(
            "SELECT *$copies FROM items WHERE rowid IN (${ids.joinToString(",")})$foreign$group ORDER BY $first${sort.orderBy("length(name)")} LIMIT $limit",
            emptyList(), signal
        ).filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
    } catch (e: android.os.OperationCanceledException) {
        throw e
    } catch (e: Exception) {
        // Anything unexpected: the plain search, as before.
    }
    val where = StringBuilder("kind = ?")
    val args = arrayListOf(kind.key)
    words.forEach { w -> where.append(" AND norm LIKE ?"); args += "%$w%" }
    where.append(foreign)
    val group = if (merge) " GROUP BY $DUP_KEY" else ""
    val copies = if (merge) ", COUNT(*) AS copies" else ""
    return query("SELECT *$copies FROM items WHERE $where$group ORDER BY ${sort.orderBy("length(name)")} LIMIT $limit", args)
        .filter { "${it.kind.key}:${it.playlistId}:${it.categoryId}" !in excludeCategories }
}
/** Every copy of a title: same TMDB id, or same name and year (other quality, other provider). */
/**
 * Every copy of [item] in every playlist: the same TMDB id, or the same name within a year
 * (the same rule that shows them as one card), so a copy without a TMDB id isn't missed.
 */
fun OnDemandDatabase.versions(item: VodItem): List<VodItem> {
    val byTmdb = if (!item.tmdbId.isNullOrBlank()) query("SELECT * FROM items WHERE kind = ? AND tmdb = ?", arrayListOf(item.kind.key, item.tmdbId)) else emptyList()
    val norm = normalize(item.name)
    val ids = (byTmdb.mapNotNull { it.tmdbId?.takeIf { t -> t.isNotBlank() } } + listOfNotNull(item.tmdbId?.takeIf { it.isNotBlank() })).toSet()
    val years = (byTmdb + item).mapNotNull { it.year }.toSet()
    val byName = if (norm.isEmpty()) emptyList() else query("SELECT * FROM items WHERE kind = ? AND norm = ?", arrayListOf(item.kind.key, norm))
        .filter { v ->
            // Another TMDB id is another title (a remake); otherwise within a year, or no year.
            val t = v.tmdbId?.takeIf { it.isNotBlank() }
            (t == null || ids.isEmpty() || t in ids) &&
                (v.year == null || years.isEmpty() || years.any { y -> v.year in (y - 1)..(y + 1) })
        }
    return (byTmdb + byName).distinctBy { it.uid }.ifEmpty { listOf(item) }
}
/**
 * Marks titles adult (ad = 1) or not (0) for Tidy View. Adult: in an adult group ([adultGroups],
 * category uids) or adult by name / genre text ([com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle]).
 * A title TMDB lists as a regular movie or show (the genre file has its TMDB id, or its name with
 * the same year) is never adult, wherever the provider put it. A title the genre file knows by
 * name only, or that matched a regular title for its poster, isn't adult by its name alone.
 * Titles not looked at yet (null) or only marked on import (2) are checked every time; everything
 * again when the adult groups, the genre file or these rules change. Returns titles changed.
 */
fun OnDemandDatabase.tagAdultTitles(adultGroups: Set<String>): Int {
    val db = writableDatabase
    val hasFile = hasGenreFile()
    val keys = adultGroups.mapNotNull { uid ->
        uid.split(':', limit = 3).takeIf { it.size == 3 }?.let { "${it[1]}|${it[0]}|${it[2]}" }
    }.sorted()
    val inGroup = if (keys.isEmpty()) "0" else
        keys.joinToString(",", "((items.pl || '|' || items.kind || '|' || items.cat) IN (", "))") { "'" + it.replace("'", "''") + "'" }
    val fileStamp = if (!hasFile) "0" else db.rawQuery("SELECT rowid, tmdb FROM tidy_genres ORDER BY rowid DESC LIMIT 1", null).use { c ->
        if (c.moveToFirst()) "${c.getLong(0)}:${c.getString(1)}" else "0"
    }
    val prefs = appContext.getSharedPreferences("vod_adult_marks", Context.MODE_PRIVATE)
    val stamp = "$ADULT_RULES|$fileStamp|${keys.hashCode()}"
    val full = prefs.getString("stamp", null) != stamp
    val tmdbHit = "EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND items.tmdb IS NOT NULL AND items.tmdb != '' AND g.tmdb = items.tmdb)"
    val sure = if (!hasFile) "0" else
        """($tmdbHit OR (items.norm != '' AND items.year IS NOT NULL AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind
            AND g.norm = items.norm AND g.year BETWEEN items.year - 1 AND items.year + 1)))"""
    val known = if (!hasFile) "0" else
        """($tmdbHit OR (items.norm != '' AND EXISTS (SELECT 1 FROM tidy_genres g WHERE g.k = items.kind AND g.norm = items.norm
            AND (items.year IS NULL OR g.year IS NULL OR g.year BETWEEN items.year - 1 AND items.year + 1))))"""
    val matched = """EXISTS (SELECT 1 FROM matches m WHERE m.uid = items.kind || ':' || items.pl || ':' || items.id
        AND (m.meta LIKE '%"id":"tt%' OR m.meta LIKE '%"id":"tmdb%' OR m.meta LIKE '%"im":"tt%'))"""
    val which = if (full) "ad IS NULL OR ad != 0 OR $inGroup" else "ad IS NULL OR ad = 2 OR (ad = 1 AND NOT $inGroup)"
    val todo = ArrayList<Pair<Long, Boolean>>()
    db.rawQuery("SELECT rowid, name, genre, ad, $sure, $known OR $matched, $inGroup FROM items WHERE $which", null).use { c ->
        while (c.moveToNext()) {
            val adult = c.getInt(4) != 1 && (c.getInt(6) == 1 ||
                com.nuvio.tv.livetv.parental.ParentalControls.isAdultTitle(c.getString(1), c.getString(2), c.getInt(5) == 1))
            val now = if (c.isNull(3)) -1 else c.getInt(3)
            if (now != (if (adult) 1 else 0)) todo += c.getLong(0) to adult
        }
    }
    if (todo.isNotEmpty()) mutateBrowseCache {
        db.beginTransaction()
        try {
            db.compileStatement("UPDATE items SET ad = ? WHERE rowid = ?").use { st ->
                for ((row, isAdult) in todo) {
                    st.clearBindings(); st.bindLong(1, if (isAdult) 1L else 0L); st.bindLong(2, row); st.executeUpdateDelete()
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    if (full) prefs.edit().putString("stamp", stamp).apply()
    return todo.size
}
/** A title's adult mark (null = not checked yet). */
fun OnDemandDatabase.adultMark(kind: VodKind, playlistId: String, id: String): Boolean? =
    readableDatabase.rawQuery("SELECT ad FROM items WHERE kind = ? AND pl = ? AND id = ?", arrayOf(kind.key, playlistId, id)).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getInt(0) != 0 else null
    }
/** Category names by id, for describing versions. */
fun OnDemandDatabase.categoryNames(playlistId: String, kind: VodKind): Map<String, String> {
    val out = HashMap<String, String>()
    readableDatabase.rawQuery("SELECT id, name FROM categories WHERE pl = ? AND kind = ?", arrayOf(playlistId, kind.key)).use { c ->
        while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
    }
    return out
}
fun OnDemandDatabase.byTmdb(kind: VodKind, tmdbId: String): List<VodItem> =
    query("SELECT * FROM items WHERE kind = ? AND tmdb = ?", arrayListOf(kind.key, tmdbId))
fun OnDemandDatabase.byTitle(kind: VodKind, title: String): List<VodItem> =
    query("SELECT * FROM items WHERE kind = ? AND norm = ?", arrayListOf(kind.key, normalize(title)))
fun OnDemandDatabase.item(playlistId: String, kind: VodKind, id: String): VodItem? =
    query("SELECT * FROM items WHERE pl = ? AND kind = ? AND id = ?", arrayListOf(playlistId, kind.key, id)).firstOrNull()
internal fun OnDemandDatabase.query(sql: String, args: List<String>, signal: android.os.CancellationSignal? = null): List<VodItem> {
    val out = ArrayList<VodItem>()
    readableDatabase.rawQuery(sql, args.toTypedArray(), signal).use { c -> while (c.moveToNext()) {
        signal?.throwIfCanceled()
        out += c.toItem()
    } }
    return out
}
internal fun OnDemandDatabase.rowids(sql: String, args: List<String>, signal: android.os.CancellationSignal?): List<Long> {
    val out = ArrayList<Long>()
    readableDatabase.rawQuery(sql, args.toTypedArray(), signal).use { c -> while (c.moveToNext()) out += c.getLong(0) }
    return out
}
