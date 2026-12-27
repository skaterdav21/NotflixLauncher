package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.sports.SportsCatalog.norm
import com.nuvio.tv.livetv.sports.SportsMatcher.From
import com.nuvio.tv.livetv.sports.SportsMatcher.Pacer
import com.nuvio.tv.livetv.sports.SportsMatcher.TableRequest
import com.nuvio.tv.livetv.sports.SportsMatcher.TableState
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.HOUR
import com.nuvio.tv.livetv.data.sportsRowsInfo
import com.nuvio.tv.livetv.data.sportsRowsWords
import com.nuvio.tv.livetv.data.startSportsRows
import androidx.collection.IntList
import androidx.collection.MutableIntList

internal fun SportsMatcher.scanGuideText(
    from: Long, to: Long, minStop: Long, wantDesc: Boolean, gentle: Boolean, words: Collection<String>,
    onRow: (List<String>, Long, Long, String, String?, String?, String, String) -> Unit,
) {
    val pace = Pacer(gentle)
    SportsGuideText(words, wantDesc, checkpoint, onRow, nativeEnabled = nativeTextEnabled).use { text ->
        db.scanListingsGrouped(from, to, minStop) { channels, start, stop, title, descr, cat ->
            pace.tick()
            text.add(channels, start, stop, title, descr, cat)
        }
        text.finish()
    }
}
/**
 * Guide shows starting in [from, to) and still on after [minStop], with their title and
 * description cleaned up for matching ([wantDesc] false: the description isn't, "" instead).
 * From the whole guide, or from the sports-shows table (already cleaned up there).
 * With [gentle], a short pause every so often so the screen and video keep priority.
 */
internal fun SportsMatcher.readRows(
    src: From,
    from: Long,
    to: Long,
    minStop: Long,
    wantDesc: Boolean,
    gentle: Boolean,
    onRow: (ch: String, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) -> Unit
) {
    val pace = Pacer(gentle)
    if (src == From.TABLE) {
        db.scanSportsRows(from, to, minStop) { ch, start, stop, title, descr, cat, nt, nd ->
            pace.tick()
            onRow(ch, start, stop, title, descr, cat, nt, if (wantDesc) nd else "")
        }
    } else {
        db.scanListingsGrouped(from, to, minStop) { channels, start, stop, title, descr, cat ->
            // HD, SD and backup channels often point to the same guide show. Normalize
            // its text once, then hand the result to each channel that uses it.
            val nt = norm(title)
            val nd = if (wantDesc && !descr.isNullOrEmpty()) norm(descr) else ""
            for (ch in channels) {
                pace.tick()
                onRow(ch, start, stop, title, descr, cat, nt, nd)
            }
        }
    }
}
/** Stage inputs only. Cached day/slot results never pay for optional index preparation. */
@Synchronized
internal fun SportsMatcher.configureTable(events: List<SportsEvent>, leagues: List<League>, followedWords: List<String>, now: Long, gentle: Boolean) {
    checkpoint()
    tableRequest = TableRequest(events, leagues, followedWords, now, gentle)
}
internal fun SportsMatcher.tableNote(text: String) = synchronized(tableNotes) { tableNotes += text }
internal fun SportsMatcher.rejectTable(reason: String) {
    rejectedTable = tableState?.stamp
    tableNote(reason)
}
internal fun SportsMatcher.canonicalHits(hits: List<Pair<String, EpgProgram>>): List<Pair<String, EpgProgram>> =
    hits.distinctBy { (channel, program) -> channel to program.startMs }
internal fun SportsMatcher.takeTableNotes(): String = synchronized(tableNotes) {
    if (tableNotes.isEmpty()) "" else (" · guide sports table: " + tableNotes.joinToString("; ")).also { tableNotes.clear() }
}
internal fun SportsMatcher.refreshTable() {
    val info = db.sportsRowsInfo()
    if (info?.stamp == tableState?.stamp) return
    // Old test builds published no capacity metadata. Never load/reuse their unrestricted
    // word set or rows; a real cache miss rebuilds them using the current limits.
    tableState = info?.takeIf {
        it.formatVersion == EpgDatabase.SPORTS_ROWS_FORMAT && it.rows in 0..indexLimits.rows &&
            it.textBytes in 0..indexLimits.textBytes && it.wordCount in 0..indexLimits.words &&
            it.wordTextBytes in 0..indexLimits.wordTextBytes
    }?.let {
        val words = db.sportsRowsWords()
        if (words.size != it.wordCount || words.sumOf { word -> word.length.toLong() * 2 } != it.wordTextBytes) null
        else TableState(it.stamp, it.rev, it.fromMs, it.toMs, it.rows, words)
    }
    checkSlots = validateSportsTable && tableState != null
    checkDays = validateSportsTable && tableState != null
}
/**
 * The table, when it's built for this guide, covers [from, to) and was built for every one of
 * [words] (then it holds every show the whole guide would give for them); otherwise the whole guide.
 */
