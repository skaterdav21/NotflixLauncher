package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveTvSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import com.nuvio.tv.livetv.data.editCalendarChannelPicks
import com.nuvio.tv.livetv.data.channelRange
import com.nuvio.tv.livetv.data.findByWords
import com.nuvio.tv.livetv.data.program
import com.nuvio.tv.livetv.calendar.CalendarRepository.Candidate
import com.nuvio.tv.livetv.calendar.CalendarRepository.SavedChannel
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.epKey
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.sameShow
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.searchWord
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tmdbOf
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tvmazeOf
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale

internal fun CalendarRepository.matchGuide() {
    guideWork.request()
}
internal suspend fun CalendarRepository.matchGuideNow() {
    mutex.withLock {
        val s = settings.value
        val cur = _state.value
        if (baseEntries.isNotEmpty()) {
            baseEntries = byTime(withGuide(baseEntries.map { if (it.kind == CalendarKind.EPISODE) it.copy(guide = null, guideOptions = emptyList()) else it }, s))
            _state.value = cur.copy(entries = withGames(baseEntries))
        }
    }
    val a = _airing.value
    if (a.entries.isNotEmpty()) _airing.value = a.copy(entries = withGuide(a.entries.map { it.copy(guide = null, guideOptions = emptyList()) }, settings.value))
    applyPlans()
}
fun CalendarRepository.pickKey(network: String?): String? = network?.let { LiveTvRepository.normalize(it) }?.takeIf { it.isNotEmpty() }
/**
 * [e] looked up in the guide again, now (before recording or watching it, so a guide that
 * finished loading since is used). The Calendar is updated with what's found.
 */
suspend fun CalendarRepository.rematch(e: CalendarEntry): CalendarEntry = kotlinx.coroutines.withContext(Dispatchers.IO) { rematchNow(e) }
internal suspend fun CalendarRepository.rematchNow(e: CalendarEntry): CalendarEntry {
    if (e.kind != CalendarKind.EPISODE) return e
    val fresh = runCatching { withGuide(listOf(e.copy(guide = null, guideOptions = emptyList())), settings.value).first() }.getOrDefault(e)
    if (fresh.guideOptions != e.guideOptions) {
        mutex.withLock {
            baseEntries = baseEntries.map { if (it.key == e.key) fresh else it }
            _state.value = _state.value.copy(entries = _state.value.entries.map { if (it.key == e.key) fresh else it })
        }
        val a = _airing.value
        if (a.entries.any { it.key == e.key }) _airing.value = a.copy(entries = a.entries.map { if (it.key == e.key) fresh else it })
    }
    return fresh
}
/** A channel's name, with its group when another channel of yours has the same name ("Comedy Central · UK | Entertainment"). */
fun CalendarRepository.channelLabel(hit: CalendarGuideHit): String {
    val list = liveRepo.channels.value
    val shared = sharedNames?.takeIf { it.first === list }?.second ?: run {
        val counts = HashMap<String, Int>()
        list.forEach { c -> val n = LiveTvRepository.normalize(c.name); counts[n] = (counts[n] ?: 0) + 1 }
        counts.filterValues { it > 1 }.keys.also { sharedNames = list to it }
    }
    val g = hit.group
    return if (g != null && LiveTvRepository.normalize(hit.channelName) in shared) "${hit.channelName} · $g" else hit.channelName
}
/**
 * One episode as the Calendar sees it (when it airs, on which of your channels), for its
 * menu on the show's page. Null when TVmaze doesn't know the show or the episode.
 */
suspend fun CalendarRepository.episodeEntry(videoId: String, season: Int, episode: Int): CalendarEntry? = kotlinx.coroutines.withContext(Dispatchers.IO) { episodeEntryNow(videoId, season, episode) }
internal suspend fun CalendarRepository.episodeEntryNow(videoId: String, season: Int, episode: Int): CalendarEntry? = runCatching {
    val contentId = if (videoId.startsWith("tmdb:")) videoId.split(':').take(2).joinToString(":") else videoId.substringBefore(':')
    _state.value.entries.firstOrNull {
        it.kind == CalendarKind.EPISODE && it.contentId == contentId && it.season == season &&
            it.episode != null && episode in it.episode..(it.lastEpisode ?: it.episode)
    }?.let { return@runCatching rematchNow(it) }
    val imdb = contentId.takeIf { it.startsWith("tt") }
    val tvmId = tvmazeOf(contentId) ?: sources.tvmazeId(imdb, tmdbOf(contentId)) ?: return@runCatching null
    val data = sources.cachedShow(tvmId)?.takeIf { d -> d.episodes.any { it.season == season && it.number == episode } }
        ?: sources.fetchShow(tvmId) ?: return@runCatching null
    val ep = data.episodes.firstOrNull { it.season == season && it.number == episode } ?: return@runCatching null
    val candidate = Candidate(contentId, "series", data.show.name, data.show.image, null, imdb ?: data.show.imdb, tmdbOf(contentId), null,
        mutableSetOf(), null)
    val e = episodesOf(candidate, data.copy(episodes = listOf(ep)), null, settings.value, LocalDate.of(1900, 1, 1), LocalDate.of(2999, 1, 1))
        .firstOrNull() ?: return@runCatching null
    withGuide(listOf(e), settings.value).first()
}.getOrNull()
/**
 * The channel saved for [e] (set for the show, or for its network), as words for the channel
 * list, and where it's kept (to forget it). Null when nothing's saved.
 */
