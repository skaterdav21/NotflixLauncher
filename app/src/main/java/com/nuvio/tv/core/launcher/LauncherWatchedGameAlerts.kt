package com.nuvio.tv.core.launcher

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.sports.SportsLive
import com.nuvio.tv.ui.screens.home.HomeSportsScores
import com.nuvio.tv.ui.screens.home.HomeSportsTicker
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface WatchedGameAlertsEntryPoint {
    fun liveTvPlayback(): LiveTvPlaybackController
}

/**
 * Launcher: no scoring alert for the game you're watching on Live TV, and none on Home while its sports card shows
 * (the card shows the goal itself, HomeSportsTicker). Its feed runs behind, so the alert would tell
 * the score before you see it. Sports' alerts go through SportsLive.alerts; one for the game on the channel playing
 * (SportsLive.cardByChannel) is cleared before it shows. Alerts for other games still show. Switch: Sports settings →
 * Watching ([WatchedGameAlertsSetting], one call in SportsSettingsContent; HomeSportsScores.quietWatched, on by
 * default). Started once from LauncherHost.
 */
internal object LauncherWatchedGameAlerts {
    private val started = AtomicBoolean(false)

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        val playback = runCatching {
            EntryPointAccessors.fromApplication(app, WatchedGameAlertsEntryPoint::class.java).liveTvPlayback()
        }.getOrNull() ?: return
        val quiet = HomeSportsScores.quietWatched(app)
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(SportsLive.alerts, playback.state, SportsLive.cardByChannel, quiet, HomeSportsTicker.showing) { alert, state, cards, on, ticker ->
                val watching = state.isPlaying || state.isBuffering || state.userPaused
                alert?.takeIf { ticker || (on && watching && state.channelKey?.let { key -> cards[key]?.id } == it.event.id) }
            }.collect { it?.let(SportsLive::done) }
        }
    }
}

/** The switch, in Sports settings → Watching under Score Delay. */
@Composable
internal fun WatchedGameAlertsSetting() {
    val context = LocalContext.current
    val on by remember { HomeSportsScores.quietWatched(context) }.collectAsState()
    SettingsToggleRow(
        stringResource(R.string.launcher_settings_quiet_watched),
        stringResource(R.string.launcher_settings_quiet_watched_desc),
        on,
        { HomeSportsScores.setQuietWatched(context, !on) }
    )
}
