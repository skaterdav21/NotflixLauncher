package com.nuvio.tv.livetv.calendar

import android.content.Context
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.EpgDatabase
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.record.LiveTvRecordingScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale

/**
 * The Calendar: when the next episodes of your shows come out (shows whose bell you rang, shows
 * in your Library and shows you're watching), and when movies on your lists come out to watch at
 * home. Also feeds Home (new-episode cards and the Upcoming row), the show pages, and finds the
 * episodes in your Live TV guide so they can be watched live or recorded.
 */
@Singleton
class CalendarRepository @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val prefs: LiveTvPreferences,
    internal val library: LibraryRepository,
    internal val progress: WatchProgressRepository,
    internal val liveRepo: LiveTvRepository,
    internal val guideDb: EpgDatabase,
    internal val scheduler: LiveTvRecordingScheduler,
    internal val sports: com.nuvio.tv.livetv.sports.SportsRepository,
    internal val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    internal val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    /** Nuvio's own Calendar: the shows it follows for you, and the episode dates your add-ons give. */
    internal val nuvioCalendar: com.nuvio.tv.core.calendar.CalendarRepository
) {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val sources = CalendarSources(context)

    private fun text(@StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)
    internal val mutex = Mutex()

    val follows: StateFlow<List<CalendarFollow>> = prefs.calendarFollows
        .map { raw -> CalendarFollow.decode(raw) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val hiddenShows: StateFlow<List<CalendarHidden>> = prefs.calendarHiddenShows
        .map { CalendarHidden.decode(it) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val settings: StateFlow<LiveTvSettings> = prefs.settings
        .stateIn(scope, SharingStarted.Eagerly, LiveTvSettings())

    /** Live TV plans made on the Calendar (record / remind when it's in the guide, every new episode). */
    val plans: StateFlow<List<CalendarPlan>> = prefs.calendarPlans
        .map { CalendarPlan.decode(it) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Live TV's "Remind me"s (the Calendar sets them too). */
    val reminders: StateFlow<List<com.nuvio.tv.livetv.model.Reminder>> = prefs.userState
        .map { it.reminders }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    internal val _state = MutableStateFlow(CalendarState())
    val state: StateFlow<CalendarState> = _state.asStateFlow()

    /**
     * Your shows (watch history, Library, bells) have episodes on the Calendar: the Calendar
     * shows up in the side menu by itself.
     */
    val hasShows: StateFlow<Boolean> = _state.map { st -> st.entries.any { it.kind == CalendarKind.EPISODE } }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** Shows on the Calendar without a bell (followed for you), as of the last look. */
    internal val autoShows = MutableStateFlow<List<CalendarFollowing>>(emptyList())

    /**
     * The Following tab: shows whose bell you rang first, then the ones followed for you (what you're
     * watching, your Library, your lists).
     */
    val following: StateFlow<List<CalendarFollowing>> = kotlinx.coroutines.flow.combine(follows, autoShows) { bells, auto ->
        val autoById = auto.associateBy { it.follow.id }
        val rung = bells.distinctBy { it.id }.map { f ->
            CalendarFollowing(f, setOf(CalendarReason.BELL) + (autoById[f.id] ?: f.imdbId?.let { autoById[it] })?.reasons.orEmpty())
        }
        val rungIds = bells.flatMap { listOfNotNull(it.id, it.imdbId) }.toSet()
        rung + auto.filter { it.follow.id !in rungIds && (it.follow.imdbId == null || it.follow.imdbId !in rungIds) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    internal val _airing = MutableStateFlow<AiringToday>(AiringToday())
    val airing: StateFlow<AiringToday> = _airing.asStateFlow()

    @Volatile internal var started = false
    // Recording/reminder plans need fresh episode dates even while a movie is playing.
    // Guide matching and applyPlans also keep their own, unpaused workers below.
    private val buildHeld = kotlinx.coroutines.flow.combine(BackgroundWork.onDemandPlaying, plans) { playing, activePlans ->
        playing && activePlans.isEmpty()
    }.stateIn(scope, SharingStarted.Eagerly, BackgroundWork.onDemandPlaying.value && plans.value.isEmpty())
    internal val buildWork: CalendarBuildWork = CalendarBuildWork(scope, buildHeld) { fetch, force -> build(fetch, force) }

    /** The Calendar is switched off (Settings → Sidebar): no look-ups, nothing on Home. */
    val isOff: Boolean get() = SideMenuPages.CALENDAR in SideMenuPages.hidden(settings.value.sideMenuHidden)

    /** A show or movie on the Calendar, and why. */
    internal data class Candidate(
        val id: String,
        val type: String,
        val name: String,
        val poster: String?,
        val background: String?,
        val imdb: String?,
        val tmdb: Int?,
        val addonBaseUrl: String?,
        val reasons: MutableSet<CalendarReason>,
        val year: Int?,
        /** When you last watched it (for which shows come first). */
        val lastWatched: Long = 0L,
        /** Every id this show came in under (e.g. "tt…" and "tmdb:…"), for what you've watched. */
        val ids: MutableSet<String> = mutableSetOf(id)
    )

    /** What you've watched of [c], under any of its ids. */
    internal fun seenOf(c: Candidate, seen: Map<String, Seen>): Seen? {
        val all = (c.ids + listOfNotNull(c.id, c.imdb)).mapNotNull { seen[it] }
        if (all.size <= 1) return all.firstOrNull()
        val furthest = all.mapNotNull { it.furthest }.maxWithOrNull { a, b -> compare(a, b) }
        return Seen(furthest, all.flatMap { it.watched }.toSet())
    }

    /** Episodes you've seen of each show: the furthest one, and every one marked watched. */
    internal data class Seen(val furthest: Pair<Int, Int>?, val watched: Set<Pair<Int, Int>>)

    internal class CalendarBuildDeferred : Exception()

    /** Shows, movies and Live TV airings (the games are put in on top, as Sports updates). */
    @Volatile internal var baseEntries: List<CalendarEntry> = emptyList()

    /** [base] with the games of the teams you follow in Sports, in date order. */
    @Volatile internal var lastGamesFingerprint: Int? = null

    internal val tvmIdMemo = HashMap<String, Int?>()

    data class AiringToday(
        val day: LocalDate? = null,
        val entries: List<CalendarEntry> = emptyList(),
        val loading: Boolean = false,
        val problem: String? = null
    )

    internal val guideWork = CalendarGuideWork(
        scope,
        onFailure = { error -> LiveTvLoadReport.add("Calendar: guide refresh failed (${error.javaClass.simpleName})") }
    ) { matchGuideNow() }

    /** The channel picked for a network ("Always use the channel I pick for FX"): network -> channel key. */
    val channelPicks: StateFlow<Map<String, String>> = prefs.calendarChannelPicks
        .map { raw ->
            runCatching {
                val o = org.json.JSONObject(raw.ifBlank { "{}" })
                o.keys().asSequence().associateWith { o.optString(it) }
            }.getOrDefault(emptyMap())
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    @Volatile internal var sharedNames: Pair<List<com.nuvio.tv.livetv.model.LiveChannel>, Set<String>>? = null

    /** A channel you told the Calendar to use: for a network ("Comedy Central"), or for one show. */
    data class SavedChannel(val pickKey: String, val label: String, val forShow: Boolean, val channel: String)

    internal fun CalendarEntry.withGuideTime(): CalendarEntry {
        if (kind != CalendarKind.EPISODE || streaming) return this
        val listed = sourceAirMs ?: return this
        val plain = noGuideAirMs ?: listed
        val shown = bestHit(this)?.startMs ?: plain
        if (shown == airMs && listedAirMs == listed && plainAirMs == plain) return this
        return copy(
            airMs = shown,
            listedAirMs = listed,
            plainAirMs = plain,
            day = Instant.ofEpochMilli(shown).atZone(ZoneId.systemDefault()).toLocalDate()
        )
    }

    /** Recordings made (a finished one gets ▶ on the Calendar). */
    val recordings: StateFlow<List<com.nuvio.tv.livetv.record.LiveTvRecording>> get() = recorder.recordings

    internal val planLock = Mutex()

    /** What a show in the guide is: a TV show to follow, or a movie whose airing goes on the Calendar. */
    data class LiveTitle(val kind: String, val followId: String?, val name: String, val imdb: String?, val poster: String?)

    internal val liveMemo = java.util.concurrent.ConcurrentHashMap<String, Pair<LiveTitle?, Long>>()

    internal val infoMemo = HashMap<String, Pair<Long, CalendarShowInfo?>>()

    companion object {
        internal const val MAX_SHOWS = 400
        internal const val MAX_MOVIES = 200

        fun isSeries(type: String) = type.equals("series", true) || type.equals("tv", true) || type.equals("show", true) ||
            type.equals("anime", true)

        /** A show known only by its TVmaze id (no IMDb id): "tvmaze:123". It has no show page. */
        fun tvmazeKey(id: Int): String = "tvmaze:$id"

        fun tvmazeOf(id: String): Int? = if (id.startsWith("tvmaze:")) id.removePrefix("tvmaze:").toIntOrNull() else null

        /** A "name" that is really an id ("tmdb:259909", "tt1234567") or blank: not something to show. */
        fun idLike(name: String?, id: String? = null): Boolean {
            val n = name?.trim().orEmpty()
            return n.isEmpty() || n == id || n.startsWith("tmdb:") || n.startsWith("tvmaze:") || Regex("tt\\d+").matches(n)
        }

        fun tmdbOf(id: String): Int? = if (id.startsWith("tmdb:")) id.removePrefix("tmdb:").substringBefore(':').toIntOrNull() else null

        fun yearOf(s: String?): Int? = s?.let { Regex("(19|20)\\d{2}").find(it)?.value?.toIntOrNull() }

        fun compare(a: Pair<Int, Int>, b: Pair<Int, Int>): Int = if (a.first != b.first) a.first.compareTo(b.first) else a.second.compareTo(b.second)

        /** Further than the next episode after [furthest] (the next season's first counts as next). */
        fun isAhead(pos: Pair<Int, Int>, furthest: Pair<Int, Int>): Boolean {
            if (compare(pos, furthest) <= 0) return false
            if (pos.first == furthest.first && pos.second == furthest.second + 1) return false
            if (pos.first == furthest.first + 1 && pos.second == 1) return false
            return true
        }

        /** A show's name as the guide would have it ("American Horror Story: Delicate" -> "americanhorrorstory"). */
        fun guideName(title: String): String {
            val clean = com.nuvio.tv.livetv.ui.titleMarks(title).title
            return LiveTvRepository.normalize(clean.substringBefore(": ").replace(Regex("\\s*\\((19|20)\\d{2}\\)\\s*$"), ""))
        }

        /**
         * The guide's title is this show: the same name once the extras guides add are taken off
         * (episode numbers, years, "New", "HD", "Premiere", a subtitle after ": " or " - ").
         */
        fun sameShow(guideTitle: String, showTitle: String): Boolean {
            fun clean(t: String): String {
                var x = com.nuvio.tv.livetv.ui.titleMarks(t).title
                x = x.replace(Regex("(?i)\\bS\\d{1,2}\\s*[ .-]?\\s*E\\d{1,3}\\b.*$"), "")
                    .replace(Regex("(?i)\\b\\d{1,2}x\\d{1,3}\\b.*$"), "")
                    .replace(Regex("\\s*[(\\[]((19|20)\\d{2}|new|hd|fhd|uhd|4k|live|premiere|finale|us|uk|ca|au|nz|ie)[)\\]]", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("(?i)^(new|premiere|season premiere|series premiere|new episode)\\s*[:\\-|]\\s*"), "")
                    .replace(Regex("(?i)\\s*[-|]\\s*(new|hd|premiere|new episode|season finale|series finale)\\s*$"), "")
                x = x.substringBefore(": ").substringBefore(" - ").substringBefore(" | ")
                return LiveTvRepository.normalize(x).removePrefix("the")
            }
            val want = clean(showTitle)
            if (want.length < 2) return false
            return clean(guideTitle) == want
        }

        /** "S28E05", "28.4.", "28x5" in the guide's episode field: "s28e5" (or "x:<words>" for a title). */
        fun epKey(episode: String?): String? {
            val e = episode?.trim().orEmpty()
            if (e.isEmpty()) return null
            Regex("(?i)S(\\d{1,3})\\s*[ .-]?\\s*E(\\d{1,4})").find(e)?.let { return "s${it.groupValues[1].toInt()}e${it.groupValues[2].toInt()}" }
            Regex("^\\s*(\\d{1,3})\\s*\\.\\s*(\\d{1,4})").find(e)?.let { return "s${it.groupValues[1].toInt() + 1}e${it.groupValues[2].toInt() + 1}" }
            Regex("\\b(\\d{1,2})x(\\d{1,3})\\b").find(e)?.let { return "s${it.groupValues[1].toInt()}e${it.groupValues[2].toInt()}" }
            val words = LiveTvRepository.normalize(e)
            return if (words.isEmpty()) null else "x:$words"
        }

        /** The words to look for in the guide (the name before any subtitle). */
        fun searchWord(title: String): String = title.substringBefore(": ").replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()

        @Suppress("unused")
        /**
         * An add-on's release value: its day here, and its time when it gives a real one (a bare
         * date, or midnight UTC, which add-ons use for "that day", is the day alone).
         */
        fun nuvioRelease(raw: String, zone: ZoneId): Pair<LocalDate, Long?>? {
            val v = raw.trim()
            if (v.length == 10) return runCatching { LocalDate.parse(v) to null }.getOrNull()
            val instant = runCatching { Instant.parse(v) }.getOrNull()
                ?: com.nuvio.tv.core.util.parseEpisodeReleaseInstant(v, zone)
                ?: return null
            val utc = instant.atZone(java.time.ZoneOffset.UTC)
            if (utc.hour == 0 && utc.minute == 0 && utc.second == 0) return utc.toLocalDate() to null
            return instant.atZone(zone).toLocalDate() to instant.toEpochMilli()
        }

        fun dayOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}
