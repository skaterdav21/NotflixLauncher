package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.livetv.sports.SportsRepository.GameChannels
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.LIVE_LOOK_MS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.OTHER_LEAGUES_AFTER_HOME
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.OTHER_LEAGUES_FALLBACK
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.VIDEO_EMPTY_FRESH_MS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.VIDEO_FRESH_MS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.VOD_FRESH_MS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.WARM_DELAY_MS

/**
 * A game page opened: look for it in your sports addons (live streams, or for a finished game its
 * replays and highlights). Nothing is asked until a game is opened; while it's open and nothing
 * is found yet, it looks again every minute and a half (streams appear close to the start).
 */
fun SportsRepository.openGame(ev: SportsEvent) {
    findChannelsNow(ev)
    addonJobs.remove(ev.id)?.cancel()
    if (ev.state == GameState.POST) lookForVideos(ev)
    if (ev.state == GameState.POST) {
        // Already being looked for since the card was highlighted: carry on with that.
        synchronized(warmLock) {
            val w = warmJob
            if (warmId == ev.id && w != null && w.isActive) {
                warmJob = null
                warmId = null
                if (warmAsking) {
                    addonJobs[ev.id] = w
                    return
                }
                // Still waiting its moment: ask right away instead.
                w.cancel()
            }
        }
        if (vodFresh(ev.id)) return
    }
    addonJobs[ev.id] = scope.launch {
        var round = 0
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            val got = lookInAddons(ev)
            if (ev.state == GameState.POST || got || ++round >= 20) break
            delay(90_000L)
        }
    }
}
/**
 * A game that's on (or about to be) with no channel yet was opened, or asked for with Hold OK:
 * look for its channels right now, on their own, instead of waiting for the next full search
 * (which can be ten minutes off), and keep looking every minute while the page is open.
 */
fun SportsRepository.findChannelsNow(ev: SportsEvent) {
    if (ev.state == GameState.POST || !ev.hasTime) return
    if (ev.startMs > System.currentTimeMillis() + SportsMatcher.AHEAD_MS) return
    if (!_matches.value[ev.id].isNullOrEmpty()) return
    if (findJobs[ev.id]?.isActive == true) return
    findJobs[ev.id] = scope.launch {
        var round = 0
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            if (findOnce(ev) || ++round >= 10 || viewers.value == 0) break
            delay(60_000L)
        }
    }
}
internal suspend fun SportsRepository.findOnce(ev: SportsEvent): Boolean = withContext(Dispatchers.Default) {
    val live = prefs.settings.first()
    val user = prefs.userState.first()
    val channels = matchChannels(live, user)
    if (channels.isEmpty()) return@withContext false
    _finding.update { it + 1 }
    try {
        val now = System.currentTimeMillis()
        val picks = SportsPickedChannels.resolve(settings.value, channelStore.displayChannels.value)
        val current = events.value.firstOrNull { it.id == ev.id } ?: ev
        val result = sportsCatching {
            matcher.match(SportsMatcher.Input(
                events = listOf(current), channels = channels, quality = user.channelQuality,
                shiftMs = live.epgOffsetMinutes * MINUTE, settings = picks, now = now, cacheSlots = false
            ))
        }.getOrNull() ?: return@withContext false
        val found = result.matches[ev.id].orEmpty()
        val took = System.currentTimeMillis() - now
        if (found.isEmpty()) {
            LiveTvLoadReport.add("Sports: looked for ${ev.title} directly: nothing yet (${took} ms)")
            return@withContext false
        }
        LiveTvLoadReport.add("Sports: found ${found.size} channels for ${ev.title} by looking for it directly in ${took} ms (${found.first().how})")
        _matches.update { it + (ev.id to found) }
        rebuildLiveScores()
        true
    } finally {
        _finding.update { it - 1 }
    }
}
/** Replays found for this game a few minutes ago at most: no need to ask again. */
internal fun SportsRepository.vodFresh(eventId: String): Boolean =
    _addonVod.value[eventId]?.isNotEmpty() == true &&
        System.currentTimeMillis() - (vodAt[eventId] ?: 0L) < VOD_FRESH_MS
/**
 * A finished game's card is highlighted: start looking for its replays now (after a moment, so
 * moving across cards asks for nothing), so they're there when the game is opened. Only the
 * card you're on is looked for.
 */
