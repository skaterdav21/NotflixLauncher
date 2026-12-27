package com.nuvio.tv.alerts

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.ondemand.VodDownload
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.record.LiveTvRecording
import com.nuvio.tv.livetv.record.RecordingStatus
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsFetchPlan
import com.nuvio.tv.mobile.MobileMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Notifications on a phone or tablet (Settings › Notifications); a TV never has them. The phone does it all itself:
 * [AlertCheckJob] looks for new episodes, videos and games every few hours, and one alarm ([AlertReceiver]) is always set
 * for the next thing due. All off until the person turns it on.
 */
object PhoneAlerts {
    private const val TAG = "PhoneAlerts"
    private const val PLAN = "plan"
    private const val POSTED = "posted"
    private const val MAX_POSTED = 300

    /** The longest Score Delay waited out on the spot; a longer one gets an alarm of its own. */
    private const val WAIT_HERE_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val scoreLock = Mutex()

    /** Screens of Nuvio on show. */
    @Volatile private var showing = 0

    /** Called as the app's process starts, whatever started it. */
    fun start(app: Application) {
        if (!MobileMode.isPhoneDevice(app)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // Not "started": a video in Android's small window keeps that up while another app is in use.
            override fun onActivityResumed(activity: Activity) { showing++ }
            override fun onActivityPaused(activity: Activity) {
                showing = (showing - 1).coerceAtLeast(0)
                if (showing == 0 && AlertStore.now(app).on) scope.launch { left(app) }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch {
            // Nothing here is needed while the app is still opening.
            delay(5_000)
            AlertStore.settings(app).map { it?.on == true }.distinctUntilChanged().collectLatest { on -> if (on) watch(app) }
        }
    }

    /** A choice in Settings changed: look for what is wanted now, or stop. */
    fun settingsChanged(context: Context) {
        val app = context.applicationContext
        if (AlertStore.now(app).on) {
            AlertCheckJob.keepChecking(app)
            AlertCheckJob.checkSoon(app)
        } else {
            AlertCheckJob.stop(app)
            scope.launch { lock.withLock { save(app, AlertPlan()) }; arm(app) }
        }
    }

    // ---- while the process is alive

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private suspend fun watch(app: Context) = coroutineScope {
        val sources = AlertSources(app)
        val entry = sources.entry
        AlertCheckJob.keepChecking(app)
        launch {
            // A reminder set or taken off, a team followed, another profile.
            combine(
                entry.liveTvPreferences().userState.map { it.reminders }.distinctUntilChanged(),
                entry.liveTvPreferences().sportsMineJson,
                entry.liveTvPreferences().sportsSettingsJson
            ) { shows, mine, settings -> Triple(shows, mine, settings) }.distinctUntilChanged().debounce(1_500).collectLatest { runCatching { replan(app) } }
        }
        launch {
            // Teams and bells need a look-up, not only the times already known.
            combine(entry.liveTvPreferences().calendarFollows, entry.liveTvPreferences().sportsMineJson, entry.profileManager().activeProfileId) { a, b, c -> Triple(a, b, c) }
                .distinctUntilChanged().debounce(10_000).collectLatest { AlertCheckJob.checkSoon(app) }
        }
        launch {
            var before = emptyMap<String, LiveTvRecording>()
            entry.recorder().recordings.collect { list ->
                val now = list.associateBy { it.id }
                now.values.filter { !it.fromOtherTv && it.status != RecordingStatus.RECORDING && before[it.id]?.status == RecordingStatus.RECORDING }
                    .forEach { r ->
                        finished(app, "rec:${r.id}", r.title.ifBlank { r.channelName }, if (r.status == RecordingStatus.DONE) R.string.alerts_recording_done else R.string.alerts_recording_failed, "nuvio://livetv")
                    }
                before = now
            }
        }
        launch {
            entry.profileManager().activeProfileId.flatMapLatest { profile -> entry.downloads().entries(profile) }.collectTransitions { d ->
                finished(
                    app, "dl:${d.id}", d.title, if (d.status == VodDownloadStatus.COMPLETE) R.string.alerts_download_done else R.string.iptv_od_download_failed,
                    d.videoId?.takeIf { d.video }?.let { "nuvio://nutube/video/" + AlertPlanner.encode(it) }
                )
            }
        }
        Unit
    }

    /** Calls [ended] for each download that was waiting or running and has now ended. Songs come by the album: not told. */
    private suspend fun kotlinx.coroutines.flow.Flow<List<VodDownload>>.collectTransitions(ended: (VodDownload) -> Unit) {
        val running = HashSet<String>()
        collect { list ->
            list.filter { !it.song }.forEach { d ->
                if (d.status == VodDownloadStatus.QUEUED || d.status == VodDownloadStatus.DOWNLOADING) running += d.id
                else if (running.remove(d.id)) ended(d)
            }
        }
    }

    private fun finished(app: Context, id: String, title: String, what: Int, link: String?) {
        val now = System.currentTimeMillis()
        tell(app, PlannedAlert(id, AlertKind.RECORDINGS, now, now, title, app.withAppLocale().getString(what), link))
    }

    private fun tell(app: Context, alert: PlannedAlert) {
        val settings = AlertStore.now(app)
        if (!settings.wants(alert.kind) || (alert.kind.shownInApp && showing > 0)) return
        AlertPoster.post(app, alert, settings)
    }

    /** Nuvio left the screen: what its pages were showing is what is known, and the alarms take over from here. */
    private suspend fun left(app: Context) = runCatching {
        rememberShownScores(app)
        replan(app)
    }.onFailure { Log.w(TAG, "couldn't plan", it) }

    // ---- the plan

    private fun load(app: Context) = AlertPlan.fromJson(AlertStore.prefs(app).getString(PLAN, null))
    private fun save(app: Context, plan: AlertPlan) = AlertStore.prefs(app).edit().putString(PLAN, plan.toJson()).apply()
    private fun posted(app: Context): List<String> = AlertStore.prefs(app).getString(POSTED, null)?.split('\n').orEmpty()

    /** The regular look: new episodes, games and videos. Network. */
    suspend fun check(context: Context) {
        val app = context.applicationContext
        val settings = AlertStore.now(app)
        if (!settings.on || !MobileMode.isPhoneDevice(app)) return
        val sources = AlertSources(app)
        val profile = sources.profile() ?: return
        val old = load(app).takeIf { it.profile == profile } ?: AlertPlan(profile)
        val episodes = if (settings.wants(AlertKind.EPISODES)) sources.episodes(old.alerts) else emptyList()
        val games = if (settings.wants(AlertKind.REMINDERS) || settings.wants(AlertKind.SCORES)) sources.games(old.games) else emptyList()
        val videos = if (settings.wants(AlertKind.VIDEOS)) sources.newVideos(profile, settings) else emptyList()
        val reminders = sources.reminders(games)
        lock.withLock {
            val now = System.currentTimeMillis()
            // Scores looked at while this was reading are newer than what it read.
            val latest = load(app).takeIf { it.profile == profile }
            val seen = latest?.games.orEmpty().associateBy { it.id }
            save(app, AlertPlan(profile, episodes + reminders + latest?.alerts.orEmpty().filter { it.kind == AlertKind.SCORES && it.untilMs > now },
                games.map { g -> seen[g.id]?.let { g.copy(seen = it.seen, finished = it.finished) } ?: g }))
        }
        videos.forEach { tell(app, it) }
        tick(app)
    }

    /** Puts today's reminders in the plan again, from what is on the phone. */
    private suspend fun replan(app: Context) {
        val sources = AlertSources(app)
        val profile = sources.profile() ?: return
        lock.withLock {
            val old = load(app).takeIf { it.profile == profile } ?: AlertPlan(profile)
            save(app, old.copy(alerts = old.alerts.filter { it.kind != AlertKind.REMINDERS } + sources.reminders(old.games)))
        }
        arm(app)
    }

    /** An alarm went off (or a check ended): post what is due, look at the scores, and set the next alarm. */
    suspend fun tick(context: Context) {
        val app = context.applicationContext
        if (!AlertStore.now(app).on || !MobileMode.isPhoneDevice(app)) return
        postDue(app)
        runCatching { scores(app) }.onFailure { Log.w(TAG, "couldn't look at the scores", it) }
        arm(app)
    }

    private suspend fun postDue(app: Context) = lock.withLock {
        val posted = posted(app)
        val due = AlertPlanner.due(load(app), posted.toHashSet(), AlertStore.now(app), System.currentTimeMillis())
        if (due.isEmpty()) return@withLock
        // Marked first: told twice is worse than not at all.
        AlertStore.prefs(app).edit().putString(POSTED, (due.map { it.id } + posted).distinct().take(MAX_POSTED).joinToString("\n")).apply()
        due.forEach { tell(app, it) }
    }

    private fun arm(app: Context) {
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val wake = PendingIntent.getBroadcast(
            app, 0, Intent(app, AlertReceiver::class.java).setAction(AlertReceiver.ACTION_DUE), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val settings = AlertStore.now(app)
        val at = if (settings.on) AlertPlanner.nextWake(load(app), posted(app).toHashSet(), settings, System.currentTimeMillis()) else null
        runCatching {
            when {
                at == null -> alarms.cancel(wake)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
                else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
            }
        }.onFailure { Log.w(TAG, "couldn't set the alarm", it) }
    }

    // ---- scores

    /** Looks at the games that are on. While Nuvio is open its own alerts do this, so only what it shows is noted. */
    private suspend fun scores(app: Context) = scoreLock.withLock {
        if (!AlertStore.now(app).wants(AlertKind.SCORES)) return@withLock
        if (showing > 0) { rememberShownScores(app); return@withLock }
        val now = System.currentTimeMillis()
        val live = load(app).games.filter { it.scores && it.startMs <= now && !it.over(now) }
        if (live.isEmpty()) return@withLock
        val sources = AlertSources(app)
        val sports = sources.sportsSettings()
        if (sports.hideScores || !sports.showInSidebar) return@withLock
        val follows = sources.follows()
        val alerts = ArrayList<PlannedAlert>()
        val looked = HashMap<String, WatchedGame>()
        for ((leagueId, games) in live.groupBy { it.leagueId }) {
            val league = SportsCatalog.league(leagueId) ?: continue
            val events = sources.scoreboard(league, games.map { SportsFetchPlan.espnDay(it.startMs) }.distinct())?.associateBy { it.id } ?: continue
            for (game in games) {
                val ev = events[game.id] ?: continue
                AlertScores.news(game, ev, follows)?.let { alerts += scoreAlert(app, it, sports.scoreDelaySeconds * 1_000L) }
                looked[game.id] = AlertScores.after(game, ev)
            }
        }
        // Score Delay: never ahead of the picture the person is watching.
        val wait = sports.scoreDelaySeconds * 1_000L
        lock.withLock {
            val plan = load(app)
            save(app, plan.copy(alerts = if (wait > WAIT_HERE_MS) plan.alerts + alerts else plan.alerts, games = plan.games.map { looked[it.id] ?: it }))
        }
        if (alerts.isNotEmpty() && wait <= WAIT_HERE_MS) {
            delay(wait)
            alerts.forEach { tell(app, it) }
        }
    }

    private fun scoreAlert(app: Context, news: ScoreNews, waitMs: Long): PlannedAlert {
        val at = System.currentTimeMillis() + waitMs
        val text = app.withAppLocale()
        val line = AlertScores.line(news.game)
        return PlannedAlert(
            id = "s:${news.game.id}:${if (news.team == null) "final" else line}", kind = AlertKind.SCORES, atMs = at, untilMs = at + 60 * 60_000L,
            title = news.team?.let { text.getString(R.string.alerts_scored, it) } ?: text.getString(R.string.alerts_final_score),
            text = line, link = "nuvio://livetv/game/" + AlertPlanner.encode(news.game.id), tag = "s:${news.game.id}"
        )
    }

    /** What Nuvio's own pages last showed counts as told, so leaving the app doesn't repeat it. */
    private suspend fun rememberShownScores(app: Context) {
        if (!AlertStore.now(app).wants(AlertKind.SCORES)) return
        val shown = AlertSources(app).entry.sportsRepository().events.value.associateBy { it.id }
        lock.withLock {
            val plan = load(app)
            save(app, plan.copy(games = plan.games.map { g -> shown[g.id]?.let { AlertScores.after(g, it) } ?: g }))
        }
    }
}