fun CalendarRepository.savedChoice(e: CalendarEntry): Pair<String, String>? {
    val chans = liveRepo.channels.value
    fun name(key: String) = chans.firstOrNull { it.key == key }?.let { c -> c.name + (c.group.takeIf { g -> g.isNotBlank() }?.let { g -> " · $g" } ?: "") }
        ?: text(R.string.iptv_calendar_channel_gone)
    showChannel(e.contentId)?.let { return text(R.string.iptv_calendar_using_channel_for, name(it), e.title) to showPickKey(e.contentId) }
    val network = e.network ?: return null
    val k = pickKey(network) ?: return null
    val v = channelPicks.value[k] ?: return null
    return text(R.string.iptv_calendar_always_using_channel_for, name(v), network) to k
}
/** Every channel you've told the Calendar to use (Settings → Calendar → Saved Channels). */
fun CalendarRepository.savedChannels(): List<SavedChannel> {
    val chans = liveRepo.channels.value.associateBy { it.key }
    val names = (_state.value.entries + _airing.value.entries).associate { it.contentId to it.title } +
        follows.value.associate { (it.imdbId ?: it.id) to it.name }
    return channelPicks.value.map { (k, v) ->
        val ch = chans[v]
        val chText = ch?.let { c -> c.name + (c.group.takeIf { g -> g.isNotBlank() }?.let { g -> " ($g)" } ?: "") } ?: text(R.string.iptv_calendar_channel_gone)
        if (k.startsWith("show|")) {
            val id = k.removePrefix("show|")
            SavedChannel(k, names[id] ?: id, true, chText)
        } else SavedChannel(k, k, false, chText)
    }.sortedWith(compareBy<SavedChannel> { it.forShow }.thenBy { it.label.lowercase() })
}
/** The network names as you'd write them (picks are kept by a squashed name). */
fun CalendarRepository.networkLabel(e: CalendarEntry?): String? = e?.network
/** Forgets a saved channel. */
suspend fun CalendarRepository.forgetSaved(pickKey: String) {
    prefs.editCalendarChannelPicks { raw ->
        val o = runCatching { org.json.JSONObject(raw.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        o.remove(pickKey)
        o.toString()
    }
    infoMemo.clear()
    delay(300)
    matchGuide()
}
/** Where the channel you set for a show yourself is kept (with the network picks). */
fun CalendarRepository.showPickKey(contentId: String) = "show|$contentId"
/** The channel you set for this show yourself, if any. */
fun CalendarRepository.showChannel(contentId: String): String? = channelPicks.value[showPickKey(contentId)]
/** Sets the channel for a show yourself (null: back to the channels found in the guide). */
suspend fun CalendarRepository.setShowChannel(contentId: String, channelKey: String?) {
    val k = showPickKey(contentId)
    prefs.editCalendarChannelPicks { raw ->
        val o = runCatching { org.json.JSONObject(raw.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        if (channelKey == null) o.remove(k) else o.put(k, channelKey)
        o.toString()
    }
    infoMemo.clear()
    delay(300) // the saved pick reaches channelPicks first
    matchGuide()
}
/** Every channel you have, to set one for a show. */
fun CalendarRepository.channelsForPicker(): List<com.nuvio.tv.livetv.model.LiveChannel> = liveRepo.channels.value
/** The channel remembered for [network], if any. */
fun CalendarRepository.pickedChannel(network: String?): String? = pickKey(network)?.let { channelPicks.value[it] }
/** Remembers [hit]'s channel for [network] (or forgets the pick with null). */
suspend fun CalendarRepository.setChannelPick(network: String?, hit: CalendarGuideHit?) {
    val k = pickKey(network) ?: return
    prefs.editCalendarChannelPicks { raw ->
        val o = runCatching { org.json.JSONObject(raw.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        if (hit == null) o.remove(k) else o.put(k, hit.channelKey)
        o.toString()
    }
    infoMemo.clear()
    delay(300) // the saved pick reaches channelPicks first
    matchGuide()
}
/** What's saved for [e] right now (its own channel, else its network's). */
fun CalendarRepository.savedKey(e: CalendarEntry): String? = showChannel(e.contentId) ?: pickedChannel(e.network)
/**
 * "Always use this channel" from the channel list: saved for this show (it becomes "your
 * channel"), and an older network-wide choice is dropped so it can't win. Null: forgets both.
 */
suspend fun CalendarRepository.setAlways(e: CalendarEntry, hit: CalendarGuideHit?) {
    val net = pickKey(e.network)
    val sk = showPickKey(e.contentId)
    prefs.editCalendarChannelPicks { raw ->
        val o = runCatching { org.json.JSONObject(raw.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
        if (hit == null) { o.remove(sk); if (net != null) o.remove(net) }
        else { o.put(sk, hit.channelKey); if (net != null) o.remove(net) }
        o.toString()
    }
    infoMemo.clear()
    delay(300)
    matchGuide()
}
/**
 * Episodes on channels in your Live TV guide, from now to a week ahead. Every channel showing
 * it is kept (best first: the one you picked for the network, then the channel named for the
 * network, your favorites, HD), so you can choose.
 */
internal suspend fun CalendarRepository.withGuide(entries: List<CalendarEntry>, s: LiveTvSettings): List<CalendarEntry> {
    val channels = liveRepo.channels.value
    if (channels.isEmpty()) return entries.map { it.withGuideTime() }
    val now = System.currentTimeMillis()
    val wanted = entries.filter { e ->
        val t = e.sourceAirMs
        e.kind == CalendarKind.EPISODE && t != null && !e.streaming && t > now - 3 * CalendarSources.HOUR && t < now + 8 * CalendarSources.DAY
    }
    if (wanted.isEmpty()) return entries.map { it.withGuideTime() }
    // Mountain / Pacific: the delayed West Coast airing is the usual one, not a "later" feed.
    val west = CalendarAirTimes.westOfCentral()
    val shift = s.epgOffsetMinutes * 60_000L
    val byKey = channels.associateBy { it.key }
    val favorites = runCatching { prefs.userState.first().favorites.toSet() }.getOrDefault(emptySet())
    val picks = channelPicks.value
    val hd = Regex("(?i)\\b(fhd|hd|1080|4k|uhd)\\b")
    val found = HashMap<String, List<CalendarGuideHit>>()
    // One small look per episode, at its own air time. (One big look for every show at once
    // ran into the limit on results: common words, and shows on many channels, used it up
    // and most episodes found nothing.)
    for (e in wanted) {
        val word = searchWord(e.title).takeIf { it.length >= 3 }
        val air = e.sourceAirMs!!
        // When it's expected here without the guide (West Coast: the delayed airing).
        val expectedOff = (e.noGuideAirMs ?: air) - air
        val hits = if (word == null) emptyList() else runCatching {
            guideDb.findByWords(
                fromMs = air - 80 * 60_000L - shift,
                toMs = air + 205 * 60_000L - shift,
                minStopMs = now - shift,
                words = listOf(word),
                inDescription = false,
                limit = 3_000
            )
        }.getOrDefault(emptyList())
        val net = e.network?.let { LiveTvRepository.normalize(it) }.orEmpty()
        val picked = picks[showPickKey(e.contentId)] ?: picks[pickKey(e.network) ?: ""]
        val wantedEp = if (e.season != null && e.episode != null) "s${e.season}e${e.episode}" else null
        val lastEp = e.lastEpisode ?: e.episode
        val epTitle = e.episodeTitle?.let { LiveTvRepository.normalize(it) }?.takeIf { it.length >= 4 }
        var looked = 0
        val options = hits.mapNotNull { (key, p0) ->
            val ch = byKey[key] ?: return@mapNotNull null
            if (!sameShow(p0.title, e.title)) return@mapNotNull null
            val p = if (shift == 0L) p0 else p0.copy(startMs = p0.startMs + shift, stopMs = p0.stopMs + shift)
            val off = p.startMs - air
            // Around the first airing; a later feed (West Coast) up to about 3 hours after.
            if (off < -75 * 60_000L || off > 200 * 60_000L) return@mapNotNull null
            // The guide's episode number (or episode title), when it has one: a different
            // episode at that time is a rerun, not tonight's.
            val guideEp = if (looked++ < 60) runCatching { guideDb.program(key, p0.startMs)?.episode }.getOrNull() else null
            val gk = epKey(guideEp)
            val sameEp = when {
                gk == null -> null
                gk.startsWith("s") && wantedEp != null -> {
                    val m = Regex("s(\\d+)e(\\d+)").find(gk)
                    val gs = m?.groupValues?.get(1)?.toInt()
                    val ge = m?.groupValues?.get(2)?.toInt()
                    when {
                        gs == null || ge == null -> null
                        gs == e.season -> ge in (e.episode ?: -1)..(lastEp ?: -1)
                        // An older season at that hour: a rerun.
                        gs < (e.season ?: 0) -> false
                        // A higher number: the guide counts seasons its own way. Can't tell.
                        else -> null
                    }
                }
                gk.startsWith("x:") && epTitle != null -> gk.removePrefix("x:").contains(epTitle)
                else -> null
            }
            if (sameEp == false) return@mapNotNull null
            // Later than expected here (West Coast boxes expect the delayed airing).
            val later = off - (if (west) expectedOff else 0L) > 75 * 60_000L
            val chName = LiveTvRepository.normalize(ch.name)
            var score = 0
            if (key == picked) score += 1_000
            if (sameEp == true) score += 200
            if (com.nuvio.tv.livetv.ui.titleMarks(p0.title).isNew) score += 50
            if (net.isNotEmpty() && (chName == net || chName.startsWith(net) || chName.contains(net))) score += 100
            if (key in favorites) score += 40
            if (hd.containsMatchIn(ch.name)) score += 5
            if (later) score -= 300
            // West Coast box: an East feed (hours before the airing expected here) is kept as a
            // choice, but the local airing comes first, so the Calendar shows the local time.
            val eastFeed = west && expectedOff > 0 && off < expectedOff - 75 * 60_000L
            if (eastFeed) score -= 300
            val gap = if (west) kotlin.math.abs(off - expectedOff) else kotlin.math.abs(off)
            score -= (gap / 60_000L).toInt().coerceAtMost(75)
            score to CalendarGuideHit(
                ch.key, ch.name, ch.logo, p.startMs, p.stopMs, p.title,
                playlist = ch.sourceName, catchup = ch.catchup != null, later = later, favorite = key in favorites,
                group = ch.group.ifBlank { null }, confirmed = sameEp == true
            )
        }.distinctBy { it.second.channelKey }.sortedByDescending { it.first }.map { it.second }
        // The channel you set for this show yourself (its guide may call it something else, or
        // have no guide at all): whatever's on it at that time, else the episode's own times.
        val mine = picks[showPickKey(e.contentId)]?.let { byKey[it] }?.let { ch ->
            val progs = runCatching { guideDb.channelRange(ch.key, air - 75 * 60_000L - shift, air + 200 * 60_000L - shift) }
                .getOrDefault(emptyList())
                .map { if (shift == 0L) it else it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
            // The show itself at the first airing or the one expected here (a West Coast
            // feed), else whatever's on at the first airing.
            val expected = air + expectedOff
            fun on(t: Long, pr: EpgProgram) = pr.startMs <= t + 10 * 60_000L && pr.stopMs > t
            val p = progs.firstOrNull { sameShow(it.title, e.title) && (on(air, it) || on(expected, it)) }
                ?: progs.firstOrNull { on(air, it) }
            CalendarGuideHit(
                ch.key, ch.name, ch.logo,
                p?.startMs ?: expected, p?.stopMs ?: (expected + (e.runtimeMin ?: 60) * 60_000L), p?.title ?: e.title,
                playlist = ch.sourceName, catchup = ch.catchup != null, favorite = ch.key in favorites, mine = true,
                group = ch.group.ifBlank { null }
            )
        }
        val all = listOfNotNull(mine) + options.filter { it.channelKey != mine?.channelKey }
        if (all.isNotEmpty()) found[e.key] = all
    }
    return entries.map { e ->
        val options = found[e.key] ?: return@map e.withGuideTime()
        e.copy(guide = options.first(), guideOptions = options).withGuideTime()
    }
}
/**
 * Shows the time it airs on the channel you'd use ([bestHit]: your saved channel, else the best
 * match in your guide), so a West Coast box watching an East feed sees the East feed's time and
 * one watching a local channel sees the local time. Not in the guide: TVmaze's time (adjusted
 * for the West Coast, see [CalendarAirTimes]).
 */
/** In time order again (a time from the guide can move an episode). */
internal fun CalendarRepository.byTime(list: List<CalendarEntry>) =
    list.sortedWith(compareBy<CalendarEntry> { it.day }.thenBy { it.airMs ?: Long.MAX_VALUE }.thenBy { it.title })
