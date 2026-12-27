package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.currentProgramsAt
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.sports.SportsCatalog.hasWord
import com.nuvio.tv.livetv.sports.SportsCatalog.norm
import com.nuvio.tv.livetv.sports.SportsMatcher.DayHits
import com.nuvio.tv.livetv.sports.SportsMatcher.From
import com.nuvio.tv.livetv.sports.SportsMatcher.GuideListings
import com.nuvio.tv.livetv.sports.SportsMatcher.GuideSlot
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.GENERIC_TOURNAMENT_WORDS
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.OTHER_ID
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.SESSION_WORDS
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.SPORT_NAMES
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.cleanTitle
import com.nuvio.tv.livetv.sports.SportsMatcher.Companion.isLive
import com.nuvio.tv.livetv.data.nowNext
import com.nuvio.tv.livetv.data.range
import com.nuvio.tv.livetv.data.revision
import androidx.collection.IntList
import androidx.collection.MutableIntList

/**
 * The show on at [atMs] (guide time) on each of [keys]: the earliest-starting show that's
 * still on then. Read just the active listing with an indexed lookup. Fall back to the
 * guide's range reader if the query fails.
 */
internal fun SportsMatcher.showsOnAt(atMs: Long, keys: List<String>): Map<String, EpgProgram> {
    sportsCatching {
        return db.currentProgramsAt(atMs, keys, checkpoint)
    }
    return sportsCatching {
        db.range(atMs, atMs + 1, light = true, channels = keys, checkpoint = checkpoint)
            .mapNotNull { (k, l) -> l.firstOrNull()?.let { k to it } }.toMap()
    }.getOrDefault(emptyMap())
}
/**
 * Shows in the guide for sports ESPN doesn't cover (darts, snooker, rugby…) and names you
 * follow: live shows on [dayStart, dayEnd) whose title says so.
 */
