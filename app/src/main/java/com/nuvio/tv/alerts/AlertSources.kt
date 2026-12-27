package com.nuvio.tv.alerts

import android.content.Context
import android.text.format.DateFormat
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.calendar.CalendarFollow
import com.nuvio.tv.livetv.calendar.CalendarRepository
import com.nuvio.tv.livetv.calendar.showInfo
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.ondemand.VodDownloads
import com.nuvio.tv.livetv.record.LiveTvRecorder
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFeeds
import com.nuvio.tv.livetv.sports.SportsFetchPlan
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.followedLeagueIds
import com.nuvio.tv.livetv.sports.parseScoreboard
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.youtube.NuTubeAlertFeed
import com.nuvio.tv.youtube.YouTubeAccountScopes
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "PhoneAlerts"
private const val HOUR = 60 * 60_000L

/** How far ahead games are looked for. The next check comes long before then. */
private const val GAMES_AHEAD_MS = 36 * HOUR

/** More new videos than this at once (a first look after days away) are not worth a notification each. */
private const val MAX_VIDEOS = 8

/** Seen video ids kept: several checks' worth, so a video that drops out of the list and returns isn't new again. */
private const val MAX_SEEN = 600

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AlertEntryPoint {
    fun profileManager(): ProfileManager
    fun liveTvPreferences(): LiveTvPreferences
    fun sportsRepository(): SportsRepository
    fun liveTvCalendar(): CalendarRepository
    fun recorder(): LiveTvRecorder
    fun downloads(): VodDownloads
}

/** Reads what notifications are made of: the Calendar's bells, reminders, Sports and nuTube, for the profile in use. */
internal class AlertSources(private val context: Context) {
    val entry: AlertEntryPoint by lazy { EntryPointAccessors.fromApplication(context.applicationContext, AlertEntryPoint::class.java) }
    private val text: Context get() = context.withAppLocale()

    /** The profile in use, once it is known; null when that takes too long. */
    suspend fun profile(): Int? {
        val profiles = entry.profileManager()
        withTimeoutOrNull(10_000) { profiles.activeProfileReady.first { it } } ?: return null
        return profiles.activeProfileId.value
    }

    suspend fun sportsSettings(): SportsSettings = SportsSettings.fromJson(entry.liveTvPreferences().sportsSettingsJson.first())
        .copy(showInSidebar = entry.liveTvPreferences().sportsShowInSidebarNow())

    suspend fun follows(): SportsFollows = SportsFollows.fromJson(entry.liveTvPreferences().sportsMineJson.first())

    /** The reminders set by hand, and those for the games in [games]. No network. */
    suspend fun reminders(games: List<WatchedGame>): List<PlannedAlert> {
        val clock24 = DateFormat.is24HourFormat(context)
        val shows = AlertPlanner.shows(entry.liveTvPreferences().userState.first().reminders) { r ->
            listOf(formatClock(r.startMs, clock24), r.channelName).filter { it.isNotBlank() }.joinToString(" · ")
        }
        val sports = sportsSettings()
        if (!sports.showInSidebar) return shows
        val teams = if (sports.remindMyTeams) games.filter { it.remind } else emptyList()
        return shows + AlertPlanner.games(follows().reminders, teams, sports.remindMinutes) { start ->
            text.getString(R.string.alerts_starts_at, formatClock(start, clock24))
        }
    }

