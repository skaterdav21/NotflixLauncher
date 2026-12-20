package com.nuvio.tv.livetv.sports

import android.content.Context
import android.util.Log
import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.sports.probe.SportsProbeHistory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.R

/**
 * Everything behind the Sports page: today's games from ESPN (refreshed every 30 seconds while
 * a game is on and you're looking, much less otherwise), sports found in your guide, and which
 * of your channels show each one. Kept on the device so the page opens straight away.
 */
@Singleton
class SportsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    internal val prefs: LiveTvPreferences,
    internal val liveRepo: LiveTvRepository,
    internal val channelStore: LiveTvChannelStore,
    internal val guideDb: EpgDatabase,
    internal val playback: LiveTvPlaybackController,
    internal val addonSource: SportsAddonSource,
    youTube: com.nuvio.tv.data.trailer.InAppYouTubeExtractor,
    private val probeHistory: SportsProbeHistory,
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val feeds = SportsFeeds()
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube via TheSportsDB).
    internal val videos = SportsVideos({ feeds.dataRaw(it) }, youTube)
    // In the app's cache (see SportsDiskCache); made again if "Clear cache" emptied it meanwhile.
    private val sportsDir = SportsDiskCache.directory(context.filesDir, context.cacheDir)
    internal val dir: File get() = sportsDir.apply { mkdirs() }
    // Keep the optional guide index and parity checks on the existing test-channel gate.
    internal val matcher = SportsMatcher(guideDb, sportsDir, sportsTable = com.nuvio.tv.BuildConfig.NUVIO_CHANNEL == "test",
        validateSportsTable = com.nuvio.tv.BuildConfig.NUVIO_CHANNEL == "test",
        checkpoint = ::matchingCheckpoint)

    private fun matchingCheckpoint() {
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value) throw SportsMatchDeferred()
    }

    internal fun requiredDuringPlayback(): Set<String> {
        val now = System.currentTimeMillis()
        val f = follows.value
        val current = events.value
        val restored = reminderContext.value
        val requiredEvents = if (restored.isEmpty()) current else object : AbstractList<SportsEvent>() {
            override val size: Int get() = current.size + restored.size
            override fun get(index: Int): SportsEvent =
                if (index < current.size) current[index] else restored[index - current.size]
        }
        return SportsPlaybackPolicy.requiredLeagues(settings.value, f, requiredEvents, SportsLive.pins.value, now)
    }

    internal class ScoreRefreshDeferred : RuntimeException(null, null, false, false)

    internal fun scoreCheckpoint(leagueId: String) {
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && leagueId !in requiredDuringPlayback()) {
            throw ScoreRefreshDeferred()
        }
    }

    // Sports on/off is chosen per profile (Settings → Menu & Features): the shared settings
    // carry the first profile's choice, and each other profile's own choice sits on top.
    val settings: StateFlow<SportsSettings> = combine(prefs.sportsSettingsJson, prefs.sportsShowInSidebar) { json, flag ->
        SportsSettings.fromJson(json).let { if (flag == null) it else it.copy(showInSidebar = flag) }
    }.stateIn(scope, SharingStarted.Eagerly, SportsSettings())

    private val savedFollows = prefs.sportsMineJson.map { SportsFollows.fromJson(it) }
        .shareIn(scope, SharingStarted.Eagerly, replay = 1)
    val follows: StateFlow<SportsFollows> = savedFollows.stateIn(scope, SharingStarted.Eagerly, SportsFollows())

    /**
     * League Networks: the channels whose names say they're a league's own channel (NFL Network,
     * NBA TV…), by network id. Found by name only, so it's redone only when the channel list
     * changes; channels you've hidden or locked are left out.
     */
    val leagueNetworks: StateFlow<Map<String, List<LiveChannel>>> = combine(
        channelStore.displayChannels
            .distinctUntilChangedBy { list -> list.size to list.fold(0) { h, c -> h * 31 + c.name.hashCode() } }
            .map { LeagueNetworks.find(it) }
            .flowOn(Dispatchers.Default),
        prefs.userState,
        prefs.settings
    ) { found, user, live ->
        found.mapValues { (_, list) ->
            list.filter { ch ->
                ch.key !in user.hiddenChannels && ch.groupId !in user.hiddenGroups && !user.hidesPlaylistOf(ch) &&
                    !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
                    !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
            }
        }.filterValues { it.isNotEmpty() }
    }.stateIn(scope, SharingStarted.Lazily, emptyMap())

    internal class LeagueData(val events: List<SportsEvent>, val fetchedAt: Long, val error: String?)

    internal val leagueData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** ESPN games from the day after tomorrow to a week ahead (updated a few times a day). */
    internal val weekData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    internal val fixtureData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /**
     * Leagues you follow or show on My Teams: their games from a week ahead to five weeks ahead
     * (the week before that is in [weekData]), so a league's row runs well past this week; and
     * their results from the last [LEAGUE_BACK_DAYS] days, so a league that doesn't play every
     * week (Formula 1, the Champions League) still has its last race or round in its row.
     */
    internal val aheadData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Followed teams' whole seasons from ESPN, by followed team key. */
    internal val scheduleData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Non-league football (nuvio-data files): whole seasons, by league id. */
    internal val tsdbData = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    internal val tsdbTeams = java.util.concurrent.ConcurrentHashMap<String, List<TeamInfo>>()
    /** The app's own leagues filled from the nuvio-data files (WWE, MotoGP…): league id -> TheSportsDB id. */
    @Volatile internal var tsdbAlias: Map<String, String> = emptyMap()
    internal fun fromTsdb(id: String) = id.startsWith("tsdb/") || id in tsdbAlias
    internal fun tsdbFileId(id: String) = tsdbAlias[id] ?: id.removePrefix("tsdb/")
    /** Games of teams looked up on a table (their card), by team key: so their game pages open. */
    internal val lookedUp = MutableStateFlow<Map<String, LeagueData>>(emptyMap())
    /** Shows found in the guide, by day (the day's start). */
    internal val guideListings = MutableStateFlow<SportsMatcher.GuideListings?>(null)
    private val titleExclusions = savedFollows.map { it.excludedGuideTitles }
        .distinctUntilChanged().map(::SportsGuideTitleExclusions)
    /**
     * The guide's sports with excluded titles left out. Set together with [guideListings], so a
     * search round works with its own guide hits; excluded titles changing regroups the last hits.
     */
    internal val guideData = MutableStateFlow<Map<Long, List<SportsEvent>>>(emptyMap())

    /** Source choices are available offline, and also for leagues supplied by a later index. */
    internal val _listingSourceLeagues = MutableStateFlow(
        SportsCatalog.all.filter(SportsEventListings::hasSourceChoice).mapTo(HashSet()) { it.id }.toSet()
    )
    val listingSourceLeagues: StateFlow<Set<String>> = _listingSourceLeagues.asStateFlow()

    /**
     * Some guide/fixture cards are replaced before `known`. Restore only an explicitly chosen
     * source; keep the normal event/known projections and SportsDB precedence unchanged.
     */
    internal val listingContext: Flow<List<SportsEvent>> = combine(
        fixtureData, tsdbData, guideData,
        follows.map { f -> f.listingSources.filterValues { it != SportsListingSource.BOTH } }.distinctUntilChanged()
    ) { fixtures, tsdb, guide, choices -> selectedListingContext(fixtures, tsdb, guide, choices) }
        .distinctUntilChanged().flowOn(Dispatchers.Default)

    internal val reminderContext: StateFlow<List<SportsEvent>> = combine(
        fixtureData, guideData, follows.map { it.reminders }.distinctUntilChanged()
    ) { fixtures, guide, reminders -> reminderEvents(fixtures, guide, reminders, System.currentTimeMillis()) }
        .distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Resolve an explicitly opened cached card even after its source is hidden from listings. */
    fun eventById(eventId: String): SportsEvent? {
        events.value.firstOrNull { it.id == eventId }?.let { return it }
        known.value.firstOrNull { it.id == eventId }?.let { return it }
        val found = fixtureData.value.values.asSequence().flatMap { it.events.asSequence() }.firstOrNull { it.id == eventId }
            ?: guideData.value.values.asSequence().flatten().firstOrNull { it.id == eventId }
            ?: return null
        return SportsEventListings.withContext(emptyList(), listOf(found), System.currentTimeMillis()).first()
    }

    /** TheSportsDB's live rugby (match minute), read while a rugby game is on: see [RugbyLive]. */
    internal val rugbyLive = MutableStateFlow<RugbyLive.Snapshot?>(null)
    @Volatile internal var rugbyLiveReadAt = 0L

    /** TheSportsDB's TV listings (nuvio-data's sportsdb/tv.json): channels in many countries, for [events]. */
    internal val tvData = MutableStateFlow<List<TvListing>>(emptyList())
    private val tvCache = SportsTvListings.Cache()
    private val tvCountries = settings.map { SportsTvListings.countriesFor(it) }.distinctUntilChanged()

    /** Last round's clock copies of schedule and guide events, by the event they were made from. */
    @Volatile internal var timedCopies: Map<SportsEvent, SportsEvent> = java.util.IdentityHashMap()

    /** The newest data, before Score Delay: only [events] reads it. */
    private val withChannels: StateFlow<List<SportsEvent>> = combine(plainEvents(), tvData, tvCountries, TeamColors.version) { ev, tv, countries, _ ->
        val listed = runCatching { SportsTvListings.addChannels(ev, tv, countries, tvCache) }.getOrDefault(ev)
        // Each team in the same colours everywhere (see TeamColors).
        TeamColors.learnAll(listed)
        TeamColors.paintAll(listed)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Score Delay (Sports settings), see [SportsScoreDelay]. */
    internal val scoreDelay = SportsScoreDelay()
    internal val scoreDelayMs: StateFlow<Long> = settings.map { it.scoreDelaySeconds * 1_000L }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, settings.value.scoreDelaySeconds * 1_000L)
    /** Moves on when a held-back change is due, so it shows without waiting for new data. */
    internal val delayTick = MutableStateFlow(0)

    /**
     * Every game and event on the page's days (yesterday to a week ahead), with your country's
     * channels from the TV listings, and scores as late as Score Delay says.
     */
    val events: StateFlow<List<SportsEvent>> = combine(withChannels, scoreDelayMs, delayTick) { ev, delayMs, _ ->
        scoreDelay.apply(ev, delayMs, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** What [plainEvents] worked out for everything that isn't an ESPN game, and what it was worked out from. */
    internal class RestMemo(
        val f: Map<String, LeagueData>, val g: Map<Long, List<SportsEvent>>, val t: Map<String, LeagueData>,
        val minute: Long, val fp: Long, val rest: List<SportsEvent>
    )
    @Volatile internal var restMemo: RestMemo? = null

    internal data class EventInputs(
        val l: Map<String, LeagueData>, val w: Map<String, LeagueData>, val f: Map<String, LeagueData>,
        val g: Map<Long, List<SportsEvent>>, val t: Map<String, LeagueData>
    )

    /**
     * Everything we know, for My Teams: the page's days plus your teams' whole seasons and the
     * non-league seasons. A game in both counts once (the fresher copy, from the page's days).
     */
    /** Moves on every minute, so games that are over by the clock stop showing as live without new data. */
    private val minuteTick: StateFlow<Long> = flow { while (true) { emit(System.currentTimeMillis() / 60_000L); delay(60_000L); com.nuvio.tv.core.launcher.LauncherInFront.await() } }
        .stateIn(scope, SharingStarted.Eagerly, System.currentTimeMillis() / 60_000L)

    private class KnownInputs(val ev: List<SportsEvent>, val extra: List<SportsEvent>)

    /**
     * Painted copies of [known]'s games, kept while the colours stay the same. Season games
     * used to be painted again every minute: thousands of new copies a minute, and a new list
     * each time, which made the Sports pages and the channel search work everything out again.
     */
    private object KnownPaint {
        var version = -1
        var lastEv: List<SportsEvent>? = null
        var lastExtra: List<SportsEvent>? = null
        var painted = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
        /** Saved games shown as ended because they were live too long ago, by the saved copy. */
        var ended = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
        var result: List<SportsEvent>? = null
    }

    val known: StateFlow<List<SportsEvent>> = combine(
        combine(events, scheduleData, tsdbData, aheadData, lookedUp) { ev, s, t, a, lu ->
            val seen = HashSet<String>(ev.size * 2)
            ev.forEach { seen += dedupeKey(it) }
            val extra = (a.values.flatMap { it.events } + s.values.flatMap { it.events } + t.values.flatMap { it.events } + lu.values.flatMap { it.events })
                .filter { seen.add(dedupeKey(it)) }
            KnownInputs(ev, extra)
        },
        TeamColors.version,
        minuteTick
    ) { inp, version, _ ->
        val k = KnownPaint
        // Saved schedules can be days old: a game they still call live is over, and one they
        // still call upcoming that started hours ago is left out (the scoreboard, in `ev`,
        // has the real result for recent days). Checked every minute, by the clock.
        val now = System.currentTimeMillis()
        val fresh = k.version != version || k.lastEv !== inp.ev || k.lastExtra !== inp.extra
        if (k.lastExtra !== inp.extra) k.ended = java.util.IdentityHashMap()
        // (What SportsStale.fixSaved does, keeping each ended copy so it isn't made again every minute.)
        val all = ArrayList<SportsEvent>(inp.ev.size + inp.extra.size)
        all.addAll(inp.ev)
        for (e in inp.extra) {
            if (SportsStale.isStalePre(e, now)) continue
            all += if (SportsStale.isStaleLive(e, now)) k.ended.getOrPut(e) { SportsStale.fix(e, now) } else e
        }
        if (fresh) {
            // Games further ahead come from team schedules and season files, which often have no
            // colours: the same ones as the page's own days and the rest of the app.
            TeamColors.learnAll(all)
            val keep = java.util.IdentityHashMap<SportsEvent, SportsEvent>(all.size * 2)
            if (k.version == version) for (e in all) {
                val p = k.painted[e]
                if (p != null) keep[e] = p
            }
            k.painted = keep
            k.version = version; k.lastEv = inp.ev; k.lastExtra = inp.extra
        }
        val out = all.map { e -> k.painted.getOrPut(e) { TeamColors.paint(e) } }
        // Nothing changed since last minute: the same list, so nothing downstream runs again.
        val last = k.result
        if (last != null && last.size == out.size && last.indices.all { last[it] === out[it] }) last
        else out.also { k.result = it }
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())

    internal val _matches = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    // The normal round honours these requests too (notably prelims and games with a saved link).
    // A pass that was already underway cannot replace a newer explicit result.
    internal class GameSearch(val expiresAt: Long)
    internal val gameSearches = mutableMapOf<String, GameSearch>()
    internal val gameSearchLock = Mutex()
    internal val matchSaveLock = Mutex()
    @Volatile internal var initialMatchesRead = false
    internal var channelEdits = 0L
    internal val _addonLive = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())

    /** Your channel order (Live TV › Playback › Backups & Game Channels), as Sports uses it. */
    val channelOrder: StateFlow<SportsChannelSort> = prefs.settings.map { SportsChannelSort.from(it) }
        .distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, SportsChannelSort())

    internal class RankedMatches(
        val order: Pair<String, SportsChannelSort>,
        val playlists: Map<String, List<ChannelMatch>>,
        val addons: Map<String, List<ChannelMatch>>,
        val matches: Map<String, List<ChannelMatch>>,
    )

    // Used only by the single matches collector. Add-on lookups can update one game at a time.
    internal var lastRankedMatches: RankedMatches? = null
    /**
     * Event id -> the channels showing it, best first, with your "Channels from" region's
     * channels moved up. That's done here, on what's already matched, so changing the region
     * never searches the guide again (with no region chosen this is the list as it was).
     */
    internal val visiblePlaylistMatches = combine(_matches, titleExclusions) { existing, exclusions -> exclusions.visibleMatches(existing) }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    val matches: StateFlow<Map<String, List<ChannelMatch>>> = combine(
        visiblePlaylistMatches,
        settings.map { it.channelRegion }.distinctUntilChanged(),
        channelOrder,
        _addonLive
    ) { visible, region, sort, addon ->
        if (sort.enabled) return@combine rankGameMatches(visible, region, sort, addon)
        lastRankedMatches = null
        val m = if (region.isBlank()) visible else visible.mapValues { (_, list) -> ChannelRegions.regionFirst(list, region) }
        // Streams from your sports addons (HighFly…) go after your own channels.
        if (addon.isEmpty()) m else {
            val out = HashMap(m)
            for ((id, extra) in addon) if (extra.isNotEmpty()) out[id] = m[id].orEmpty() + extra
            out
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    internal val _addonVod = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their replays and highlights from your sports addons. */
    val vodMatches: StateFlow<Map<String, List<ChannelMatch>>> = _addonVod.asStateFlow()
    internal val _vodAddons = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    /** Finished games, once looked for: event id -> names of your addons that offer replays at all (empty: none). */
    val vodAddons: StateFlow<Map<String, List<String>>> = _vodAddons.asStateFlow()
    internal val _suggestNuvioSports = MutableStateFlow(false)
    /** Nuvio Live Sports isn't installed: a finished game with no replays recommends it. */
    val suggestNuvioSports: StateFlow<Boolean> = _suggestNuvioSports.asStateFlow()
    internal val addonJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    internal val findJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    internal val vodAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val warmLock = Any()
    internal var warmJob: kotlinx.coroutines.Job? = null
    internal var warmId: String? = null
    @Volatile internal var warmAsking = false

    internal val _videos = MutableStateFlow<Map<String, List<ChannelMatch>>>(emptyMap())
    /** Finished games: event id -> their official highlights, recaps and condensed games. */
    val videoMatches: StateFlow<Map<String, List<ChannelMatch>>> = _videos.asStateFlow()
    internal val videoAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val videoJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** Live TV's "Switch to a backup channel" setting: also covers moving to another channel showing the game. */
    internal val backupOn: StateFlow<Boolean> = prefs.settings.map { it.autoBackupChannel }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, true)

    init {
        // A channel showing a live game won't play or keeps freezing: the player asks here for
        // the next one showing it (wherever the game was started from: here, the Calendar, a
        // reminder, the guide).
        playback.gameFailover = ::nextChannelForGame
        playback.onBackupSwitched = { failed -> probeHistory.recordBackup(prefs.currentProfile, failed) }
        watchDelayedScores()
        // A game picked to watch, or streams found in your sports add-ons: the player's score,
        // game card and game panel follow them straight away.
        scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            combine(_addonLive, SportsLive.picked) { _, _ -> Unit }.collect { runCatching { rebuildLiveScores() } }
        }
        // Excluded titles changed: regroup the last guide hits without searching the guide again.
        scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            titleExclusions.drop(1).collect { exclusions ->
                val days = guideEvents(guideListings.value, exclusions)
                if (days != guideData.value) guideData.value = days
            }
        }
    }

    /** A live game and the other channels showing it (see [gameChannelsFor]). */
    data class GameChannels(
        val title: String,
        val channels: List<LiveChannel>,
        /** The game, and how each channel was matched to it (for what its guide says). */
        val event: SportsEvent? = null,
        val matched: Map<String, ChannelMatch> = emptyMap()
    ) {
        /** What [ch]'s guide says about the game ([onNow]: what's on it now), for the backup lists. */
        internal fun guideFor(ch: LiveChannel, onNow: com.nuvio.tv.livetv.model.EpgProgram?, now: Long, use24h: Boolean): GuideLine? {
            val ev = event ?: return null
            val m = matched[ch.key] ?: return null
            // An add-on's stream of the game has no guide: it's the game itself.
            if (ch.sourceId == SportsAddonSource.SOURCE_ID) return GuideLine(GuideKind.NOW, sportsText(R.string.sportsui_addon_stream_plain), null)
            return guideLine(ev, m, onNow, now, use24h)
        }
    }

    internal val liveLookAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val liveLookJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    internal val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    internal val _matching = MutableStateFlow(false)
    /** Looking through your channels and guide (the first time takes a few seconds). */
    /** Games being looked for one at a time (see [findChannelsNow]). */
    internal val _finding = MutableStateFlow(0)
    val matching: StateFlow<Boolean> = combine(_matching, _finding) { all, one -> all || one > 0 }
        .stateIn(scope, SharingStarted.Eagerly, false)
    internal val _problem = MutableStateFlow<String?>(null)
    /** Something went wrong getting scores (shown quietly on the page). */
    val problem: StateFlow<String?> = _problem.asStateFlow()
    internal val _updatedAt = MutableStateFlow(0L)
    val updatedAt: StateFlow<Long> = _updatedAt.asStateFlow()

    internal val viewers = MutableStateFlow(0)
    internal val foreground = MutableStateFlow(true)
    internal val kick = MutableStateFlow(0)
    @Volatile internal var started = false
    /** The saved games are read (see [start]); channel searching waits for it. */
    internal val cacheLoaded = MutableStateFlow(false)

    /** Starts the background updates (once). Called by the app as it starts. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.collect { playing ->
                kick.value++
                if (!playing && matchMissed) matchKick.value++
            }
        }
        scope.launch {
            // Reading the saved scores is a lot of work at start-up: low priority, so the screen
            // and the video come first.
            val t0 = System.currentTimeMillis()
            // The Sports page's own leagues (yours and your region's) first, at normal speed: the
            // background threads are busy with the guide at start-up, and reading everything there
            // took over 20 seconds before the page had anything to show.
            val first = runCatching {
                val f = SportsFollows.fromJson(prefs.sportsMineJson.first())
                val st = SportsSettings.fromJson(prefs.sportsSettingsJson.first())
                    .copy(showInSidebar = prefs.sportsShowInSidebarNow())
                SportsCatalog.leagues.filter { it.espnPath != null && (isMine(it, f) || SportsCatalog.shown(it, st)) }.map { it.id }.toSet()
            }.getOrDefault(emptySet())
            withContext(Dispatchers.IO) { runCatching { leagueData.update { it + readSavedScores(first) } } }
            withContext(Dispatchers.IO) {
                runCatching {
                    val mine = SportsFollows.fromJson(prefs.sportsMineJson.first())
                    val saved = readSavedAhead(mine)
                    // Anything fetched meanwhile is newer than the saved copy.
                    if (saved.isNotEmpty()) aheadData.update { saved + it }
                    readSavedMine(mine)
                }
            }
            val tFirst = System.currentTimeMillis()
            scope.launch(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { loadSavedTv() }
            // The other leagues' saved scores (well over a hundred files) are read when something
            // needs them (the Sports page, a Home Sports row, a followed game) or a few minutes after
            // Home is drawn, not at start-up: that read took the processor and memory Home needed.
            awaitOtherLeaguesWanted()
            withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { runCatching { loadCache(skip = first) } }
            cacheLoaded.value = true
            LiveTvLoadReport.add(
                "Sports: saved scores read in ${(System.currentTimeMillis() - t0) / 1000.0} s (${leagueData.value.size} leagues; " +
                    "${first.size} of the page's own in ${(tFirst - t0) / 1000.0} s)"
            )
            awaitFirstRound()
            runCatching { updateLoop() }.onFailure { Log.w(TAG, "Sports updates stopped", it) }
        }
        scope.launch { matchLoop() }
    }

    internal val otherLeaguesWanted = MutableStateFlow(false)

    /** The page shows every league (anything but My Sports), not only what you follow. */
    @Volatile internal var viewAll = false

    @Volatile internal var forceAll = false
    @Volatile internal var forceExtras = false

    // ------------------------------------------------------------------ which leagues

    /**
     * Leagues shown on the Sports page by default (your region), plus any league you follow a
     * team or the whole league in, or have chosen to show from the Leagues dialog. This is a
     * display scope, not a fetch one: every built-in league with live data is fetched for
     * everyone (see [allEspnLeagues], [updateOnce]) so browsing to a league outside this list
     * still works, just without the "your region" head start on the Hub's default view.
     */
    fun activeLeagues(s: SportsSettings = settings.value, f: SportsFollows = follows.value): List<League> {
        val mine = followedLeagueIds(f)
        return SportsCatalog.ordered(s).filter { SportsCatalog.shown(it, s) || it.id in mine }
    }

    /**
     * How old nuvio-data's list of ready-made score files may get before it's asked for again.
     * Every minute while someone is looking at scores (the Sports page or a game, a followed
     * team's game on, pinned scores, a game with an alert or reminder on now); otherwise every
     * 5 minutes. With nobody looking, the leagues that use it are only checked every 45 minutes
     * or more anyway, so asking every minute only cost requests (most TVs just play a channel).
     */
    @Volatile internal var indexMaxAge = MINUTE

    internal var lastFailLine: String? = null

    /** When a league's games were last looked at (they may not have changed, so weren't replaced). */
    internal val checkedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** When each league last had all its days read (see [SportsFetchPlan]). */
    internal val fullAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** A short fingerprint of the last answer per league: the same answer isn't read or saved again. */
    internal val lastAnswer = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Leagues still saved the old way: saved again in the short form at their next check. */
    internal val resave = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Checked and unchanged: the saved copy counts as this fresh (see loadCache). */
    internal fun touch(file: File) { sportsCatching { if (file.exists()) file.setLastModified(System.currentTimeMillis()) } }

    /**
     * Boxes that give the app 256 MB or less (Android 7 boxes such as the Formuler Z8): one
     * league at a time, and leagues you don't follow or look at less often. Fetching and reading
     * several leagues at once filled their memory and the app froze.
     */
    internal val smallMemory: Boolean by lazy {
        val max = Runtime.getRuntime().maxMemory()
        max in 1 until Long.MAX_VALUE && max <= 300L * 1024 * 1024
    }

    @Volatile internal var skipNotedAt = 0L

    /** What a ready-made file gave: new [games], or null games when it's the same file as last time. */
    internal class Compact(val games: List<SportsEvent>?, val hash: String?)

    /**
     * The fingerprint of the ready-made file each league's games last came from ("d|<id>" for
     * yesterday to tomorrow, "w|<id>" for the week ahead). Saved, so after a restart a league
     * that hasn't changed isn't downloaded again.
     */
    internal val compactSeen = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile internal var compactDirty = false

    @Volatile internal var pastWanted = 0L

    @Volatile internal var tsdbIndexAt = 0L

    /** Leagues whose feed wouldn't take a range of days (asked one day at a time from then on). */
    private val dayByDay: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    internal var playersIndex: List<SportsPlayers.Entry>? = null

    /** The games, for telling a new or removed game from details moving (see [matchLoop]). */
    internal data class GamesKey(val count: Int, val games: Long, val details: Long)
    internal val matchKick = MutableStateFlow(0)
    /** What asked for the next search (shown in the start-up report). */
    @Volatile internal var kickReason: String? = null
    @Volatile internal var lastMatchAt = 0L
    /** A round was put off (app in the background, Live TV updating): run it at the next chance. */
    @Volatile internal var matchMissed = false

    @Volatile internal var pickPending = false
    /** The pending search is for a playlist turned off, not a channel pick (only the report's wording differs). */
    @Volatile internal var playlistOffPending = false

    private var lastSummary: String? = null

    internal suspend fun runMatch(quickOnly: Boolean = false) = withContext(if (pageOnly()) Dispatchers.Default else com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
        matchingCheckpoint()
        val live = prefs.settings.first()
        val user = prefs.userState.first()
        val channels: List<LiveChannel> = matchChannels(live, user)
        if (channels.isEmpty()) return@withContext
        _matching.value = true
        try {
            val now = System.currentTimeMillis()
            val shift = live.epgOffsetMinutes * MINUTE
            val saved = settings.value
            // Your picks on channels the provider has since renamed: on the renamed channel.
            val s = SportsPickedChannels.resolve(saved, channelStore.displayChannels.value)
            // My Sports also shows saved cards that plainEvents replaced with a guide card.
            // They need the same channel search and saved choices, within the existing horizon.
            val requested = synchronized(gameSearches) {
                gameSearches.entries.removeAll { it.value.expiresAt < now }
                gameSearches.toMap()
            }
            val matchingEvents = matchingInputEvents(now, s, requested.keys)
            val f = follows.value
            val exclusions = SportsGuideTitleExclusions(f.excludedGuideTitles)
            // Sports ESPN doesn't cover, from the guide: yesterday to tomorrow, every one of
            // them, not just your region's (this is a local guide search, not an API call, so
            // there's no traffic reason to leave any of them out) — plus names you follow.
            val guideLeagues = SportsCatalog.all.filter { it.guideOnly }
            val keys = channels.associateBy { it.key }
            // Put channels found from names, listed networks and the user's picks on game cards
            // before the much larger guide scan, which can take minutes on a busy day. Channel
            // names (event channels like "SMU @ Notre Dame") are looked for in every game, since
            // that's quick and such channels rarely have guide listings; networks only for games
            // on now or starting within 3 hours (that step reads the guide a little). Added to
            // what's already shown; the full round's results replace them when it finishes.
            if (matchingEvents.isNotEmpty()) {
                val quickAt = System.currentTimeMillis()
                sportsCatching {
                    matcher.match(SportsMatcher.Input(
                        events = matchingEvents, channels = channels, quality = user.channelQuality,
                        shiftMs = shift, settings = s, now = now, readGuide = false,
                        networksUntil = now + 3 * HOUR, exclusions = exclusions,
                        channelSort = SportsChannelSort.from(live), byKey = keys
                    ))
                }.onSuccess { quick ->
                    if (quick.matches.isNotEmpty()) {
                        addMatches(quick.matches, s)
                        rebuildLiveScores()
                    }
                    LiveTvLoadReport.add("Sports quick channels: ${quick.matches.size} games in ${System.currentTimeMillis() - quickAt} ms")
                }.onFailure { Log.w(TAG, "Sports quick matching failed", it) }
            }
            if (quickOnly) return@withContext
            // Let a live score round already in progress finish before spending minutes
            // searching the guide. This avoids immediately repeating the guide scan for
            // the newly arrived games while the quick results remain visible.
            if (_loading.value) {
                withTimeoutOrNull(10_000) { _loading.first { !it } }
                delay(500)
            }
            matcher.configureTable(matchingEvents, guideLeagues, f.words, now, gentle = !pageOnly())
            // All three days from one read of the guide (none at all when it hasn't changed).
            val listings = sportsCatching {
                matcher.guideListingsDays((-1..1).map { dayStart(it) to dayStart(it + 1) }, guideLeagues, f.words, keys, shift, now)
            }.getOrNull()
            matchingCheckpoint()
            publishGuide(listings)
            val result = matcher.match(
                SportsMatcher.Input(
                    events = matchingInputEvents(now, s, requested.keys),
                    channels = channels,
                    quality = user.channelQuality,
                    shiftMs = shift,
                    settings = s,
                    now = now,
                    gentle = !pageOnly(), requestedGames = requested.keys,
                    exclusions = exclusions,
                    channelSort = SportsChannelSort.from(live), byKey = keys
                ),
                onUrgent = { early ->
                    matchingCheckpoint()
                    // Games on now: the guide's channels as soon as their half-hours are read,
                    // added to what's already shown (the quick matches), before the rest of the day.
                    addMatches(early, s)
                    rebuildLiveScores()
                }
            )
            matchingCheckpoint()
            synchronized(gameSearches) {
                val updatedDuringRound = gameSearches.filter { (id, version) -> requested[id] != version }.keys
                val found = keepPicksMadeMeanwhile(result.matches, saved)
                _matches.update { previous ->
                    if (updatedDuringRound.isEmpty()) found
                    else (found - updatedDuringRound) + previous.filterKeys { it in updatedDuringRound }
                }
                // Once the schedule drops a game, normal rounds can forget its manual request.
                if (requested.isNotEmpty()) {
                    val scheduled = (events.value.asSequence() + known.value.asSequence()).map { it.id }.toHashSet()
                    gameSearches.keys.removeAll { it !in scheduled && it !in updatedDuringRound }
                }
            }
            if (result.summary != lastSummary) {
                lastSummary = result.summary
                LiveTvLoadReport.add(result.summary)
            }
            rebuildLiveScores()
        } finally {
            _matching.value = false
        }
    }

    internal val teamCache = HashMap<String, List<TeamInfo>>()

    /** A league's teams (for Pick Your Teams): saved for a week, then fetched again. */
    // ------------------------------------------------------------------ tables

    private val _standings = MutableStateFlow<Map<String, Standings>>(emptyMap())
    /** League tables looked at (or needed for My Sports' row headers), by league id. */
    val standings: StateFlow<Map<String, Standings>> = _standings.asStateFlow()
    /** Leagues without a table (a cup, golf…): when we found out, so they aren't asked again for a while. */
    internal val noTable = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val tableLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    /**
     * [leagueId]'s table: from memory when it's under an hour old ([force]: fetched again),
     * otherwise from ESPN or the nuvio-data file, with recent form and places moved since the
     * last round. Null when the league has no table (or it can't be had right now).
     */
    suspend fun standings(leagueId: String, force: Boolean = false): Standings? = withContext(Dispatchers.IO) {
        val league = SportsCatalog.league(leagueId) ?: return@withContext null
        val lock = tableLocks.getOrPut(leagueId) { kotlinx.coroutines.sync.Mutex() }
        lock.lock()
        try {
            val now = System.currentTimeMillis()
            _standings.value[leagueId]?.let { if (!force && now - it.fetchedAt < HOUR) return@withContext it }
            if (!mayHaveTable(league)) return@withContext null
            val file = File(dir, "table_${safe(leagueId)}.json")
            val raw = runCatching {
                if (leagueId.startsWith("tsdb/")) feeds.footballLeagueRaw(leagueId.removePrefix("tsdb/"))
                else feeds.standingsRaw(Standings.espnUrl(league) ?: return@withContext null)
            }.getOrElse { e ->
                Log.w(TAG, "Table for $leagueId failed: ${describe(e)}")
                // No connection: the last copy (it says how old it is on the page).
                val old = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
                val at = old?.substringBefore('\n')?.toLongOrNull() ?: return@withContext _standings.value[leagueId]
                return@withContext (parseTable(league, old!!.substringAfter('\n'), at) ?: _standings.value[leagueId])
                    ?.also { st -> _standings.update { it + (leagueId to st) } }
            }
            var table = parseTable(league, raw, now)
            if (table == null) {
                noTable[leagueId] = now
                return@withContext null
            }
            runCatching { file.writeText("$now\n$raw") }
            // Form (the last five as squares): ESPN's tables don't have it, so it comes from the last
            // six weeks' results (one request).
            if (table.kind != StandingsKind.RACING && table.source == "ESPN") {
                val recent = known.value.filter { it.leagueId == leagueId }
                val past = runCatching {
                    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
                    SportsFeeds.parseScoreboard(league, feeds.scoreboardRaw(league, fmt.format(now - 42 * DAY), fmt.format(now)))
                }.getOrDefault(emptyList())
                table = Standings.withForm(table, Standings.formFrom((past + recent).distinctBy { it.espnId ?: it.id }, leagueId))
            }
            // Team colours for the rows: the league's team list (kept for a week), else games we know.
            if (table.kind != StandingsKind.RACING) {
                val listed = if (league.espnPath != null) runCatching { leagueTeams(league) }.getOrDefault(emptyList()).associateBy { it.id } else emptyMap()
                val fam = SportsCatalog.teamFamily(leagueId)
                val seen = HashMap<String, TeamInfo>()
                if (listed.size < table.groups.sumOf { it.rows.size }) known.value.forEach { ev ->
                    ev.sides.forEach { sd -> if (sd.team.color != null && SportsCatalog.teamFamily(sd.team.leagueId) == fam) seen.putIfAbsent(sd.team.id, sd.team) }
                }
                table = table.copy(groups = table.groups.map { g ->
                    g.copy(rows = g.rows.map { r ->
                        val t = listed[r.id]?.takeIf { it.color != null || it.altColor != null } ?: seen[r.id]
                        if (t == null) r else r.copy(color = t.color, altColor = t.altColor, logo = r.logo ?: t.logo)
                    })
                })
            }
            // Places moved since the last round (remembered on this TV).
            val mem = File(dir, "table_moves_${safe(leagueId)}.json")
            val (moved, save) = Standings.withChanges(table, runCatching { mem.takeIf { it.exists() }?.readText() }.getOrNull())
            runCatching { mem.writeText(save) }
            _standings.update { it + (leagueId to moved) }
            moved
        } finally {
            lock.unlock()
        }
    }

    /** A game's summary as last asked: when, the score then, its scoring plays and the rest. */
    internal class GameSummary(
        val at: Long, val sig: String, val plays: List<ScoringPlay>, val extras: GameExtras,
        /** The game's videos in ESPN's summary (highlights, big plays). */
        val videos: List<SportsVideos.Video> = emptyList()
    )
    // The 50 games last opened; older ones are asked again if opened later.
    internal val summaryCache = object : LinkedHashMap<String, GameSummary>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GameSummary>?) = size > SUMMARY_CACHE_SIZE
    }

    /** A summary being fetched right now: the game page asks for its plays and its extras at once, and both share one request. */
    internal val summaryInFlight = HashMap<String, kotlinx.coroutines.Deferred<GameSummary?>>()

    /**
     * Score Delay: what a live game's details look like while they're held back. [shown] is what
     * may be shown now (null until the details are as old as the delay), [waiting] the newest
     * details (only to know which tabs the game has, never shown) and [readyInMs] how long until
     * something can be shown.
     */
    class HeldExtras(val shown: GameExtras?, val waiting: GameExtras?, val readyInMs: Long)

    /** Score Delay: a live game's extras by when they arrived, oldest first. */
    internal val delayedExtras = object : LinkedHashMap<String, ArrayDeque<Pair<Long, GameExtras>>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ArrayDeque<Pair<Long, GameExtras>>>?) = size > 12
    }

    // ------------------------------------------------------------------ your choices

    fun updateSettings(transform: (SportsSettings) -> SportsSettings) {
        scope.launch {
            // The change starts from what this profile sees (its own Sports on/off included);
            // saving keeps the shared settings' on/off as the first profile's (see
            // LiveTvPreferences.editSportsSettings).
            val flag = prefs.sportsShowInSidebarNow()
            prefs.editSportsSettings { raw -> transform(SportsSettings.fromJson(raw).copy(showInSidebar = flag)).toJson() }
        }
    }

    /** A league's own button on the Sports top bar (and its row under My Teams): on or off. */
    fun togglePin(leagueId: String) = updateFollows { f ->
        if (leagueId in f.pins) f.copy(pins = f.pins - leagueId, unpinned = f.unpinned + leagueId)
        else f.copy(pins = f.pins + leagueId, unpinned = f.unpinned - leagueId, setUp = true)
    }

    /** Whether [ev]'s reminder switches by itself: its own choice, else the setting. */
    fun switchesFor(ev: SportsEvent): Boolean =
        follows.value.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.value.autoSwitch

    fun dayStart(offset: Int): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, offset)
    }.timeInMillis

    companion object {
        internal const val TAG = "Sports"
        /** A game card must keep the highlight this long before its replays are looked for. */
        internal const val WARM_DELAY_MS = 600L
        /** Replays found this recently aren't asked for again when the game is opened. */
        internal const val VOD_FRESH_MS = 10 * 60_000L
        /** Add-on streams of a live game watched outside its page: looked for again after this. */
        internal const val LIVE_LOOK_MS = 3 * 60_000L
        /** Official videos found: asked again after half an hour (more get added for a few hours). */
        internal const val VIDEO_FRESH_MS = 30 * 60_000L
        /** None found yet: asked again after five minutes. */
        internal const val VIDEO_EMPTY_FRESH_MS = 5 * 60_000L
        /** Racing series with a drivers' table on ESPN. */
        internal val RACING_TABLES = setOf("racing/f1", "racing/nascar-premier", "racing/nascar-secondary", "racing/nascar-truck", "racing/irl")
        /** Club competitions with a table of their own (the league phase), shown with your team's league. */
        internal val EUROPEAN_TABLES = setOf("soccer/uefa.champions", "soccer/uefa.europa", "soccer/uefa.europa.conf")
        internal const val MINUTE = 60_000L
        internal const val HOUR = 60 * MINUTE
        private const val SUMMARY_CACHE_SIZE = 50
        /** Sports' first scores round: this long after Home is drawn… */
        /** The other leagues' saved scores: this long after Home is drawn… */
        internal const val OTHER_LEAGUES_AFTER_HOME = 180_000L
        /** …or this long after the app started, when Home never shows. */
        internal const val OTHER_LEAGUES_FALLBACK = 240_000L
        internal const val FIRST_ROUND_AFTER_HOME = 35_000L
        /** …or this long after the app started, when Home never shows. */
        internal const val FIRST_ROUND_FALLBACK = 55_000L
        /** The safety-net round: this long after the last one. */
        internal const val SAFETY_ROUND = 4 * HOUR
        /** Full channel searches (they read the whole guide) at most this often, except a channel pick. */
        internal const val MIN_FULL_MATCH_GAP = 10 * MINUTE
        /** Quick matches (names and networks only) for games' details moving, at most this often. */
        internal const val QUICK_MATCH_GAP = 2 * MINUTE
        internal const val DAY = 24 * HOUR
        /** A single game's score alerts are dropped this long after it started. */
        internal const val ALERT_GAME_KEEP = 12 * HOUR
        /** The page's days run from this many days back to [DAYS_AHEAD] ahead. */
        const val DAYS_AHEAD = 7
        /** How far back followed leagues keep results (for leagues that play every few weeks). */
        const val LEAGUE_BACK_DAYS = 45
        /** Event leagues (races, fight cards, tournaments) keep this many months of results. */
        const val SEASON_MONTHS = 12
        internal const val SEASON_KEY = "s|"
        const val DAYS_BACK = 7
        /** Between saved answers when a league was asked one day at a time. */
        internal const val RAW_SEP = "\n\u0001\n"
    }
}

