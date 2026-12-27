package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.EpgProgram
import java.io.File
import com.nuvio.tv.livetv.sports.SportsMatcher.ShowKey
import com.nuvio.tv.livetv.sports.SportsMatcher.SlotFind
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.DAYS_FILE
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.DAYS_KIND
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.SLOTS_FILE
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.SLOTS_KIND
import androidx.collection.IntList
import androidx.collection.MutableIntList

internal fun SportsMatcher.esc(v: String?): String {
    if (v == null) return "\\0"
    if (v.none { it == '\\' || it == '\t' || it == '\n' || it == '\r' }) return v
    val b = StringBuilder(v.length + 8)
    for (c in v) when (c) {
        '\\' -> b.append("\\\\")
        '\t' -> b.append("\\t")
        '\n' -> b.append("\\n")
        '\r' -> b.append("\\r")
        else -> b.append(c)
    }
    return b.toString()
}
internal fun SportsMatcher.unesc(v: String): String? {
    if (v == "\\0") return null
    if ('\\' !in v) return v
    val b = StringBuilder(v.length)
    var i = 0
    while (i < v.length) {
        val c = v[i]
        if (c == '\\' && i + 1 < v.length) {
            when (v[i + 1]) {
                't' -> b.append('\t'); 'n' -> b.append('\n'); 'r' -> b.append('\r'); else -> b.append(v[i + 1])
            }
            i += 2
        } else { b.append(c); i++ }
    }
    return b.toString()
}
/** Writes [name] through a temporary file, so a half-written copy is never read back. */
internal fun SportsMatcher.saveLines(name: String, write: (java.io.Writer) -> Unit) {
    val d = dir ?: return
    val tmp = File(d, "$name.tmp")
    sportsCatching {
        d.mkdirs()
        tmp.bufferedWriter().use(write)
        if (!tmp.renameTo(File(d, name))) { File(d, name).delete(); tmp.renameTo(File(d, name)) }
        // The copy an earlier version saved as one JSON document: no longer read.
        File(d, name.removeSuffix(".txt") + ".json").delete()
    }.onFailure { tmp.delete() }
}
/** Reads [name] when it was saved as [kind] for [key]; null otherwise (after reading one line). */
internal fun <T> SportsMatcher.loadLines(name: String, kind: String, key: Long, read: (java.io.BufferedReader) -> T): T? {
    val d = dir ?: return null
    val f = File(d, name).takeIf { it.exists() } ?: return null
    return sportsCatching {
        f.bufferedReader().use { r ->
            val head = r.readLine()?.split('\t') ?: return@use null
            if (head.size < 2 || head[0] != kind || head[1].toLongOrNull() != key) return@use null
            read(r)
        }
    }.getOrNull()
}
/** Writes [p] as a "P" line and remembers its number. */
internal fun SportsMatcher.writeShow(w: java.io.Writer, shows: HashMap<ShowKey, Int>, p: EpgProgram): Int =
    shows.getOrPut(ShowKey(p)) {
        w.write("P\t${p.startMs}\t${p.stopMs}\t${esc(p.title)}\t${esc(p.description)}\t${esc(p.category)}\n")
        shows.size
    }
internal fun SportsMatcher.readShow(parts: List<String>): EpgProgram = EpgProgram(
    startMs = parts[1].toLong(), stopMs = parts[2].toLong(), title = unesc(parts[3]).orEmpty(),
    description = unesc(parts[4]), category = unesc(parts[5])
)
internal fun SportsMatcher.saveSlots(key: Long, cache: Map<Long, List<SlotFind>>) = saveLines(SLOTS_FILE) { w ->
    w.write("$SLOTS_KIND\t$key\n")
    val shows = HashMap<ShowKey, Int>()
    val at = HashMap<SlotFind, Int>()
    cache.values.forEach { finds -> finds.forEach { x -> at[x] = writeShow(w, shows, x.program) } }
    cache.forEach { (sig, finds) ->
        w.write("S\t$sig\n")
        finds.forEach { x -> w.write("F\t${esc(x.eventId)}\t${esc(x.key)}\t${x.score}\t${esc(x.how.encode())}\t${at.getValue(x)}\n") }
    }
}
/** The saved half-hour finds, when they were saved for [key] (same guide, channels and time shift). */
internal fun SportsMatcher.loadSlots(key: Long): Map<Long, List<SlotFind>>? = loadLines(SLOTS_FILE, SLOTS_KIND, key) { r ->
    val shows = ArrayList<EpgProgram>()
    val out = HashMap<Long, List<SlotFind>>()
    var current: ArrayList<SlotFind>? = null
    while (true) {
        val line = r.readLine() ?: break
        val x = line.split('\t')
        when (x[0]) {
            "P" -> shows += readShow(x)
            "S" -> current = ArrayList<SlotFind>().also { out[x[1].toLong()] = it }
            "F" -> current?.add(SlotFind(unesc(x[1]).orEmpty(), unesc(x[2]).orEmpty(), x[3].toInt(), MatchReason.decode(unesc(x[4]).orEmpty()), shows[x[5].toInt()]))
        }
    }
    out
}
internal fun SportsMatcher.saveDays(key: Long, byDay: Map<Long, List<Pair<String, EpgProgram>>>) = saveLines(DAYS_FILE) { w ->
    w.write("$DAYS_KIND\t$key\n")
    val shows = HashMap<ShowKey, Int>()
    val numbers = byDay.mapValues { (_, hits) -> hits.map { (_, p) -> writeShow(w, shows, p) } }
    byDay.forEach { (ds, hits) ->
        w.write("D\t$ds\n")
        val n = numbers.getValue(ds)
        hits.forEachIndexed { i, (ch, _) -> w.write("H\t${esc(ch)}\t${n[i]}\n") }
    }
}
internal fun SportsMatcher.loadDays(key: Long): Map<Long, List<Pair<String, EpgProgram>>>? = loadLines(DAYS_FILE, DAYS_KIND, key) { r ->
    val shows = ArrayList<EpgProgram>()
    val out = HashMap<Long, List<Pair<String, EpgProgram>>>()
    var current: ArrayList<Pair<String, EpgProgram>>? = null
    while (true) {
        val line = r.readLine() ?: break
        val x = line.split('\t')
        when (x[0]) {
            "P" -> shows += readShow(x)
            "D" -> current = ArrayList<Pair<String, EpgProgram>>().also { out[x[1].toLong()] = it }
            "H" -> current?.add(unesc(x[1]).orEmpty() to shows[x[2].toInt()])
        }
    }
    out
}

// ------------------------------------------------------------------ how a game is named