fun SportsRepository.warmGame(ev: SportsEvent) {
    if (ev.state != GameState.POST) return
    synchronized(warmLock) {
        if (warmId == ev.id && warmJob?.isActive == true) return
        if (addonJobs.containsKey(ev.id) || vodFresh(ev.id)) return
        warmJob?.cancel()
        warmId = ev.id
        warmAsking = false
        warmJob = scope.launch {
            delay(WARM_DELAY_MS)
            warmAsking = true
            lookForVideos(ev)
            lookInAddons(ev)
        }
    }
}

// ---- official videos (see SportsVideos)
/** A finished game's official videos, looked for once (again after a while: they keep coming for a few hours). */
internal fun SportsRepository.lookForVideos(ev: SportsEvent) {
    if (ev.state != GameState.POST) return
    val at = videoAt[ev.id]
    val have = _videos.value[ev.id]
    val fresh = if (have.isNullOrEmpty()) VIDEO_EMPTY_FRESH_MS else VIDEO_FRESH_MS
    if (at != null && System.currentTimeMillis() - at < fresh) return
    if (videoJobs[ev.id]?.isActive == true) return
    videoJobs[ev.id] = scope.launch {
        try {
            val espn = runCatching { summaryFor(ev)?.videos }.getOrNull().orEmpty()
            val found = videos.find(ev, espn).map { SportsVideos.match(it) }
            _videos.update { it + (ev.id to found) }
            videoAt[ev.id] = System.currentTimeMillis()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            _videos.update { if (it.containsKey(ev.id)) it else it + (ev.id to emptyList()) }
        } finally {
            videoJobs.remove(ev.id)
        }
    }
}
/** A picked video ready to play (NHL's and YouTube's links are worked out now); null: it can't be. */
suspend fun SportsRepository.playableVideo(ch: LiveChannel): LiveChannel? =
    if (SportsVideos.needsResolving(ch)) videos.playable(ch) else ch
/** One look through your sports addons for [ev], shown add-on by add-on as each answers; true when something was found. */
internal suspend fun SportsRepository.lookInAddons(ev: SportsEvent): Boolean {
    fun show(found: SportsAddonSource.Found, done: Boolean) {
        if (done || found.live.isNotEmpty()) _addonLive.update { it + (ev.id to found.live) }
        if (done || found.vod.isNotEmpty()) _addonVod.update { it + (ev.id to found.vod) }
        _vodAddons.update { it + (ev.id to found.vodAddons) }
        _suggestNuvioSports.value = found.suggestNuvioSports
    }
    val found = try {
        addonSource.find(ev) { show(it, false) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
    if (found != null) {
        show(found, true)
        if (ev.state == GameState.POST) vodAt[ev.id] = System.currentTimeMillis()
    } else if (ev.state == GameState.POST) {
        // Couldn't ask: show the "nothing found" text rather than "looking" forever.
        _addonVod.update { it + (ev.id to emptyList()) }
    }
    return found != null && (found.live.isNotEmpty() || found.vod.isNotEmpty())
}
/** The game page was closed: stop looking. */
fun SportsRepository.closeGame(eventId: String) {
    findJobs.remove(eventId)?.cancel()
    addonJobs.remove(eventId)?.cancel()
}
/**
 * The next channel for the game [failedKey] is showing: its other copies (FHD, HD, SD) first,
 * then the other channels sure to be showing it, in the game page's order (your region first).
 */
internal fun SportsRepository.nextChannelForGame(failedKey: String, canTry: (LiveChannel) -> Boolean): LiveChannel? {
    if (!backupOn.value) return null
    val now = System.currentTimeMillis()
    val evs = events.value.associateBy { it.id }
    val list = matches.value.entries.firstOrNull { (id, l) ->
        val ev = evs[id] ?: return@firstOrNull false
        val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 15 * MINUTE)
        on && l.any { it.channel.key == failedKey && (it.sure || it.score >= 150) }
    }?.value ?: return null
    val failed = list.first { it.channel.key == failedKey }
    val copyKey = SportsMatcher.copyKey(failed.channel)
    val left = list.filter { canTry(it.channel) }
    val copies = left.filter { SportsMatcher.copyKey(it.channel) == copyKey }
    val others = left.filter { (it.sure || it.score >= 150) && it !in copies }
    return (copies + others).firstOrNull()?.channel
}
/** The live game (or one starting within 15 minutes) [channelKey] is sure to be showing, and its channel list. */
internal fun SportsRepository.liveGameOn(channelKey: String): Pair<SportsEvent, List<ChannelMatch>>? {
    val now = System.currentTimeMillis()
    val evs = events.value.associateBy { it.id }
    var game: SportsEvent? = null
    val list = matches.value.entries.firstOrNull { (id, l) ->
        val ev = evs[id] ?: return@firstOrNull false
        val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 15 * MINUTE)
        (on && l.any { it.channel.key == channelKey && (it.sure || it.score >= 150) }).also { if (it) game = ev }
    }?.value ?: return null
    return (game ?: return null) to list
}
/**
 * The player's backup lists (Right twice, the bar's Backups button): the live game (or one
 * starting within 15 minutes) that [channelKey] is showing, and every other channel showing it
 * in the game page's order (your region first), the same channels "won't play" moves through,
 * then the game's streams from your sports add-ons. [exclude]: channels the list already shows
 * (this channel's own copies). Null when the channel isn't showing a game we know of, Sports is
 * off, or there is nothing else.
 */