internal fun SportsMatcher.pickSource(rev: Long?, from: Long, to: Long, words: Collection<String>): From {
    if (!sportsTable || rev == null) return From.GUIDE
    refreshTable()
    if (!tableCovers(rev, from, to, words)) {
        tableRequest?.let { request ->
            // Requests outside the index's normal build span keep the direct guide path.
            if (from >= request.now - 60 * HOUR && to <= request.now + 8 * 24 * HOUR)
                prepareTable(request.events, request.leagues, request.followedWords, request.now, request.gentle)
        }
    }
    val t = tableState ?: return From.GUIDE
    if (t.stamp == rejectedTable || t.rows > indexLimits.rows) return From.GUIDE
    if (t.rev != rev || from < t.fromMs || to > t.toMs) return From.GUIDE
    if (!t.words.containsAll(words)) {
        tableNote("whole guide read: ${(words - t.words).size} words the table wasn't built for")
        return From.GUIDE
    }
    return From.TABLE
}
internal fun SportsMatcher.tableCovers(rev: Long, from: Long, to: Long, words: Collection<String>): Boolean =
    tableState?.let { it.stamp != rejectedTable && it.rev == rev && from >= it.fromMs &&
        to <= it.toMs && it.words.containsAll(words) } == true
/** Every word a search might look for: each game's ([termsFor]), the listed sports' guide words, names you follow. */
internal fun SportsMatcher.tableWords(events: List<SportsEvent>, leagues: List<League>, followedWords: List<String>): Set<String> {
    val out = HashSet<String>()
    for (ev in events) {
        val fight = ev.source == EventSource.GUIDE && SportsCatalog.league(ev.leagueId)?.sport == Sport.FIGHTING &&
            SportsCatalog.fightSides(ev.title) != null
        if (ev.source == EventSource.GUIDE && !fight) continue
        termsFor(ev).sqlWords.forEach { w -> w.trim().takeIf { it.length >= 3 }?.let(out::add) }
    }
    leagues.forEach { l -> l.guideWords.forEach { w -> norm(w).trim().takeIf { it.length >= 3 }?.let(out::add) } }
    followedWords.forEach { w -> norm(w).trim().takeIf { it.length >= 3 }?.let(out::add) }
    return out
}
internal fun SportsMatcher.buildTable(rev: Long, from: Long, to: Long, words: Set<String>, gentle: Boolean) {
    val t0 = System.currentTimeMillis()
    val byFirst = byFirstWord(words)
    val writer = db.startSportsRows()
    val budget = SportsChannelIndex.Budget(indexLimits)
    val pace = Pacer(gentle)
    var read = 0
    val ok = try {
        db.scanListingsGrouped(from, to, from) { channels, start, stop, title, descr, cat ->
            val nt = norm(title)
            val nd = if (descr.isNullOrEmpty()) "" else norm(descr)
            if (channels.isEmpty()) return@scanListingsGrouped
            // Check before the text work as before, then once per remaining alias. The
            // shared listing only needs one boolean answer, not a set for every alias.
            pace.tick()
            val keep = hasAnySportsGuideWord(nt, nd, byFirst)
            channels.forEachIndexed { i, ch ->
                if (i > 0) pace.tick()
                read++
                if (!keep) return@forEachIndexed
                val textBytes = (ch.length.toLong() + title.length + (descr?.length ?: 0) +
                    (cat?.length ?: 0) + nt.length + nd.length) * 2
                if (!budget.add(textBytes)) {
                    limitedRevision = rev
                    throw IllegalStateException("Sports index storage budget reached")
                }
                writer.add(ch, start, stop, title, descr, cat, nt, nd)
            }
        }
        writer.finish(rev, from, to, words)
    } catch (e: Throwable) {
        writer.abort()
        throw e
    }
    val secs = (System.currentTimeMillis() - t0) / 1000
    if (ok) {
        checkSlots = validateSportsTable; checkDays = validateSportsTable
        tableNote("built: ${writer.rows} of $read shows kept, for ${words.size} words, in $secs s")
    } else {
        tableNote("guide changed while it was built (${secs} s): whole guide read until the next try")
    }
}

// ------------------------------------------------------------------ saved between app starts

// Saved as plain lines, not one JSON document: the whole file used to be read into memory,
// turned into a tree of JSON objects (several times the file's size on a big guide) and only
// then checked against the current guide, which after every guide change it no longer
// matched. Now the first line says which guide it was made for, so a stale file is passed
// over after one line, and the rest is read a line at a time. A show that's on several
// channels (or found for several games) is written once and shared when read back.
//   line 1: "<KIND>\t<key>"; then "P" shows (start, stop, title, description, category),
//   then the finds pointing at them by number.