/** A team you follow just scored, or its game finished ([final]) (shown for a few seconds wherever you are). */
data class SportsAlert(val event: SportsEvent, val team: TeamInfo, val league: League, val final: Boolean = false, val id: Long = System.nanoTime())

/** Sports data the rest of the app shows: scores on Live TV's info bar, scoring alerts. */
/** A "maybe" channel match good enough to show its game's score when nothing else could be on it. */
internal const val LIKELY_SCORE = 52

object SportsLive {
    val byChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key -> the live game on it (with or without a score), for the card on the info panel. */
    val cardByChannel = MutableStateFlow<Map<String, SportsEvent>>(emptyMap())
    /** Channel key to the game picked to watch on it (set by [SportsLaunch.pickGame]). */
    val picked = MutableStateFlow<Pair<String, String>?>(null)
    /** The alert on screen now; others wait their turn (several games can score or finish in one update). */
    val alerts = MutableStateFlow<SportsAlert?>(null)
    /** The game being watched full screen: no Scoring Alerts for it (you're already seeing it). */
    val watching = MutableStateFlow<String?>(null)
    private val waiting = ArrayDeque<SportsAlert>()
    /** True for an alert that mustn't show (the game being watched; LauncherWatchedGameAlerts sets it). */
    @Volatile var hidden: (SportsAlert) -> Boolean = { false }
    fun alert(a: SportsAlert) {
        if (a.event.id == watching.value || hidden(a)) return
        synchronized(waiting) {
            if (alerts.value == null) alerts.value = a else if (waiting.size < 8) waiting.addLast(a)
        }
    }
    /** [a] has been on screen long enough: the next one, if any. */
    fun done(a: SportsAlert) = synchronized(waiting) {
        if (alerts.value == a) alerts.value = waiting.removeFirstOrNull()
    }

    /** Games pinned to the corner (event ids, oldest first). Kept in memory only: a new start clears them. */
    val pins = MutableStateFlow<List<String>>(emptyList())
    /** The full-screen player sets this while its panel, channel list or a menu covers the corner. */
    val pinsHidden = MutableStateFlow(false)
    const val MAX_PINS = 3

    /** Pins or unpins the game; true = it's pinned now. A fourth pin replaces the oldest. */
    fun togglePin(id: String): Boolean {
        val cur = pins.value
        return if (id in cur) {
            pins.value = cur - id
            false
        } else {
            pins.value = (cur + id).takeLast(MAX_PINS)
            true
        }
    }
}