internal fun SportsMatcher.guideEvents(
    dayStart: Long,
    dayEnd: Long,
    leagues: List<League>,
    followedWords: List<String>,
    channels: Map<String, LiveChannel>,
    shiftMs: Long,
    now: Long
): List<SportsEvent> = guideEventsDays(listOf(dayStart to dayEnd), leagues, followedWords, channels, shiftMs, now)[dayStart].orEmpty()
internal fun SportsMatcher.guideListingsDays(
    days: List<Pair<Long, Long>>,
    leagues: List<League>,
    followedWords: List<String>,
    channels: Map<String, LiveChannel>,
    shiftMs: Long,
    now: Long,
    savedOnly: Boolean = false
): GuideListings? {
    checkpoint()
    if (days.isEmpty()) return null
    val leagueWords = leagues.flatMap { l -> l.guideWords.map { it to l } }
    val titleWords = leagueWords.map { norm(it.first).trim() }.filter { it.length >= 3 }.toSet()
    val followed = followedWords.map { norm(it).trim() }.filter { it.length >= 3 }.toSet()
    val guideAt = db.changes
    val rev = sportsCatching { db.revision() }.getOrNull()
    var key = (rev ?: guideAt) * 31 + shiftMs
    for (d in days) key = key * 31 + d.first * 7 + d.second
    for (w in titleWords.sorted()) key = key * 31 + w.hashCode()
    key = key * 17
    for (w in followed.sorted()) key = key * 31 + w.hashCode()
    fun listings(hits: Map<Long, List<Pair<String, EpgProgram>>>): GuideListings {
        // The exclusions collector outlives this match. Capture only channels
        // with hits, using the same resolved channel as the original lookup.
        val selected = HashMap<String, LiveChannel>()
        for (bucket in hits.values) bucket.forEachIndexed { index, (id, _) ->
            if (index % 256 == 0) checkpoint()
            channels[id]?.let { selected[id] = it }
        }
        return GuideListings { exclusions ->
            days.associate { (ds, _) ->
                ds to guideEventsFrom(hits[ds].orEmpty(), leagueWords, followedWords, selected, shiftMs, now, exclusions)
            }
        }
    }
    if (savedOnly) {
        // Doesn't use up the one disk read at start: the words may not all be known yet.
        if (rev != null && dayHits?.key != key) loadDays(key)?.let { dayHits = DayHits(key, it) }
        val saved = dayHits?.takeIf { it.key == key }?.byDay ?: return null
        return listings(saved)
    }
    if (!daysLoaded) {
        daysLoaded = true
        if (rev != null && dayHits?.key != key) loadDays(key)?.let { dayHits = DayHits(key, it) }
    }
    val byDay = dayHits?.takeIf { it.key == key }?.byDay ?: run {
        val out = days.associate { it.first to ArrayList<Pair<String, EpgProgram>>() }
        var ok = true
        if (titleWords.isNotEmpty() || followed.isNotEmpty()) sportsCatching {
            val firstTitle = HashMap<String, MutableList<String>>()
            titleWords.forEach { w -> firstTitle.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
            val firstFollowed = HashMap<String, MutableList<String>>()
            followed.forEach { w -> firstFollowed.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
            fun has(text: String, index: Map<String, List<String>>): Boolean {
                if (index.isEmpty() || text.length <= 2) return false
                for (tok in text.split(' ')) {
                    if (tok.isEmpty()) continue
                    val cands = index[tok] ?: continue
                    if (cands.any { hasWord(text, it) }) return true
                }
                return false
            }
            val from = days.minOf { it.first } - shiftMs
            val to = days.maxOf { it.second } - shiftMs
            // (A description is only cleaned up when names you follow are looked for in it.)
            val wantDesc = firstFollowed.isNotEmpty()
            fun collect(src: From, into: Map<Long, ArrayList<Pair<String, EpgProgram>>>) {
                fun consider(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
                    val hit = has(nt, firstTitle) || has(nt, firstFollowed) || (wantDesc && has(nd, firstFollowed))
                    if (!hit) return
                    for ((ds, de) in days) {
                        if (start >= ds - shiftMs && start < de - shiftMs && stop > ds - shiftMs) {
                            val program = EpgProgram(startMs = start, stopMs = stop, title = title, description = descr, category = cat)
                            channels.forEach { ch -> into[ds]?.add(ch to program) }
                        }
                    }
                }
                if (src == From.GUIDE) {
                    scanGuideText(from, to, from, wantDesc, gentle = false,
                        words = titleWords + followed, onRow = ::consider)
                } else {
                    readRows(src, from, to, from, wantDesc, gentle = false) { ch, start, stop, title, descr, cat, nt, nd ->
                        consider(listOf(ch), start, stop, title, descr, cat, nt, nd)
                    }
                }
            }
            var src = pickSource(rev, from, to, titleWords + followed)
            val t0 = System.currentTimeMillis()
            val collected = sportsCatching { collect(src, out) }
            if (collected.isFailure && src == From.TABLE) {
                rejectTable("read failed; whole guide used")
                out.values.forEach { it.clear() }
                src = From.GUIDE
                collect(src, out)
            } else collected.getOrThrow()
            if (src == From.TABLE) {
                val tTable = System.currentTimeMillis() - t0
                if (checkDays) {
                    val full = days.associate { it.first to ArrayList<Pair<String, EpgProgram>>() }
                    val t1 = System.currentTimeMillis()
                    collect(From.GUIDE, full)
                    checkDays = false
                    val tFull = System.currentTimeMillis() - t1
                    fun ids(m: Map<Long, List<Pair<String, EpgProgram>>>) =
                        m.mapValues { (_, list) -> canonicalHits(list) }
                    val a = ids(out); val b = ids(full)
                    if (a == b) tableNote("check: guide-only sports and followed names the same (${full.values.sumOf { it.size }} shows; table ${tTable} ms, whole guide ${tFull / 1000} s)")
                    else {
                        rejectTable("guide-only sports differ; whole guide used")
                        days.forEach { (ds, _) -> out[ds]?.clear(); out[ds]?.addAll(full[ds].orEmpty()) }
                    }
                }
            }
        }.onFailure { ok = false }
        val read: Map<Long, List<Pair<String, EpgProgram>>> = out
        // Not kept when the guide couldn't be read, or changed while it was being read.
        if (ok && db.changes == guideAt) {
            dayHits = DayHits(key, read)
            if (rev != null) saveDays(key, read)
        }
        read
    }
    return listings(byDay)
}
internal fun SportsMatcher.guideEventsFrom(
    hits: List<Pair<String, EpgProgram>>,
    leagueWords: List<Pair<String, League>>,
    followedWords: List<String>,
    channels: Map<String, LiveChannel>,
    shiftMs: Long,
    now: Long,
    exclusions: SportsGuideTitleExclusions
): List<SportsEvent> {
    val groups = LinkedHashMap<String, MutableList<Pair<String, EpgProgram>>>()
    val meta = HashMap<String, Pair<League?, String?>>()
    val seen = HashSet<String>()
    for ((key, p0) in hits) {
        val ch = channels[key] ?: continue
        if (exclusions.matches(p0.title)) continue
        if (!seen.add("$key|${p0.startMs}")) continue
        val p = if (shiftMs == 0L) p0 else p0.copy(startMs = p0.startMs + shiftMs, stopMs = p0.stopMs + shiftMs)
        val nt = norm(p.title)
        val nd = norm(p.description.orEmpty())
        if (SportsCatalog.NOT_LIVE_WORDS.any { hasWord(nt, it) }) continue
        // The first listed sport the title names, unless the show is plainly another sport
        // ("Australian Volleyball Super League" isn't rugby league's Super League).
        val league = leagueWords.firstOrNull { (w, l) -> hasWord(nt, norm(w).trim()) && !otherSport(l.sport, nt, nd) }?.second
        // 24/7 and loop channels ("NETFLIX WWE", a movie channel called "… NXT"): not live sport.
        if (fillerOrLoop(ch, p)) continue
        // Wrestling words turn up in other shows' titles ("RuPaul's Drag Race - Lip Sync
        // Smackdown", "The Goldbergs - WrestleMania"): the title must start with the show's
        // name, or name the promotion (WWE, AEW, TNA).
        if (league?.sport == Sport.WRESTLING && !wrestlingTitle(cleanTitle(p.title), league)) continue
        // Looks back and talk shows ("WWE's Greatest Moments", "The Deal With…"): never live.
        if (league?.sport == Sport.WRESTLING && SportsCatalog.WRESTLING_NOT_LIVE.any { hasWord(nt, norm(it).trim()) }) continue
        val saysLive = isLive(nt, nd)
        // Wrestling's weekly shows are live without the guide saying so, but not on a channel
        // named after the show or league (those run old shows all day), and only when the
        // title names a real show or big event (Raw, SmackDown, WrestleMania…), not just "WWE".
        if (!saysLive && (league?.liveByDefault != true || league.guideWords.any { hasWord(nameNorm(ch.name), norm(it).trim()) } ||
                !SportsCatalog.wrestlingLiveShow(nt))) continue
        val word = followedWords.firstOrNull { w -> hasWord(nt, norm(w).trim()) || hasWord(nd, norm(w).trim()) }
        if (league == null && word == null) continue
        val clean = cleanTitle(p.title)
        val g = norm(clean).trim() + "|" + (p.startMs / (15 * MINUTE))
        groups.getOrPut(g) { ArrayList() } += key to p
        val prev = meta[g]
        meta[g] = (prev?.first ?: league) to (prev?.second ?: word)
    }
    return mergeSameSession(groups.map { (g, list) ->
        val p = list.first().second
        val (league, word) = meta[g] ?: (null to null)
        SportsEvent(
            id = "guide:" + g.hashCode().toUInt().toString(16) + ":" + (p.startMs / 60_000),
            leagueId = league?.id ?: OTHER_ID,
            startMs = p.startMs,
            hasTime = true,
            state = when {
                now >= p.stopMs -> GameState.POST
                now >= p.startMs -> GameState.LIVE
                else -> GameState.PRE
            },
            title = cleanTitle(p.title),
            subtitle = p.description?.takeIf { it.isNotBlank() }?.let { d -> d.take(140) + if (d.length > 140) "…" else "" },
            status = null,
            away = null, home = null,
            source = EventSource.GUIDE,
            guideHits = list,
            endMs = p.stopMs,
            word = word
        )
    }, now)
}
/**
 * One session listed under different names by different channels ("MotoGP: Malaysia
 * Warm-Up", "MotoGP - Malaysia Practice 3", "(L) MotoGP Malaysia: Warm Up, Round 20"):
 * one entry with every channel. Same sport, on at the same time, and the titles share a
 * word that isn't the sport's own or a session word (here "Malaysia"), so two different
 * games on at once ("Wigan v Leeds", "Hull v Warrington") stay separate. Wrestling has its
 * own merging (SportsRepository) and names you follow are left as they are.
 *
 * Event sports (snooker, darts, golf…) are often listed with nothing but the sport and the
 * tournament ("Snooker: UK Championship", "World Snooker Tour - UK Championship"), which
 * leaves no word to compare. Those plain listings, on at the same time, are one event; a
 * plain one also joins a named one when that's the only one of the sport on then.
 */
internal fun SportsMatcher.mergeSameSession(events: List<SportsEvent>, now: Long): List<SportsEvent> {
    if (events.size < 2) return events
    class Run(val league: League, first: SportsEvent) {
        val items = arrayListOf(first)
        val words = HashSet(sessionWords(first.title, league))
        var end = first.endMs ?: first.startMs
    }
    val out = ArrayList<SportsEvent>(events.size)
    val runs = ArrayList<Run>()
    for (ev in events.sortedBy { it.startMs }) {
        val league = SportsCatalog.league(ev.leagueId)
        if (league == null || ev.word != null || league.sport == Sport.WRESTLING) { out += ev; continue }
        val words = sessionWords(ev.title, league)
        fun onWith(r: Run) = r.league.id == league.id &&
            (ev.startMs < r.end || ev.startMs - r.items.first().startMs <= 30 * MINUTE) &&
            ev.startMs - r.items.first().startMs <= 60 * MINUTE
        val run = if (words.isNotEmpty()) runs.firstOrNull { r -> onWith(r) && words.any { it in r.words } }
        else if (league.kind != LeagueKind.EVENT) null
        else runs.firstOrNull { r -> onWith(r) && r.words.isEmpty() }
            ?: runs.filter { r -> onWith(r) }.singleOrNull()
        if (run == null) {
            runs += Run(league, ev)
        } else {
            run.items += ev
            run.words += words
            run.end = maxOf(run.end, ev.endMs ?: ev.startMs)
        }
    }
    for (r in runs) {
        if (r.items.size == 1) { out += r.items.first(); continue }
        // The first listing (earliest, then by name) names it, so its id stays the same
        // between updates (a channel you picked for it is kept).
        val first = r.items.minWith(compareBy<SportsEvent>({ it.startMs }, { it.title }))
        val start = r.items.minOf { it.startMs }
        val end = r.items.mapNotNull { it.endMs }.maxOrNull()
        out += first.copy(
            startMs = start,
            endMs = end,
            state = when {
                end != null && now >= end -> GameState.POST
                now >= start -> GameState.LIVE
                else -> GameState.PRE
            },
            subtitle = first.subtitle ?: r.items.firstNotNullOfOrNull { it.subtitle },
            guideHits = r.items.flatMap { it.guideHits }.distinctBy { (key, p) -> key + "|" + p.startMs }
        )
    }
    return out.sortedBy { it.startMs }
}
/** A title's words that tell one session or game from another (not the sport's own words, session words or numbers). */
internal fun SportsMatcher.sessionWords(title: String, league: League): Set<String> {
    val own = league.guideWords.flatMapTo(HashSet()) { norm(it).trim().split(' ') }
    return norm(title).trim().split(' ').filterTo(HashSet()) { w ->
        w.length >= 3 && w.any { it.isLetter() } && w !in own && w !in GENERIC_TOURNAMENT_WORDS && w !in SESSION_WORDS
    }
}
/** The show is plainly a different sport from [sport]: its title (or, failing that, description) names another sport and never its own. */
internal fun SportsMatcher.otherSport(sport: Sport, nt: String, nd: String): Boolean {
    fun names(text: String, s: Sport) = SPORT_NAMES[s].orEmpty().any { hasWord(text, it) }
    fun another(text: String) = SPORT_NAMES.keys.any { it != sport && names(text, it) }
    if (names(nt, sport) || names(nd, sport)) return false
    return another(nt) || another(nd)
}

// ------------------------------------------------------------------ the guide, read once
/**
 * The guide shows for each slot, in the same order as [slots]: shows starting in the slot's window
 * (and still on at its minimum stop time) whose title or description has one of its words.
 * One pass over the guide for all slots; a show is split into words once and looked up, rather
 * than every show being compared with every word for every slot. With [gentle], a short pause
 * every so often so the screen and video keep priority on slower boxes.
 */
internal fun SportsMatcher.guideHitsBySlot(slots: List<GuideSlot>, gentle: Boolean, rev: Long? = null): List<List<Pair<String, EpgProgram>>> {
    if (slots.size <= 1) return guideHitsBySlotOnce(slots, gentle, rev)
    // Half-hours far apart (a game now and one tomorrow evening, with everything in between
    // unchanged) are read as separate stretches: one read from the first to the last used
    // to go through the whole guide in between for nothing. Each half-hour only uses shows
    // inside its own window, so what's found is the same.
    val order = slots.indices.sortedBy { slots[it].fromMs }
    val groups = ArrayList<MutableList<Int>>()
    var groupTo = Long.MIN_VALUE
    for (i in order) {
        val s = slots[i]
        if (groups.isEmpty() || s.fromMs > groupTo + 2 * HOUR) { groups += mutableListOf(i); groupTo = s.toMs }
        else { groups.last() += i; groupTo = maxOf(groupTo, s.toMs) }
    }
    if (groups.size == 1) return guideHitsBySlotOnce(slots, gentle, rev)
    val out = arrayOfNulls<List<Pair<String, EpgProgram>>>(slots.size)
    for (g in groups) {
        checkpoint()
        val got = guideHitsBySlotOnce(g.map { slots[it] }, gentle, rev)
        g.forEachIndexed { j, i -> out[i] = got[j] }
    }
    return out.map { it.orEmpty() }
}
internal fun SportsMatcher.guideHitsBySlotOnce(slots: List<GuideSlot>, gentle: Boolean, rev: Long? = null): List<List<Pair<String, EpgProgram>>> {
    if (slots.isEmpty()) return emptyList()
    val words = slots.flatMapTo(HashSet<String>()) { it.words }
    val from = slots.minOf { it.fromMs }
    val to = slots.maxOf { it.toMs }
    val minStop = slots.minOf { it.minStopMs }
    val src = pickSource(rev, from, to, words)
    val t0 = System.currentTimeMillis()
    val out = if (src == From.TABLE) sportsCatching {
        hitsBySlot(src, slots, words, from, to, minStop, gentle)
    }.getOrElse {
        rejectTable("read failed; whole guide used")
        return hitsBySlot(From.GUIDE, slots, words, from, to, minStop, gentle)
    } else hitsBySlot(src, slots, words, from, to, minStop, gentle)
    if (src != From.TABLE) return out
    val tTable = System.currentTimeMillis() - t0
    if (!checkSlots) {
        tableNote("${slots.size} half-hours read from it in $tTable ms")
        return out
    }
    // First use since it was built: the whole guide too, to check nothing is missed.
    val t1 = System.currentTimeMillis()
    val full = hitsBySlot(From.GUIDE, slots, words, from, to, minStop, gentle)
    checkSlots = false
    val tFull = System.currentTimeMillis() - t1
    val differ = slots.indices.filter { i ->
        canonicalHits(out[i]) != canonicalHits(full[i])
    }
    if (differ.isEmpty()) {
        tableNote("check: same shows for all ${slots.size} half-hours (table $tTable ms, whole guide ${tFull / 1000} s)")
        return out
    }
    rejectTable("check: ${differ.size} of ${slots.size} half-hours DIFFER (" +
        differ.take(3).joinToString { i -> slots[i].slot.first().title.take(40) } + "); the whole guide's result is used")
    return full
}
internal fun SportsMatcher.hitsBySlot(
    src: From,
    slots: List<GuideSlot>,
    words: Set<String>,
    from: Long,
    to: Long,
    minStop: Long,
    gentle: Boolean
): List<List<Pair<String, EpgProgram>>> {
    val out = List(slots.size) { ArrayList<Pair<String, EpgProgram>>() }
    // Every word looked for, by its first word, so a show only needs checking against the few that start like one of its own words.
    val wordIndex = SportsGuideWords(words)
    val seen = List(slots.size) { HashSet<String>() }
    val matchingSlots = IntArray(slots.size)
    // The part that has to run in the guide's order (who gets which show); the text matching before it doesn't.
    fun place(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, m: Set<String>) {
        var matchingCount = 0
        for (i in slots.indices) {
            val s = slots[i]
            if (start < s.fromMs || start >= s.toMs || stop <= s.minStopMs) continue
            if (s.words.none { it in m }) continue
            matchingSlots[matchingCount++] = i
        }
        if (matchingCount == 0) return

        // Overlapping windows keep independent duplicate checks, but share the listing and
        // each alias hit. Appending one listing at a time preserves the order in every slot.
        var program: EpgProgram? = null
            for (ch in channels) {
            val key = "$ch|$start"
            var hit: Pair<String, EpgProgram>? = null
            for (index in 0 until matchingCount) {
                val slot = matchingSlots[index]
                if (!seen[slot].add(key)) continue
                if (hit == null) {
                    val listing = program ?: EpgProgram(
                        startMs = start, stopMs = stop, title = title, description = descr, category = cat
                    ).also { program = it }
                    hit = ch to listing
                }
                out[slot] += hit
            }
        }
    }
    fun consider(channels: List<String>, start: Long, stop: Long, title: String, descr: String?, cat: String?, nt: String, nd: String) {
        val m = wordIndex.matched(nt, nd) ?: return
        place(channels, start, stop, title, descr, cat, m)
    }
    if (src == From.GUIDE) {
        val scanT0 = System.nanoTime()
        scanGuideText(from, to, minStop, wantDesc = true, gentle = gentle, words = words, onRow = ::consider)
        LiveTvLoadReport.add("Sports guide scan: ${(System.nanoTime() - scanT0) / 1_000_000} ms (${slots.size} half-hours, ${words.size} words)")
    } else {
        readRows(src, from, to, minStop, wantDesc = true, gentle = gentle) { ch, start, stop, title, descr, cat, nt, nd ->
            consider(listOf(ch), start, stop, title, descr, cat, nt, nd)
        }
    }
    return out
}
/** Words by their first word for the optional bounded index. */
internal fun SportsMatcher.byFirstWord(words: Collection<String>): Map<String, List<String>> {
    val byFirst = HashMap<String, MutableList<String>>()
    words.forEach { w -> byFirst.getOrPut(w.substringBefore(' ')) { ArrayList() } += w }
    return byFirst
}

// ------------------------------------------------------------------ where the guide is read from