fun SportsRepository.gameChannelsFor(channelKey: String, exclude: Set<String> = emptySet()): GameChannels? {
    if (!settings.value.showInSidebar) return null
    val (ev, list) = liveGameOn(channelKey) ?: return null
    val playing = list.first { it.channel.key == channelKey }
    val copyKey = SportsMatcher.copyKey(playing.channel)
    val picked = list.asSequence()
        .filter { it.channel.key != channelKey && it.channel.key !in exclude }
        // Your channels, then the game's streams from your sports add-ons (official videos stay on the game page).
        .filter { it.channel.sourceId != SportsVideos.SOURCE_ID }
        .filter { it.sure || it.score >= 150 || SportsMatcher.copyKey(it.channel) == copyKey }
        .distinctBy { it.channel.key }
        .toList()
    val others = picked.map { it.channel }
    if (others.isEmpty()) return null
    val league = SportsCatalog.league(ev.leagueId)
    val sides = if (league != null) ev.ordered(league.sport) else ev.sides
    val title = if (sides.size == 2) sides.joinToString(" vs ") { it.team.name } else ev.title
    return GameChannels(title, others, ev, picked.associateBy { it.channel.key })
}
/**
 * A live game (or one starting within half an hour) is being watched or picked somewhere other
 * than its game page (the player, Quick Channels' Games list, Multiview): its streams from your
 * sports add-ons are looked for, so they show next to your channels. Asked once every few
 * minutes at most; nothing when the game page is already looking.
 */
fun SportsRepository.lookForLiveStreams(ev: SportsEvent) {
    if (!settings.value.showInSidebar) return
    val now = System.currentTimeMillis()
    val on = ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs - now < 30 * MINUTE)
    if (!on) return
    if (addonJobs[ev.id]?.isActive == true || liveLookJobs[ev.id]?.isActive == true) return
    if (now - (liveLookAt[ev.id] ?: 0L) < LIVE_LOOK_MS) return
    liveLookAt[ev.id] = now
    liveLookJobs[ev.id] = scope.launch {
        try { lookInAddons(ev) } finally { liveLookJobs.remove(ev.id) }
    }
}
fun SportsRepository.lookForLiveStreams(eventId: String) {
    events.value.firstOrNull { it.id == eventId }?.let { lookForLiveStreams(it) }
}
/** The game [channelKey] is showing (if any): its add-on streams (see [lookForLiveStreams]). */
fun SportsRepository.lookForStreamsOn(channelKey: String) {
    if (!settings.value.showInSidebar) return
    liveGameOn(channelKey)?.first?.let { lookForLiveStreams(it) }
}
/** A Home Sports row is shown: it lists games from every league, so their saved scores are read now. */
fun SportsRepository.wantAllSavedScores() { otherLeaguesWanted.value = true }
internal suspend fun SportsRepository.awaitOtherLeaguesWanted() {
    val t0 = System.currentTimeMillis()
    while (viewers.value == 0 && !otherLeaguesWanted.value && !followedGameOn() && SportsLive.pins.value.isEmpty() &&
        !com.nuvio.tv.livetv.startup.AppSettled.settledFor(OTHER_LEAGUES_AFTER_HOME, OTHER_LEAGUES_FALLBACK)
    ) {
        withTimeoutOrNull(1_000) { combine(viewers, otherLeaguesWanted) { v, w -> v > 0 || w }.first { it } }
    }
    val waited = System.currentTimeMillis() - t0
    if (waited > 1_000) LiveTvLoadReport.add("Sports: other leagues' saved scores read ${waited / 1000} s after start-up")
}