    /**
     * The next episode of each show whose bell was rung. [old] is kept for a show that couldn't be looked up now (no
     * answer, or only an add-on knows it), as long as its bell is still on.
     */
    suspend fun episodes(old: List<PlannedAlert>): List<PlannedAlert> {
        val calendar = entry.liveTvCalendar()
        val bells = CalendarFollow.decode(entry.liveTvPreferences().calendarFollows.first()).filter { !it.isAiring && CalendarRepository.isSeries(it.type) }
        if (bells.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val looked = bells.mapNotNull { calendar.showInfo(it.id, it.imdbId, it.type)?.next }
        val known = calendar.state.value.entries.filter { it.followed && AlertPlanner.outAt(it, ZoneId.systemDefault()) > now }
        val fresh = AlertPlanner.episodes(looked + known, ZoneId.systemDefault()) { text.getString(R.string.alerts_new_episode, it) }
        val ids = bells.flatMapTo(HashSet()) { listOfNotNull(it.id, it.imdbId) }
        val freshIds = fresh.mapTo(HashSet()) { it.id }
        return fresh + old.filter { it.kind == AlertKind.EPISODES && it.id !in freshIds && it.untilMs > now && it.id.removePrefix("e:").substringBeforeLast(':').substringBeforeLast(':') in ids }
    }

    /** The games of the teams followed, from today's and tomorrow's scoreboards. A league that doesn't answer keeps its [old] games. */
    suspend fun games(old: List<WatchedGame>): List<WatchedGame> {
        val sports = sportsSettings()
        val follows = follows()
        if (!sports.showInSidebar || (follows.teams.isEmpty() && follows.leagues.isEmpty() && follows.alertGames.isEmpty() && follows.pins.isEmpty())) return emptyList()
        val now = System.currentTimeMillis()
        val leagues = entry.sportsRepository().followedLeagueIds(follows) + follows.alertGames.filter { it.startMs > now - 12 * HOUR }.map { it.leagueId }
        val days = listOf(now - 6 * HOUR, now, now + 24 * HOUR).map(SportsFetchPlan::espnDay).distinct()
        val found = ArrayList<WatchedGame>()
        for (league in leagues.mapNotNull { SportsCatalog.league(it) }) {
            val events = scoreboard(league, days)
            if (events == null) found += old.filter { it.leagueId == league.id && !it.over(now) }
            else found += AlertScores.watched(events.filter { it.startMs < now + GAMES_AHEAD_MS }, follows, old)
        }
        return found.distinctBy { it.id }.filter { !it.over(now) }
    }

    /** [league]'s games on [days]; null when nothing answered. */
    suspend fun scoreboard(league: League, days: List<String>): List<SportsEvent>? = withContext(Dispatchers.IO) {
        if (league.espnPath == null) return@withContext null
        val feeds = entry.sportsRepository().feeds
        days.mapNotNull { day ->
            runCatching { SportsFeeds.parseScoreboard(league, feeds.scoreboardDayRaw(league, day)) }
                .onFailure { Log.w(TAG, "no scores for ${league.id}: ${it.javaClass.simpleName}") }.getOrNull()
        }.takeIf { it.isNotEmpty() }?.flatten()?.distinctBy { it.id }
    }

    /** nuTube videos not seen by an earlier check. The first list ever counts as seen. */
    suspend fun newVideos(profile: Int, settings: AlertSettings): List<PlannedAlert> = withContext(Dispatchers.IO) {
        if (YouTubeAccountScopes.activeProfile != profile) return@withContext emptyList()
        val list = NuTubeAlertFeed.newest(context) ?: return@withContext emptyList()
        val store = AlertStore.prefs(context)
        val key = "seen_videos_$profile"
        val seen = store.getString(key, null)?.split('\n')
        val fresh = unseen(list, seen)
        store.edit().putString(key, (list.map { it.id } + seen.orEmpty()).distinct().take(MAX_SEEN).joinToString("\n")).apply()
        val now = System.currentTimeMillis()
        fresh.filter { settings.wantsChannel(it.channelId, it.channel) }.take(MAX_VIDEOS).map { v ->
            PlannedAlert(
                id = "v:${v.id}", kind = AlertKind.VIDEOS, atMs = now, untilMs = now + 24 * HOUR,
                title = v.channel?.takeIf { it.isNotBlank() } ?: "nuTube", text = v.title, link = "nuvio://nutube/video/" + AlertPlanner.encode(v.id)
            )
        }
    }

    companion object {
        /**
         * The videos at the top of [list] (newest first) that [seen] doesn't have; none when nothing was ever seen. YouTube leaves
         * some out one time and lists them the next: below [KNOWN_ABOVE] known ones, an unknown one is an old video.
         */
        internal fun unseen(list: List<NuTubeAlertFeed.Video>, seen: List<String>?): List<NuTubeAlertFeed.Video> =
            if (seen == null) emptyList() else seen.toHashSet().let { known ->
                var above = 0
                list.takeWhile { if (it.id in known) above++; above < KNOWN_ABOVE }.filter { it.id !in known }
            }

        private const val KNOWN_ABOVE = 3
    }
}
