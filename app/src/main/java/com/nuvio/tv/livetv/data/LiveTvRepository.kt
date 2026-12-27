package com.nuvio.tv.livetv.data

import com.nuvio.tv.R
import com.nuvio.tv.livetv.record.LiveTvNotice
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import android.content.Context
import android.util.Log
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgChannelEntry
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.EpgSourceChannels
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.PlaylistGroupOrder
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.vpn.android.VpnHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlin.coroutines.resume
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update

data class LiveTvStatus(
    val loading: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val loadedOnce: Boolean = false,
    /** Busy, but nothing worth announcing (reading the saved channels at start-up). */
    val quiet: Boolean = false,
    /** A routine update (scheduled check, start-up): no "working on it" pill; failures still get their own. */
    val silent: Boolean = false
)

@Singleton
class LiveTvRepository @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val prefs: LiveTvPreferences,
    internal val guideDb: EpgDatabase,
    internal val stalker: com.nuvio.tv.livetv.stalker.StalkerGateway
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Declared before anything that starts work on [scope] (a playlist update reads them).
    /** Server time zone lookups in progress, per playlist (shared, so a second replay doesn't ask again). */
    internal val zoneLookups = HashMap<String, kotlinx.coroutines.Deferred<String?>>()

    /** Playlist id -> when its server time zone lookup last failed (asked again after [ZONE_RETRY_MS]). */
    internal val zoneFailedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Playlist id -> when its time zone was last found (this session), for the background re-check. */
    internal val zoneCheckedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    internal val mutex = Mutex()

    private val playlistClient = ForkHttp.builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        // A provider that trickles data forever would otherwise hold up every other update
        // (deleting a playlist, turning one off) until the app is restarted.
        .callTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .dns(ForkDns.provider)
        .apply { ForgivingTls.trustManager?.let { tm -> ForgivingTls.socketFactory?.let { sslSocketFactory(it, tm) } } }
        .build()

    internal val http = VpnHttpClient.wrapForRefresh(playlistClient, XtreamHostRouting.interceptor)

    /** Guide files: a busy provider can take minutes to start sending one (playlists keep 90 s). */
    private val guideHttp by lazy {
        VpnHttpClient.wrapForRefresh(playlistClient.newBuilder().readTimeout(4, TimeUnit.MINUTES).build(), XtreamHostRouting.interceptor)
    }

    internal val baseDir = File(context.filesDir, "livetv")
    internal val playlistDir = File(baseDir, "playlists")
    internal val epgDir = File(baseDir, "epg")

    internal val _channels = MutableStateFlow<List<LiveChannel>>(emptyList())

    /** The playlists' channels, plus the viewer's list channels (see [com.nuvio.tv.livetv.lists.ListChannels]). */
    val channels: StateFlow<List<LiveChannel>> = kotlinx.coroutines.flow.combine(
        _channels, com.nuvio.tv.livetv.lists.ListChannels.liveChannelsFlow
    ) { playlist, lists -> if (lists.isEmpty()) playlist else playlist + lists }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())


    /** Provider names for guide filters, grouping and backups. Matching and guide downloads use all channels. */
    internal val guideChannels = channels.forLiveTv(prefs.playlists)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    /** Programs keyed by [LiveChannel.key], sorted by start. Offset is not applied here. */
    internal val _programs = MutableStateFlow<Map<String, List<EpgProgram>>>(emptyMap())
    // The viewer's list channels carry their own schedule (see ListChannels.programmesFlow).
    val programs: StateFlow<Map<String, List<EpgProgram>>> =
        combine(_programs, com.nuvio.tv.livetv.lists.ListChannels.programmesFlow) { guide, lists -> if (lists.isEmpty()) guide else guide + lists }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    internal val storedGuideMode = MutableStateFlow(false)
    /** Guide/archive/remap writes, excluding now/next and viewport-cache publication. */
    internal val guideContentChanges = programs.guideContentChanges(
        guideDb.writeEvents.storedGuideRevisions(storedGuideMode, BackgroundWork.guideBuilding) {
            runCatching { guideDb.revision() }.getOrElse { guideDb.changes }
        }.flowOn(Dispatchers.IO)
    )

    /** Channel key -> the guide channel picked automatically (shown in Assign EPG). */
    internal val _autoMatches = MutableStateFlow<Map<String, EpgAssignment>>(emptyMap())
    val autoMatches: StateFlow<Map<String, EpgAssignment>> = _autoMatches.asStateFlow()

    /**
     * Copy spots (see ChannelPlacement) that have a guide picked for that spot alone.
     * Their listings are stored under the spot's own tag; every other spot reads the
     * original channel's listings.
     */
    @Volatile internal var placementGuideKeys: Set<String> = emptySet()

    /** Every loaded EPG source with its channel list (for "Change EPG"). */
    internal val _epgSources = MutableStateFlow<List<EpgSourceChannels>>(emptyList())
    val epgSources: StateFlow<List<EpgSourceChannels>> = _epgSources.asStateFlow()

    internal val _status = MutableStateFlow(LiveTvStatus())
    val status: StateFlow<LiveTvStatus> = _status.asStateFlow()

    private var initialized = false
    /** The start-up update check has run (later checks may start). */
    @Volatile private var firstCheckDone = false

    /** Loads cached data immediately, then refreshes anything older than the configured interval. */
    @Synchronized
    fun ensureLoaded(updateCheckDelayMs: Long = 0L) {
        if (initialized) return
        initialized = true
        scope.launch {
            // The guides' channel lists used to be saved in a file of their own; they're in the
            // stored guide now.
            withContext(Dispatchers.IO) { runCatching { File(baseDir, "epg_channel_lists.bin").delete() } }
            // Saved channels and guide first: reading them only uses the device's storage.
            loadFromCache()
            // Copy spots with a guide of their own, kept up to date for listing lookups.
            scope.launch {
                prefs.userState.collect { user ->
                    placementGuideKeys = user.epgOverrides.keys.filterTo(HashSet()) { ChannelPlacement.isPlacement(it) }
                }
            }
            // Copies made before they had tags of their own get them now (once; safe to re-run).
            runCatching {
                val n = prefs.convertCopiesToPlacements(_channels.value)
                if (n > 0) LIVE_REPORT.add("Copied channels: $n spot(s) given tags of their own, so hiding or deleting the original no longer takes the copy with it")
            }.onFailure { Log.w(TAG, "Converting copied channels failed", it) }
            // Settings left behind by playlists deleted before this was done on delete (or deleted
            // on another TV and synced here). Not with no playlists at all: a fresh install or a
            // restore still on its way.
            runCatching {
                val ids = prefs.currentPlaylists().mapTo(HashSet()) { it.id }
                if (ids.isNotEmpty()) {
                    val n = prefs.forgetDeletedPlaylists(ids)
                    if (n > 0) LIVE_REPORT.add("Took out $n saved settings for channels and groups of deleted playlists")
                }
            }.onFailure { Log.w(TAG, "Clean-up of deleted playlists failed", it) }
            // The servers channels play from get the player's automatic DNS retry.
            scope.launch { channels.collect { ForkDns.addProviderHosts(it) } }
            // A playlist running out within a week: say so (once per app start).
            runCatching {
                val names = prefs.currentPlaylists().associate { it.id to it.name }
                prefs.playlistAccounts.first().forEach { (id, a) -> names[id]?.let { warnIfExpiring(id, it, a) } }
            }
            // Groups hidden or shown since the guide was stored (and from now on).
            watchHidden()
            // Space left empty in the guide database by earlier versions or updates.
            scheduleCompact()
            // Checking for playlist / guide updates uses the network and a lot of processing,
            // so when this starts with the app it waits a little, out of Nuvio's way.
            if (updateCheckDelayMs > 0 && _channels.value.isNotEmpty()) delay(updateCheckDelayMs)
            // A failed first check must not stop the checks below (the app can run for weeks as Home).
            runCatching { refreshStale() }.onFailure { Log.w(TAG, "Start-up update check failed", it) }
            firstCheckDone = true
            // The box waking from standby: check straight away (the timer doesn't run while it sleeps).
            registerWakeCheck()
            // Then keep checking while the app stays open. TV boxes keep the app running for
            // days (Home only sends it to the background), and the check used to happen only
            // when the app started: the guide ran out after a day or two and never refreshed
            // until the box restarted or someone pressed Update now.
            while (true) {
                delay(STALE_CHECK_MS)
                com.nuvio.tv.core.launcher.LauncherInFront.await() // Checks on return instead
                runCatching { refreshStale() }.onFailure { Log.w(TAG, "Update check failed", it) }
            }
        }
    }

    private var wakeReceiver: android.content.BroadcastReceiver? = null

    /** Screen on (the box woke from standby): the same check as opening Live TV. */
    private fun registerWakeCheck() {
        if (wakeReceiver != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: android.content.Intent?) {
                refreshIfStale()
            }
        }
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                context, receiver,
                android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            wakeReceiver = receiver
        }.onFailure { Log.w(TAG, "Couldn't watch for the screen waking", it) }
    }

    /** Opening Live TV: update anything past its update time (the playlist or guide interval). */
    fun refreshIfStale() {
        // Not before the start-up check (the saved channels may not be read yet).
        if (!firstCheckDone) return
        if (mutex.isLocked) return // an update is already running
        // Just checked (the start-up check, or Live TV opened a moment ago): nothing can be due yet.
        if (System.currentTimeMillis() - lastAutoCheckAt < RECHECK_GAP_MS) return
        scope.launch { runCatching { refreshStale() } }
    }

    fun refreshAll(force: Boolean = true) {
        scope.launch { refreshInternal(forcePlaylists = force, forceEpg = force, forceGuideRead = false) }
    }

    /** After a restore from Google Drive: rebuild from the new sources, downloading what's missing. */
    /** After another TV's setup was applied: [changedPlaylists] get downloaded again straight away. */
    fun reloadAfterSync(changedPlaylists: Set<String> = emptySet()) {
        scope.launch {
            // Brought in from the other TV in the background: no bubble while this TV already has
            // channels to show (a new TV restoring its setup still shows what it's doing).
            refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = changedPlaylists, quiet = _channels.value.isNotEmpty(), rebuildChannels = true)
        }
    }

    fun refreshEpgOnly() {
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = true) }
    }

    // Automatic updates run at low priority, so the screen and video stay smooth meanwhile.
    internal suspend fun refreshStale() = withContext(BackgroundWork.quietUpdate) { refreshInternal(forcePlaylists = false, forceEpg = false) }

    // ---------------------------------------------------------------- sources CRUD

    private suspend fun loadFromCache() {
        if (_epgLogos.value.isEmpty()) _epgLogos.value = withContext(Dispatchers.IO) { readEpgLogos() }
        mutex.withLock { rebuildLocked(waitForMovie = true) }
    }

    // ---------------------------------------------------------------- logos from the guide

    private val epgLogosFile get() = File(baseDir, "epg_logos.json")

    /**
     * The soft-launch file of the profile in use (see [LiveTvSoftLaunch]), or null while it isn't known yet which profile
     * that is (a snapshot of another profile's list is never shown).
     */
    internal fun softLaunchFile(): File? = runCatching {
        val pm = dagger.hilt.android.EntryPointAccessors
            .fromApplication(context, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java).profileManager()
        if (!pm.activeProfileReady.value) null else File(baseDir, "soft_launch_p${pm.activeProfileId.value}.json")
    }.getOrNull()
    internal val _epgLogos = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Channel key -> the logo its matched guide channel has (playlists can prefer these). */
    val epgLogos: StateFlow<Map<String, String>> = _epgLogos.asStateFlow()

    private fun readEpgLogos(): Map<String, String> = runCatching {
        val f = epgLogosFile
        if (!f.exists()) return@runCatching emptyMap<String, String>()
        val o = org.json.JSONObject(f.readText())
        val out = HashMap<String, String>(o.length())
        o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { out[k] = it } }
        out
    }.getOrDefault(emptyMap())

    // ---- The guides' channel lists (Assign EPG and the logo picker), only while one of them is open.
    /** A picker that shows the lists is open: only then are they kept in memory. */
    @Volatile internal var listsWanted = false

    /** Stops reading a guide once its channel list has been read (the programmes aren't needed). */
    private class ChannelListRead(val channels: Map<String, XmltvChannel>) : RuntimeException()

    /** Short label shown under each guide channel in the picker, e.g. "github.com". */
    private fun guideLabel(t: EpgTarget): String =
        runCatching { java.net.URI(t.url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: t.name

    /** Just a guide file's channel list (the short part at the top of the file), for a guide not stored yet. */
    private fun readChannelList(t: EpgTarget): List<EpgChannelEntry> {
        val channels: Map<String, XmltvChannel> = try {
            openMaybeGzip(epgFile(t.fileId)).use { input ->
                XmltvParser.parse(input, 0L, 0L) { xc -> throw ChannelListRead(LinkedHashMap(xc)) }
            }
            emptyMap()
        } catch (e: ChannelListRead) {
            e.channels
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the channel list of ${t.name}", e)
            emptyMap()
        }
        return channels.values.map { EpgChannelEntry(it.id, it.displayNames, it.icon) }
    }

    /**
     * The guides' channel lists, as the last guide update left them: from the stored guide (each
     * file's own list), or for a guide not stored yet, read from the top of its file. Marked with
     * the guide channels already feeding a playlist channel (matched or assigned).
     */
    internal suspend fun sourceListsFromDb(targets: List<EpgTarget>): List<EpgSourceChannels> {
        // Hand-picked guides of channels that are shown, as a guide update counts them.
        val hidden = prefs.currentHiddenEverywhere()
        val shown = _channels.value.filter { !hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
        val overrides = prefs.userState.first().epgOverrides.filterKeys { it in shown }
        val used = HashMap<String, MutableSet<String>>()
        (_autoMatches.value.values + overrides.values).forEach { used.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
        val lists = ArrayList<EpgSourceChannels>()
        var fromFiles = 0
        for (t in targets) {
            if (!epgFile(t.fileId).exists()) continue
            val stored = runCatching { guideDb.sourceChannels(t.fileId) }.getOrNull().orEmpty()
            val entries = if (stored.isNotEmpty() || runCatching { guideDb.sourceState(t.fileId) }.getOrNull() != null) {
                stored.map { (id, names, icon) -> EpgChannelEntry(id, names, icon) }
            } else {
                fromFiles++
                readChannelList(t)
            }
            lists += EpgSourceChannels(t.fileId, t.name, guideLabel(t), entries.sortedBy { it.displayName.lowercase() }, used[t.fileId].orEmpty(), guideUsers[t.fileId])
        }
        if (fromFiles > 0) LIVE_REPORT.add("Assign EPG lists: $fromFiles guide(s) not stored yet, their channel lists read from the files")
        return lists
    }

    private val _epgListsLoading = MutableStateFlow(false)
    /** Assign EPG's channel lists are being read (see [ensureSourceLists]). */
    val epgListsLoading: StateFlow<Boolean> = _epgListsLoading.asStateFlow()

    /**
     * Assign EPG or the logo picker opened: the guides' channel lists, from the stored guide.
     * Kept in memory until [releaseSourceLists] (both pickers closed).
     */
    fun ensureSourceLists() {
        listsWanted = true
        if (_epgSources.value.isNotEmpty() || _epgListsLoading.value) return
        _epgListsLoading.value = true
        scope.launch(Dispatchers.IO) {
            try {
                val lists = sourceListsFromDb(collectEpgTargets())
                // Only if still wanted, and nothing filled them in the meantime (a guide update wins).
                if (listsWanted && _epgSources.value.isEmpty()) _epgSources.value = lists
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't get the guides' channel lists", e)
            } finally {
                _epgListsLoading.value = false
            }
        }
    }

    /** Both pickers closed: the lists aren't kept in memory (they're read again next time, in a moment). */
    fun releaseSourceLists() {
        listsWanted = false
        _epgSources.value = emptyList()
    }

    internal fun saveEpgLogos(map: Map<String, String>) {
        runCatching {
            val o = org.json.JSONObject()
            map.forEach { (k, v) -> o.put(k, v) }
            baseDir.mkdirs()
            epgLogosFile.writeText(o.toString())
        }
    }

    internal suspend fun rebuild() {
        manualQueued.value = true
        refreshQueue.submit(GuideRefreshRequest(download = false, rebuildChannels = true, quiet = true))
    }

    /** "Hide stray entries" switched: the channel list is made again from the downloaded playlists. */
    fun rebuildChannelList() {
        scope.launch { rebuild() }
    }

    internal val refreshQueue = GuideRefreshQueue(scope) { initial, drain ->
        mutex.withLock {
            var request = drain()?.let(initial::merge) ?: initial
            var forceMatch = false
            var forceRead = false
            var automatic = request.automatic
            var quiet = request.quiet || automatic
            val t0 = System.currentTimeMillis()
            LIVE_REPORT.add(if (automatic) "Update check started" else "Update started")
            runCatching { sweepStrayTempFiles() }.onFailure { Log.w(TAG, "Temp file sweep failed", it) }
            try {
                do {
                    automatic = automatic && request.automatic
                    quiet = quiet && (request.quiet || request.automatic)
                    if (!automatic) manualQueued.value = false
                    routineRun = quiet
                    forceMatch = forceMatch || request.forceEpg
                    forceRead = forceRead || request.forceGuideRead
                    // The queue owns its coroutine; explicitly retain automatic work's low
                    // priority marker instead of inheriting the submitting caller's context.
                    withContext(if (automatic) BackgroundWork.quietUpdate else Dispatchers.IO) {
                        if (request.rebuildChannels) rebuildLocked(matchGuide = false)
                        routineRun = quiet
                        if (request.download) refreshBody(request.forcePlaylists, request.forceEpg, request.forceIds, automatic)
                    }
                    val next = drain() ?: break
                    LIVE_REPORT.add("Update: queued changes included before matching the guide")
                    request = next
                } while (true)
                withContext(if (automatic) BackgroundWork.quietUpdate else Dispatchers.IO) {
                    finishGuideRefresh(forceMatch, forceRead, automatic)
                }
            } finally {
                routineRun = false
                if (automatic) lastAutoCheckAt = System.currentTimeMillis()
                LIVE_REPORT.add("Update finished in ${(System.currentTimeMillis() - t0) / 1000} s")
            }
            runCatching { sweepLeftoverFiles() }.onFailure { Log.w(TAG, "Leftover file sweep failed", it) }
        }
    }

    /** When the last automatic check finished (see [refreshIfStale]). */
    @Volatile private var lastAutoCheckAt = 0L

    /** Manual work wakes an automatic check waiting for playback to finish. */
    internal val manualQueued = MutableStateFlow(false)

    internal val savedChannelsFile get() = File(baseDir, "channels_cache3.bin")

    /** Channels from the saved list kept for [buildChannels], with each playlist's fingerprint part. */
    internal class Reusable(val channels: List<LiveChannel>, val segments: Map<String, String>)
    @Volatile internal var reusable: Reusable? = null

    /** Each playlist's part of the fingerprint the current channel list was read with. */
    @Volatile internal var builtSegments: Map<String, String> = emptyMap()

    /** Startup playback may use the published channels before the guide, but only if the
     * playlist has already been read from its current inputs. */
    internal suspend fun startupChannelIsCurrent(channel: LiveChannel): Boolean = withContext(Dispatchers.IO) {
        val source = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId && it.liveEnabled }
            ?: return@withContext false
        builtSegments[source.id] == playlistSegment(source) && _channels.value.any { it === channel }
    }

    /** Assign EPG needs the full guide-channel lists, which the saved guide skips. */
    @Volatile internal var epgDetailsPending = false

    // ---------------------------------------------------------------- hidden channels

    /** The channels the stored guide left out (hidden in every profile), as last stored. */
    internal val skippedFile get() = File(baseDir, "guide_skipped.txt")
    @Volatile internal var guideSkipped: Set<String>? = null

    internal var hiddenWatch: kotlinx.coroutines.Job? = null

    private var compactJob: kotlinx.coroutines.Job? = null

    /** Gives the guide database's empty space back, a little after a big change, out of the way. */
    internal fun scheduleCompact() {
        compactJob?.cancel()
        compactJob = scope.launch {
            delay(30_000)
            BackgroundWork.awaitIdle()
            mutex.withLock { withContext(Dispatchers.IO) { guideDb.compact() } }
        }
    }

    internal val savedGuideFile get() = File(baseDir, "guide_cache.bin")

    // ---------------------------------------------------------------- guide database

    /** Now/next is a pair of rows, not proof that a contiguous time window was read. */
    internal val noBaseWindow = GuideRangeCache.Window(Long.MAX_VALUE, Long.MIN_VALUE)
    @Volatile internal var guideInDb = false
    /** The stored guide turned out to have no listings around now: match the guides again. */
    @Volatile internal var storedGuideEmpty = false

    /** The stored guide is missing listings for many channels that were matched (it ran out for them). */
    @Volatile internal var guideHoles = false
    @Volatile internal var holeRefreshTried = false
    internal val rangeMutex = Mutex()
    internal val windowedGuide = com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
    internal val guideNowNext = GuideNowNext(windowedGuide)

    // An intentionally partial display projection is independent of the guide's
    // persisted fingerprint, matching state and public content generation.
    internal val partialGuide = MutableStateFlow(false)
    internal val guideIsPartial = partialGuide.asStateFlow()
    internal fun needsAllPairs() = !windowedGuide &&
        PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE

    /**
     * Goes up each time the guide baseline is replaced (a guide
     * update, a rebuild after changing Guide Days Ahead…). The guide screen then asks for its
     * group's days ahead again: before, they were only asked for when you changed group, so
     * after an update the guide ran out "tomorrow" whatever Guide Days Ahead was set to.
     */
    internal val _guideGeneration = MutableStateFlow(0)
    val guideGeneration: StateFlow<Int> = _guideGeneration.asStateFlow()
    @Volatile internal var mappedGuideCache: Pair<Long, Set<String>>? = null

    /** The shown channels' keys that have a guide; kept until the channels or the guide change. */
    @Volatile internal var liveGuideKeysCache: Triple<List<LiveChannel>, Set<String>, Set<String>>? = null

    // This is optional browsing prefetch; the full guide always remains in SQLite.
    private val smallMemoryBox = PerformanceMode.smallBox || com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
    internal val guidePrefetchLimit = if (smallMemoryBox) 128 else MAX_FULL_RANGE_CHANNELS
    internal val guideRangeCache = if (smallMemoryBox) {
        GuideRangeCache(maxChannels = 64, maxPrograms = 6_000)
    } else {
        GuideRangeCache(maxChannels = MAX_FULL_RANGE_CHANNELS, maxPrograms = 80_000)
    }
    internal var browseRangeJob: kotlinx.coroutines.Job? = null
    internal data class GuideViewport(val keys: Set<String>, val window: GuideRangeCache.Window?)
    @Volatile internal var guideViewport = GuideViewport(emptySet(), null)

    // Read only the rows on screen from the replacement database before retiring the
    // old generation. No old programme or coverage can leak into the new generation.
    internal class VisibleGuide(
        val viewport: GuideViewport, val profile: Int, val revision: Long,
        val rows: Map<String, List<EpgProgram>>,
    )

    internal fun showingGuide() = PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE &&
        !PlaybackMemory.compact.value && !BackgroundWork.onDemandPlaying.value

    internal fun readVisibleGuide(): VisibleGuide? {
        val viewport = guideViewport
        val window = viewport.window ?: return null
        if (viewport.keys.isEmpty() || !showingGuide()) return null
        val profile = prefs.activeProfileId.value
        val revision = guideDb.changes
        return try {
            val rows = guideDb.range(window.from, window.to, light = true, channels = viewport.keys)
            VisibleGuide(viewport, profile, revision, rows)
        } catch (failure: Exception) {
            Log.w(TAG, "Couldn't read visible guide rows", failure)
            null // Leave coverage unknown so the screen retries on the generation change.
        }
    }

    /** Called under rangeMutex. The user may have moved, left the Guide or changed profiles during the read. */
    internal fun replaceGuideBase(base: Map<String, List<EpgProgram>>, visible: VisibleGuide?) {
        val current = visible?.takeIf { showingGuide() && it.profile == prefs.activeProfileId.value &&
            it.revision == guideDb.changes && it.viewport == guideViewport }
        if (current == null) {
            _programs.value = base
            return
        }
        val window = checkNotNull(current.viewport.window)
        guideRangeCache.record(current.viewport.keys, window.from, window.to)
        publishGuideBase(base, current.rows)
    }
    internal val scheduleWindow = GuideWindowLease()
    internal var scheduleReadJob: kotlinx.coroutines.Job? = null
    internal val catchupWindow = GuideWindowLease()
    internal var catchupReadJob: kotlinx.coroutines.Job? = null
    @Volatile internal var catchupLoadedRequest = -1L
    @Volatile internal var catchupLoadedGeneration = -1
    @Volatile internal var catchupLoadedRevision = -1L

    /**
     * Opening Live TV reads only current/next programme models; schedules stay in SQLite.
     */
    /** What [preReadGuide] read ahead: the stored fingerprint, and the priority channels' listings. */
    internal class GuidePreRead(val fingerprint: String?, val at: Long, val keys: List<String>,
        val revision: Long, val window: Map<String, List<EpgProgram>>)

    /** Channels to fill in first: the group you were last looking at, and your Favorites. */
    internal val priorityFile get() = File(baseDir, "guide_priority.txt")

    /** Bumped each time a different guide goes on screen, so a slower read of the one before is dropped. */
    internal val guideShowing = java.util.concurrent.atomic.AtomicInteger()

    /** Programs in memory may be the short form (no descriptions): see [programDetails]. */
    @Volatile var lightPrograms = false
        internal set

    /** A calendar recording can have just the title and times, including with an in-memory guide. */
    internal suspend fun recordingProgramDetails(channelKey: String, startMs: Long): EpgProgram? =
        if (guideInDb) programDetails(channelKey, startMs) else withContext(Dispatchers.Default) {
            _programs.value[guideKeyFor(channelKey)]?.firstOrNull { it.startMs == startMs }
        }

    /**
     * Replenishes due now/next pairs, and loads [fromMs]..[toMs] for supplied visible channels.
     * Browse windows remain bounded; no time span is retained for all channels.
     */
    /** A big read is running: further requests wait for it instead of starting another. */
    internal val rangeBusy = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile internal var pendingRange: Pair<Long, Long>? = null

    internal val fullRangeJob = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>()
    /** Channels whose listings are loaded for the whole guide (as many days ahead as set). */
    internal val fullRangeChannels = java.util.Collections.synchronizedSet(HashSet<String>())

    init {
        com.nuvio.tv.livetv.model.SpecialGroupTitles.init(context)
        XtreamHostRouting.initialize(context)
        scope.launch { prefs.playlists.collect { XtreamHostRouting.update(prefs.currentPlaylists()) } }
        // Drop extra hours off screen, preserving any active schedule and catch-up windows.
        scope.launch { MemoryPressure.events.collect { releaseOffScreenGuide() } }
        scope.launch { PlaybackMemory.compact.collect { if (it) releasePlaybackGuide() } }
        if (!windowedGuide) scope.launch {
            kotlinx.coroutines.flow.combine(partialGuide, PlaybackMemory.destination, guideGeneration) { partial, destination, generation ->
                generation.takeIf { partial && destination == PlaybackMemory.Destination.GUIDE }
            }.collectLatest { generation ->
                if (generation == null) return@collectLatest
                // Let the actual screen submit its fresh selection and time window first.
                delay(750)
                val at = guideClock()
                ensureRange(at - 3 * HOUR, at + 12 * HOUR)
            }
        }
    }

    internal val needsHomeGuide = kotlinx.coroutines.flow.combine(
        partialGuide, PlaybackMemory.destination, guideGeneration
    ) { partial, destination, generation ->
        generation.takeIf { partial && destination == PlaybackMemory.Destination.HOME }
    }

    /**
     * The English filter needs to decide visibility even for dedicated event stations
     * outside the viewport. Read only those candidates and discard each batch immediately.
     */
    internal suspend fun hiddenEventChannels(
        candidates: Sequence<String>, hidden: (String, List<EpgProgram>) -> Boolean
    ): Set<String>? = withContext(BackgroundWork.reads) {
        if (!guideInDb || BackgroundWork.onDemandPlaying.value) return@withContext null
        val token = guideShowing.get()
        val profile = prefs.activeProfileId.value
        val revision = guideDb.changes
        val at = guideClock()
        val result = HashSet<String>()
        for (batch in candidates.chunked(128)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token != guideShowing.get() || revision != guideDb.changes) return@withContext null
            val rows = browsingNowNext(at, guideKeysFor(batch), generation = token) ?: return@withContext null
            for (key in batch) if (hidden(key, rows[guideKeyFor(key)].orEmpty())) result.add(key)
        }
        result.takeIf { profile == prefs.activeProfileId.value && token == guideShowing.get() && revision == guideDb.changes }
    }


    // Grid, custom-group copies and Past shows share one in-flight read. Only successful
    // responses cover a window. Throttle empty answers without locking out the whole session.
    internal val archiveFetched = java.util.Collections.synchronizedMap(HashMap<String, Job>())
    internal data class ArchiveCoverage(val profile: Int, val generation: Int, val hours: Int, val until: Long)
    internal val archiveCoverage = java.util.concurrent.ConcurrentHashMap<String, ArchiveCoverage>()
    internal val archivePermits = kotlinx.coroutines.sync.Semaphore(3)
    @Volatile internal var archivePausedUntil = 0L
    /**
     * Space between catch-up lookups. 0 for providers that never refuse; each "too many
     * requests" doubles it (2 s to 1 minute), and every answer that comes back halves it again.
     */
    @Volatile internal var archiveSpacingMs = 0L
    @Volatile internal var apiFillReported = false

    /** Only ask about the selected catch-up channel, and only when the stored guide runs out. */
    internal suspend fun fillGuideHistory(channel: LiveChannel, from: Long, before: Long) {
        if (channel.catchup == null || from >= before) return
        val key = ChannelPlacement.baseKeyOf(channel.key)
        if (archiveFetched[key]?.isCompleted == false || guideKeyFor(channel.key) != key) return
        val generation = guideShowing.get()
        val profile = prefs.activeProfileId.value
        if (listingsBetween(key, from, before).isNotEmpty()) return
        if (generation == guideShowing.get() && profile == prefs.activeProfileId.value &&
            guideKeyFor(channel.key) == key) loadXtreamArchive(listOf(channel))
    }

    /** One channel's whole schedule (overlay mode's days, catch-up following into later shows). */
    /** A channel's listings from an hour ago to [days] ahead (series recordings look through these). */
    suspend fun upcomingListings(channelKey: String, days: Int): List<EpgProgram> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (channelKey.startsWith("list:")) return@withContext com.nuvio.tv.livetv.lists.ListChannels.schedule(channelKey).filter { it.stopMs > now - HOUR && it.startMs < now + days * 24 * HOUR }
        val key = guideKeyFor(channelKey)
        if (!guideInDb) return@withContext _programs.value[key].orEmpty()
        runCatching { guideDb.channelRange(key, now - HOUR, now + days * 24 * HOUR) }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: _programs.value[key].orEmpty()
    }

    /** True while a routine update runs (see [refreshLocked], [rebuildLocked]): its progress isn't announced. */
    @Volatile internal var routineRun = false

    /** A context in the app's chosen language, for labels built outside the screens. */
    fun localeContext(): Context = context.withAppLocale()

    /** Notice text in the app's chosen language, for the Live TV view model. */
    fun text(id: Int, vararg args: Any): String = statusText(id, *args)

    internal data class EpgTarget(
        val fileId: String,
        val sourceId: String?,
        val name: String,
        val url: String,
        val userAgent: String,
        /** A playlist's own (built-in) guide: that playlist. */
        val playlistId: String? = null,
        /** How far this guide's listings are moved (its own time shift), in ms. */
        val shiftMs: Long = 0L,
        /** No user agent typed in for it (or its playlist): turned away, it's asked again as a media player. */
        val autoAgent: Boolean = false
    )

    /** Each guide file's time shift (ms), and each playlist's built-in guide shift, as last collected. */
    @Volatile internal var targetShifts: Map<String, Long> = emptyMap()
    @Volatile internal var playlistGuideShifts: Map<String, Long> = emptyMap()

    internal fun List<EpgProgram>.shiftedBy(ms: Long): List<EpgProgram> =
        if (ms == 0L || isEmpty()) this else map { it.copy(startMs = it.startMs + ms, stopMs = it.stopMs + ms) }

    /**
     * Guide file id -> the playlists it's switched on for, for guides that aren't on for every
     * playlist (as last collected). A guide not listed here is used by every playlist.
     */
    @Volatile internal var guideUsers: Map<String, Set<String>> = emptyMap()

    internal val embeddedEpgUrls = HashMap<String, List<String>>()

    /** Playlists that bring a guide of their own (Xtream and Stalker logins, M3U links whose header names one, add-on lists with a guide). */
    fun playlistsWithOwnGuide(playlists: List<PlaylistSource>): Set<String> =
        playlists.filter { it.isXtream || it.isStalker || !embeddedEpgUrls[it.id].isNullOrEmpty() || (it.isAddon && addonGuideFile(it.id).exists()) }.mapTo(HashSet()) { it.id }

    /** Channel key → stream link from an out-of-date saved channel list (see [loadSavedChannels]). */
    private var previousLinks: Map<String, String> = emptyMap()

    private class ChannelEntryFailure(cause: Throwable) : RuntimeException(cause)

    /**
     * Makes one channel list from every playlist that's on (numbers carry on from one playlist
     * to the next). Only playlists that changed are read again: the others' channels are taken
     * from the list already there (or the saved one), so turning a playlist off reads nothing
     * and turning one on reads just that one. [fixedMessage]: shown for the whole read instead
     * of naming each playlist, so adding a playlist doesn't look like the others are loading again.
     */
    internal suspend fun buildChannels(fixedMessage: String? = null) = withContext(BackgroundWork.cpu()) {
        val saved = reusable
        reusable = null
        val oldChannels = _channels.value.takeIf { it.isNotEmpty() } ?: saved?.channels.orEmpty()
        val before = (oldChannels.takeIf { it.isNotEmpty() }?.associate { it.key to it.url } ?: previousLinks)
            .takeIf { it.isNotEmpty() }
        previousLinks = emptyMap()
        // What can be reused: channels by playlist, with the fingerprint part they were read with.
        val (reuseFrom, reuseSegments) = if (_channels.value.isNotEmpty()) _channels.value to builtSegments
        else (saved?.channels.orEmpty()) to (saved?.segments.orEmpty())
        val oldBySource = reuseFrom.groupBy { it.sourceId }
        val playlists = prefs.currentPlaylists().filter { it.liveEnabled }
        val multi = playlists.size > 1
        val out = ArrayList<LiveChannel>()
        val usedKeys = HashSet<String>()
        // In playlist order, like [channelsFingerprint], so the saved list matches it next time.
        val segments = LinkedHashMap<String, String>()
        playlists.forEach { segments[it.id] = playlistSegment(it) }
        var counter = 1
        var read = 0
        val toRead = playlists.count { reuseSegments[it.id] != segments[it.id] || oldBySource[it.id] == null }
        for (pl in playlists) {
            val file = playlistFile(pl.id)
            if (!file.exists()) continue
            if (pl.isStalker) {
                val expectedIdentity = pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) }
                val savedIdentity = runCatching { openMaybeGzip(file).bufferedReader().use { reader ->
                    reader.readLine(); reader.readLine()?.removePrefix("#NUVIO-STALKER-CONFIG:")
                } }.getOrNull()
                if (expectedIdentity == null || savedIdentity != expectedIdentity) continue
            }
            val segment = segments.getValue(pl.id)
            val old = oldBySource[pl.id]
            if (reuseSegments[pl.id] == segment && old != null) {
                // Unchanged: same channels; only numbers (they carry on from the playlists
                // before it) and group ids (prefixed when there's more than one playlist) follow.
                for (c in old) {
                    val number = if (c.autoNumber) counter else c.number
                    counter = maxOf(counter, number) + 1
                    usedKeys += c.key
                    val groupId = if (multi) "${pl.id}::${c.group}" else c.group
                    out += if (number == c.number && groupId == c.groupId) c else c.copy(number = number, groupId = groupId)
                }
                continue
            }
            read++
            if (fixedMessage == null) setStatus(loading = true, message = readingChannelsMessage(pl.name, read, toRead))
            val firstNumber = counter
            val firstChannel = out.size
            val tail = PlaylistChannelTail(out, usedKeys, firstNumber)
            // Classify each link once, before its entry is built. The whole-playlist ratio is
            // known only at EOF; a bit per unmarked channel lets us remove strays afterward.
            var vodLinks = 0
            var liveLinks = 0
            var unmarkedLinks = 0
            var linkKind = PlaylistLinks.Kind.UNMARKED
            val skipVod: ((String) -> Boolean)? = if (pl.isStalker || pl.isAddon) null else { url ->
                linkKind = PlaylistLinks.classify(url)
                (linkKind == PlaylistLinks.Kind.VOD).also { if (it) vodLinks++ }
            }
            // The playlist's own User-Agent: one shared copy for every channel with no headers of its own.
            val playlistAgent = pl.effectiveUserAgent
            val agentOnly = if (playlistAgent.isNotBlank()) mapOf("User-Agent" to playlistAgent) else emptyMap()
            val parsed = runCatching {
                openMaybeGzip(file).reader(Charsets.UTF_8).buffered(64 * 1024).use { reader ->
                    M3uParser.read(reader, skipVod, context.withAppLocale().getString(R.string.iptv_channel_fallback)) { e ->
                        try {
                            if (!pl.isStalker && !pl.isAddon) {
                                if (linkKind == PlaylistLinks.Kind.LIVE) liveLinks++ else {
                                    unmarkedLinks++
                                    tail.unmarkedEntry()
                                }
                            }
                            val portalRef = if (pl.isStalker) decodeStalkerEntry(e.url) ?: return@read else null
                            val groupTitle = if (portalRef != null && e.group?.startsWith("stalker-group:") == true) {
                                runCatching { String(android.util.Base64.decode(e.group.removePrefix("stalker-group:"), android.util.Base64.NO_WRAP), Charsets.UTF_8) }.getOrDefault("Uncategorized")
                            } else e.group?.ifBlank { null } ?: "Uncategorized"
                            val baseKey = if (portalRef != null) "${pl.id}|stalker|${portalRef.providerId.encodeURLParameter()}" else "${pl.id}|${e.tvgId ?: ""}|${e.name}"
                            var key = baseKey
                            var n = 2
                            while (!usedKeys.add(key)) { key = "$baseKey#${n++}" }
                            val number = e.chno ?: counter
                            counter = maxOf(counter, number) + 1
                            val headers = if (playlistAgent.isNotBlank() && "User-Agent" !in e.headers) {
                                if (e.headers.isEmpty()) agentOnly else e.headers + ("User-Agent" to playlistAgent)
                            } else e.headers
                            out += LiveChannel(
                                key = key,
                                sourceId = pl.id,
                                sourceName = pl.name,
                                name = e.name,
                                tvgId = portalRef?.providerId ?: e.tvgId,
                                tvgName = if (portalRef != null) e.name else e.tvgName,
                                logo = e.logo,
                                groupId = if (multi) "${pl.id}::$groupTitle" else groupTitle,
                                // Names stay exactly as the playlist has them (the playlist is shown, if you want
                                // it, with "Group by playlist").
                                group = groupTitle,
                                number = number,
                                url = if (portalRef != null) "stalker:${pl.id}:${portalRef.providerId}" else pl.m3uStreamLink(e.url),
                                headers = headers,
                                catchup = e.catchup,
                                drm = e.drm,
                                tvgShiftMinutes = e.tvgShiftMinutes,
                                autoNumber = e.chno == null,
                                stalkerRef = portalRef,
                                guideLanguage = e.guideLanguage
                            )
                        } catch (failure: Throwable) {
                            // Conversion used to run after parsing, outside its recoverable failure
                            // handler. Keep that distinction instead of swallowing a build failure.
                            throw ChannelEntryFailure(failure)
                        }
                    }
                }
            }
            parsed.exceptionOrNull()?.let { failure ->
                if (failure is ChannelEntryFailure) throw failure.cause!!
                Log.w(TAG, "Parse ${pl.name} failed", failure)
            }
            if (parsed.isFailure) {
                tail.rollback()
                counter = firstNumber
                continue
            }
            embeddedEpgUrls[pl.id] = parsed.getOrThrow()
            val hideStrays = !pl.isStalker && !pl.isAddon && prefs.currentSettings().hideStrayEntries &&
                isMarkedPlaylist(liveLinks + vodLinks, unmarkedLinks)
            if (hideStrays) counter = tail.removeStrays(counter) { EPISODE_NAME.containsMatchIn(it) }
            val strays = tail.removed
            if (strays > 0) LIVE_REPORT.add("${pl.name}: left out $strays stray entr${if (strays == 1) "y" else "ies"} (episode-named, no live/movie/series link)")
            val lineup = xtreamLineupFile(pl)
            if (lineup != null && lineup.exists()) {
                val curated = try {
                    openMaybeGzip(lineup).reader(Charsets.UTF_8).buffered(64 * 1024).use { reader ->
                        XtreamLineup.apply(reader, out.subList(firstChannel, out.size), pl, multi, firstNumber)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    LIVE_REPORT.add(statusText(R.string.iptv_repository_xtream_lineup_failed, pl.name))
                    null
                }
                if (curated != null) {
                    if (curated.channels.isEmpty()) {
                        val message = statusText(R.string.iptv_repository_xtream_lineup_no_matches, pl.name)
                        LIVE_REPORT.add(message)
                        LiveTvNotice.show(message)
                    } else {
                        tail.rollback()
                        out.addAll(curated.channels)
                        for (channel in curated.channels) usedKeys += channel.key
                        counter = curated.nextNumber
                        LIVE_REPORT.add("M3U lineup for \"${pl.name}\": ${curated.channels.size} matched, ${curated.unmatched} unmatched")
                    }
                }
            }
            val channelCount = out.size - firstChannel
            prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(channelCount = channelCount) else it } }
        }
        loadGroupOrder()
        builtSegments = segments
        if (read < playlists.size) LIVE_REPORT.add("Channel list: read $read playlist(s), kept ${playlists.size - read} unchanged")
        // A playlist switched off while the channels were being read: leave its channels out
        // (it was already taken out of the guide, and this would have put it back).
        val stillOn = prefs.currentPlaylists().filter { it.liveEnabled }.mapTo(HashSet()) { it.id }
        val kept = if (out.all { it.sourceId in stillOn }) out else out.filter { it.sourceId in stillOn }
        _channels.value = kept
        carryOverRenamedChannels(before, kept)
        // Copies converted before their playlist was read again get their saved order back too.
        runCatching { prefs.convertCopiesToPlacements(kept) }
    }

    /** A guide was left out because memory was nearly full (its earlier listings stay in use). */
    @Volatile internal var guideSkippedForMemory = false
    internal var skippedGuideRetry: kotlinx.coroutines.Job? = null

    /** The last guide read that was kept back for losing most of its channels: its fingerprint and how many downloads in a row did. */
    /** A guide channel's matches merged from more than one index list (never one of those lists). */
    internal class MergedHits(first: Collection<LiveChannel>) : LinkedHashSet<LiveChannel>(first)

    // Guides repeat the same few titles a million times: each is checked once.
    internal val placeholderCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    internal fun playlistFile(id: String) = File(playlistDir, "$id.m3u")

    // A changed URL must never resolve through the previous URL's cached file or HTTP validators.
    internal fun xtreamLineupFile(source: PlaylistSource): File? = source.lineupM3uUrl
        ?.takeIf { source.isXtream && it.isNotBlank() }
        ?.let { File(playlistDir, "${source.id}-lineup-${sha1(it)}.m3u") }
    /** An Xtream login's group names in the provider's order (see [PlaylistGroupOrder]). */
    internal fun groupOrderFile(id: String) = File(playlistDir, "$id.groups")
    /** Present for an add-on list that brings its own guide (found when the list is read). */
    internal fun addonGuideFile(id: String) = File(playlistDir, "$id.addonguide")

    /** The providers' own group order, for the guide's group list. */
    internal suspend fun loadGroupOrder() {
        PlaylistGroupOrder.ranks = runCatching {
            val playlists = prefs.currentPlaylists().filter { it.liveEnabled }
            val multi = playlists.size > 1
            val ranks = HashMap<String, Int>()
            for (pl in playlists) {
                // Curated groups follow the order of the channels in their M3U.
                if (xtreamLineupFile(pl)?.isFile == true) continue
                val f = groupOrderFile(pl.id)
                if (!f.exists()) continue
                f.readLines().filter { it.isNotBlank() }.forEachIndexed { i, name ->
                    ranks.putIfAbsent(if (multi) "${pl.id}::$name" else name, i)
                }
            }
            ranks
        }.getOrDefault(emptyMap())
    }
    internal fun epgFile(id: String) = File(epgDir, "$id.xml")

    /**
     * Downloads [url] to [target]. Returns false when nothing changed: the server said "not
     * modified" (we send the ETag / Last-Modified from last time), or the new file is identical.
     * Unchanged files skip the re-reading and re-matching that follows a download.
     */
    internal suspend fun download(
        url: String,
        target: File,
        userAgent: String,
        progressLabel: ((Context) -> String)? = null,
        /** Ask for the whole file, not "only if changed" (Update now: a cache that wrongly
         *  answers "not changed" otherwise keeps an old guide forever). */
        full: Boolean = false,
        /** Name for the Start-Up Report line saying what came back (guides only). */
        reportAs: String? = null,
        /** M3U links: refuse (with [NotAPlaylistException]) a reply that is clearly not a
         *  channel list, like a video or web page, or a "forbidden" answer, without saving it. */
        checkPlaylist: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        require(url.isNotBlank()) { "No URL set" }
        target.parentFile?.mkdirs()
        val meta = File(target.parentFile, target.name + ".meta")
        val (etag, lastModified) = if (!full && target.exists() && meta.exists()) {
            meta.readLines().let { it.getOrNull(0).orEmpty() to it.getOrNull(1).orEmpty() }
        } else "" to ""
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { DEFAULT_UA })
            .apply {
                if (etag.isNotBlank()) header("If-None-Match", etag)
                if (lastModified.isNotBlank()) header("If-Modified-Since", lastModified)
            }
            .build()
        (if (reportAs != null) guideHttp else http).newCall(request).execute().use { response ->
            if (response.code == 304 && target.exists()) {
                DownloadContent.touch(target) // checked again after the usual interval
                reportAs?.let { LIVE_REPORT.add("Guide \"$it\": server said not changed since last time; kept the copy we have") }
                return@withContext false
            }
            if (checkPlaylist && (response.code == 403 || response.code == 406)) {
                throw NotAPlaylistException("an error (${httpError(response.code)})")
            }
            if (!response.isSuccessful) throw HttpStatusException(response.code, httpError(response.code))
            val body = response.body ?: error("Empty response")
            val tmp = File(target.parentFile, target.name + ".tmp")
            // With a label: how much has come in so far, so a big download doesn't look frozen.
            val total = body.contentLength().takeIf { it > 0 }
            var downloadedDecoded: String? = null
            // A download cut off part-way (connection lost, storage full) must not leave its
            // half-written file behind: guides are often 50–200 MB. The copy from before stays.
            try {
                body.byteStream().use { raw ->
                    // Saved zipped: guide files (XMLTV) and big playlists shrink to about a tenth,
                    // and plain guides of several hundred MB made the app take up close to 1 GB.
                    // Ones that already arrive zipped (.xml.gz) are kept as they are.
                    val input = BufferedInputStream(raw, 64 * 1024)
                    if (checkPlaylist) notAPlaylist(input)?.let { throw NotAPlaylistException(it) }
                    input.mark(2)
                    val alreadyZipped = input.read() == 0x1f && input.read() == 0x8b
                    input.reset()
                    // Plain responses are already passing through the copy loop: remember
                    // decoded content without unzipping the saved copy again afterward.
                    val decodedDigest = if (alreadyZipped) null else MessageDigest.getInstance("MD5")
                    val fileOut = tmp.outputStream()
                    (if (alreadyZipped) fileOut else fastGzip(fileOut)).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var shownAt = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            decodedDigest?.update(buf, 0, n)
                            read += n
                            if (progressLabel != null) {
                                val now = System.currentTimeMillis()
                                if (now - shownAt > 750) {
                                    shownAt = now
                                    setStatus(loading = true, message = downloadProgressMessage(progressLabel, read, total))
                                }
                            }
                        }
                    }
                    downloadedDecoded = decodedDigest?.let { DownloadContent.fingerprint(it) }
                }
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
            if (tmp.length() == 0L) {
                tmp.delete()
                error("Empty response")
            }
            val comparison = try { DownloadContent.compare(target, tmp, downloadedDecoded) }
            catch (error: Throwable) { tmp.delete(); throw error }
            fun rememberResponse() { runCatching {
                meta.writeText(response.header("ETag").orEmpty() + "\n" + response.header("Last-Modified").orEmpty())
            } }
            val serverDate = response.header("Last-Modified")?.let { " (server's date: $it)" }.orEmpty()
            if (comparison.same) {
                tmp.delete()
                if (comparison.decodedFingerprint != null && DownloadContent.cached(target) == null) {
                    DownloadContent.remember(target, comparison.decodedFingerprint)
                }
                DownloadContent.touch(target)
                rememberResponse()
                reportAs?.let { LIVE_REPORT.add("Guide \"$it\": downloaded ${sizeLabel(target.length())} zipped, same as the copy we had$serverDate") }
                return@withContext false
            }
            reportAs?.let { LIVE_REPORT.add("Guide \"$it\": downloaded, new copy ${sizeLabel(tmp.length())} zipped$serverDate") }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            markChanged(target)
            DownloadContent.remember(target, comparison.decodedFingerprint)
            rememberResponse()
            true
        }
    }

    /** An M3U link answered with something other than channels; [what] says what came back. */
    internal class NotAPlaylistException(val what: String) : Exception(what)

    /** The server answered with an error code (same message as before, the code kept for retries). */
    internal class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    internal class XtreamLoginError(message: String) : Exception(message)

    /** Stream formats the provider allows for the account being loaded (from user_info). */
    @Volatile internal var allowedFormats: Set<String> = emptySet()

    /** Read account metadata without opening a stream or changing the saved playlist. */
    internal suspend fun readPlaylistConnectionUsage(source: PlaylistSource): PlaylistConnectionUsage? {
        val login = source.playlistAccountLogin() ?: return null
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(CONNECTION_USAGE_TIMEOUT_MS) {
                val call = try {
                    val request = Request.Builder().url(login.statusUrl())
                        .header("User-Agent", source.effectiveUserAgent.ifBlank { DEFAULT_UA })
                        .build()
                    http.newCall(request)
                } catch (_: IOException) {
                    return@withTimeoutOrNull null
                } catch (_: IllegalArgumentException) {
                    return@withTimeoutOrNull null
                }
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (continuation.isActive) continuation.resume(null)
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val usage = response.readPlaylistConnectionUsage()
                            if (continuation.isActive) continuation.resume(usage)
                        }
                    })
                }
            }
        }
    }

    private fun Response.readPlaylistConnectionUsage(): PlaylistConnectionUsage? = try {
        use {
            if (!isSuccessful) return@use null
            val body = peekBody(MAX_CONNECTION_USAGE_BYTES + 1)
            if (body.contentLength() > MAX_CONNECTION_USAGE_BYTES) return@use null
            val userInfo = JSONObject(body.string()).optJSONObject("user_info") ?: return@use null
            playlistConnectionUsage(userInfo, System.currentTimeMillis())
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    internal val expiryWarned = java.util.Collections.synchronizedSet(HashSet<String>())

    /** M3U playlists already looked at for movies, series and a login since the app started. */
    internal val linkLoginChecked: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    internal fun openMaybeGzip(file: File, onProgress: ((Long) -> Unit)? = null): InputStream {
        val raw: InputStream = if (onProgress == null) file.inputStream() else ProgressInputStream(file.inputStream(), onProgress)
        val input = BufferedInputStream(raw, 64 * 1024)
        input.mark(2)
        val b1 = input.read()
        val b2 = input.read()
        input.reset()
        val decoded = if (b1 == 0x1f && b2 == 0x8b) BufferedInputStream(GZIPInputStream(input, 64 * 1024)) else input
        return if (file.name.endsWith(".xml") || file.name.endsWith(".m3u")) DownloadContent.observe(file, decoded) else decoded
    }

    /** Counts what's been read from a file, for "Reading guide… 45%". */
    private class ProgressInputStream(inner: InputStream, private val onProgress: (Long) -> Unit) : java.io.FilterInputStream(inner) {
        private var done = 0L
        override fun read(): Int = super.read().also { if (it >= 0) { done++; onProgress(done) } }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { done += it; onProgress(done) } }
        override fun skip(n: Long): Long = super.skip(n).also { done += it }
    }

    companion object {
        private const val CONNECTION_USAGE_TIMEOUT_MS = 4_000L
        private const val MAX_CONNECTION_USAGE_BYTES = 64L * 1024
        internal const val TAG = "LiveTvRepository"
        /** A stored guide smaller than this isn't checked for a collapse (small guides change a lot). */
        internal const val MIN_GUIDE_FOR_COLLAPSE_CHECK = 50
        /** A guide download that keeps losing most channels is taken on this many downloads in a row. */
        internal const val GUIDE_COLLAPSE_ACCEPT_AFTER = 3
        internal const val GUIDE_COLLAPSE_FILE = "guide_collapse_check"
        internal const val HOUR = 60L * 60L * 1000L
        /** A server time zone lookup that failed is tried again after this long. */
        internal const val ZONE_RETRY_MS = 2L * 60L * 1000L
        /** A worked-out time zone (fixed offset) is looked up again after this long, in the background. */
        internal const val ZONE_RECHECK_MS = 12L * 60L * 60L * 1000L
        /** How much of the provider's guide is read to find its time zone. */
        internal const val GUIDE_PROBE_BYTES = 64 * 1024
        /** How often to look for playlists and guides past their update time while the app is open. */
        private const val STALE_CHECK_MS = 30L * 60L * 1000L
        /** Opening Live TV doesn't check again this soon after the last automatic check. */
        private const val RECHECK_GAP_MS = 5L * 60L * 1000L
        /** Extra guide hours read ahead, so the window moves along a few times a day, not constantly. */
        /** The most channels of one group whose listings are loaded for every day ahead. */
        internal const val MAX_FULL_RANGE_CHANNELS = 400
        // 3: reparse saved XMLTV files once to recover language-tagged programme titles.
        internal const val GUIDE_CACHE_VERSION = 4
        /**
         * A guide file that had more days than were kept is read again after this long even when
         * the file itself hasn't changed, so its later days come in (see buildProgramsInner).
         */
        internal const val REUSE_MAX_AGE_MS = 20 * HOUR
        /** Titles guides use when they have no real listing. */
        internal val PLACEHOLDER_TITLES = Regex(
            """(programming|program|programme|no information|no info|no program information|no programme information|""" +
                """to be announced|tba|tbd|n/?a|off air|no data|no epg|not available|information not available|""" +
                """regular programming|scheduled programming|paid programming|coming soon|no program guide available)\.?"""
        )
        /** A movie or episode in an M3U (by its link), not a live channel. */
        /** An Xtream channel, movie or episode link, with the login in it. */
        internal val XTREAM_CHANNEL_LINK = Regex(
            """^(https?://[^\s?#]+?)/(?:live/|movie/|series/)?([^/\s?#]+)/([^/\s?#]+)/\d+(?:\.[A-Za-z0-9]+)?(?:\?.*)?$""",
            RegexOption.IGNORE_CASE
        )

        fun isVodEntry(url: String): Boolean = PlaylistLinks.classify(url) == PlaylistLinks.Kind.VOD

        /** "S01E02", "S1 E2", "S01.E02": named like a series episode, not a channel. */
        private val EPISODE_NAME = Regex("""\bS\d{1,3}\s*[._-]?\s*E\d{1,4}\b""", RegexOption.IGNORE_CASE)

        /**
         * A playlist whose links say what each entry is (/live/, /movie/, /series/): at least 50
         * marked, and no more than 1 in 100 unmarked. Many providers' live links have no marker at
         * all, so the stray check only applies where nearly everything has one.
         */
        internal fun isMarkedPlaylist(marked: Int, unmarked: Int): Boolean =
            marked >= 50 && unmarked * 100 <= marked

        /**
         * A stray entry in a marked playlist: no marker in its link and named like an episode.
         * Providers' exports sometimes tack these on; they showed up as one-item Live TV groups
         * ("EURO Russian" with "RU | Telekanal S02 E02"). A marked live channel is never one.
         */
        internal fun isStrayEntry(e: M3uEntry): Boolean =
            !PlaylistLinks.hasLivePath(e.url) && EPISODE_NAME.containsMatchIn(e.name)

        /** "Programming", "No information", "To Be Announced"… (no real show to show a poster for). */
        fun isPlaceholderTitle(title: String): Boolean = PLACEHOLDER_TITLES.matches(title.trim().lowercase())

        const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        /** Tried for M3U links that don't send channels to [DEFAULT_UA] (see downloadM3u). */
        const val PLAYER_UA = "VLC/3.0.20 LibVLC/3.0.20"
        /** Answers a guide server gives a user agent it doesn't like (see downloadGuide). */
        internal val GUIDE_AGENT_RETRY_CODES = setOf(401, 403, 404, 406, 451, 884)

        private val qualityTokens = Regex("""\b(fhd|uhd|hd|sd|4k|8k|hevc|h265|h264|1080p|720p|backup|raw|\d{2,3}\s?fps)\b""")
        private val prefixToken = Regex("""^[a-z]{2,3}\s*[:|]\s*""")
        private val leadingSymbols = Regex("""^[^\p{L}\p{N}\[(|]+""")
        private val bracketed = Regex("""\[.*?]|\(.*?\)""")

        private val countryEnd = Regex("""(\.(com|co|net|tv))?\.[a-z]{2}$""", RegexOption.IGNORE_CASE)

        /** A guide or tvg-id as a name: "GloboSP.br" -> "globosp". */
        internal fun idName(id: String, matchers: GuideNameMatchers? = null): String =
            normalize(countryEnd.matcher(id.trim(), matchers).replaceAll(""), matchers)

        /**
         * Country codes a guide id or a channel's tag can name, as the area they belong to. Places
         * whose providers often mix each other's channels under one tag share an area (Germany,
         * Austria and Switzerland; the UK and Ireland; the US and Canada; Australia and New
         * Zealand), so only clearly different countries are told apart. Codes that are just as
         * often a language (EN, ES, AR, PT…) aren't here: those never block a match.
         */
        private val COUNTRY_AREA: Map<String, String> = buildMap {
            listOf("de", "at", "ch").forEach { put(it, "dach") }
            listOf("uk", "gb", "ie").forEach { put(it, "ukie") }
            listOf("us", "ca").forEach { put(it, "usca") }
            listOf("au", "nz").forEach { put(it, "aunz") }
            listOf("fr", "it", "nl", "be", "pl", "bg", "ro", "hu", "gr", "tr", "se", "no", "dk", "fi", "cz", "sk",
                "hr", "rs", "si", "ba", "mk", "al", "ua", "lt", "lv", "ee", "in", "pk", "br", "mx", "il", "za")
                .forEach { put(it, it) }
        }
        private val guideCountryRx = Regex("""\.([a-z]{2})(?:@.*)?$""", RegexOption.IGNORE_CASE)
        private val tagCountryRx = Regex("""^\s*[\[(]?([A-Za-z]{2})[\])]?\s*[|:\-]""")

        /** "TV1.bg" -> Bulgaria's area; null when the id names no country (or a language-like code). */
        internal fun guideCountry(id: String, matchers: GuideNameMatchers? = null): String? {
            val match = guideCountryRx.matcher(id.trim(), matchers)
            return if (match.find()) match.group(1)?.lowercase()?.let { COUNTRY_AREA[it] } else null
        }

        /** "AT| TV1 HD" (or a group "AT | Sport") -> Austria's area; null when it doesn't say. */
        internal fun channelCountry(c: LiveChannel): String? =
            channelCountryTag(c.name) ?: channelCountryTag(c.group)

        private fun channelCountryTag(text: String): String? {
            // Fast path for ASCII tags. Android's regex also recognizes Unicode whitespace.
            fun readUnicodeTag() = tagCountryRx.find(text)?.groupValues?.get(1)?.lowercase()?.let { COUNTRY_AREA[it] }
            val spaces = " \t\n\r\u000B\u000C"
            var at = 0
            while (at < text.length && text[at] in spaces) at++
            if (at < text.length && text[at].code >= 128) return readUnicodeTag()
            if (at < text.length && text[at] in "[(") at++
            if (text.length - at < 3) return null
            val start = at
            val first = text[at++]
            val second = text[at++]
            val firstIsLetter = first in 'A'..'Z' || first in 'a'..'z'
            val secondIsLetter = second in 'A'..'Z' || second in 'a'..'z'
            if (!firstIsLetter || !secondIsLetter) return null
            if (at < text.length && text[at] in "])") at++
            while (at < text.length && text[at] in spaces) at++
            if (at < text.length && text[at].code >= 128) return readUnicodeTag()
            return if (at < text.length && text[at] in "|:-") COUNTRY_AREA[text.substring(start, start + 2).lowercase()] else null
        }

        /** [list] without the channels that clearly belong to another country than [area]. */
        internal fun sameCountry(list: Collection<LiveChannel>, area: String?): Collection<LiveChannel> =
            if (area == null) list else list.filter { c -> channelCountry(c).let { it == null || it == area } }

        private fun Regex.matcher(input: String, matchers: GuideNameMatchers?): java.util.regex.Matcher =
            matchers?.match(this, input) ?: toPattern().matcher(input)

        internal fun normalize(name: String, matchers: GuideNameMatchers? = null): String {
            if (name.isEmpty()) return name
            // Common guide names have no prefix punctuation, brackets or stylized characters.
            if (name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' ' }) {
                return qualityTokens.matcher(name.lowercase(), matchers).replaceAll("").replace(" ", "")
            }
            // Fancy letters read as plain ones ("ᴿᴬᵂ ⁶⁰ᶠᵖˢ" is "RAW 60fps", so it's dropped like the
            // plain words are), and emoji or symbols in front ("📺 TV: A&E") don't hide the tag.
            val plain = if (name.all { it.code < 0x80 }) name else com.nuvio.tv.livetv.ui.ChannelNameSort.foldFancy(name)
            var n = plain.lowercase().trim()
            n = leadingSymbols.matcher(n, matchers).replaceAll("")
            n = prefixToken.matcher(n, matchers).replaceAll("")
            n = bracketed.matcher(n, matchers).replaceAll(" ")
            n = qualityTokens.matcher(n, matchers).replaceAll(" ")
            return n.filter { it.isLetterOrDigit() }
        }
    }
}

/** Up to [n] bytes from the start of a stream (InputStream.readNBytes needs Android 13). */
internal fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val buf = ByteArray(n)
    var total = 0
    while (total < n) {
        val r = read(buf, total, n - total)
        if (r < 0) break
        total += r
    }
    return buf.copyOf(total)
}
