package com.nuvio.tv.core.launcher

import android.content.Context
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.sports.SportsAlert
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.sports.SportsLive
import com.nuvio.tv.ui.screens.home.HomeSportsTicker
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
 * No scoring alert for the game you're watching on Live TV, and none on Home while its sports card shows
 * (the card shows the goal itself, HomeSportsTicker). Its feed runs behind, so the alert would tell
 * the score before you see it. The game watched is the one picked on the Sports page for the channel playing
 * (SportsLaunch.pickedGame), else the live game matched to that channel (SportsLive.cardByChannel). Its alerts
 * are dropped before they show (SportsLive.hidden), and one already showing goes when you start watching its
 * game. Alerts for other games still show. Always on. Started once from LauncherHost.
 */
internal object LauncherWatchedGameAlerts {
    private val started = AtomicBoolean(false)

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val playback = runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, WatchedGameAlertsEntryPoint::class.java).liveTvPlayback()
        }.getOrNull() ?: return
        fun hidden(alert: SportsAlert, state: LivePlaybackState, ticker: Boolean) =
            ticker || watchedGame(state) == alert.event.id
        SportsLive.hidden = { hidden(it, playback.state.value, HomeSportsTicker.showing.value) }
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            combine(SportsLive.alerts, playback.state, SportsLive.cardByChannel, HomeSportsTicker.showing) { alert, state, _, ticker ->
                alert?.takeIf { hidden(it, state, ticker) }
            }.collect { it?.let(SportsLive::done) }
        }
    }

    private fun watchedGame(state: LivePlaybackState): String? {
        if (!(state.isPlaying || state.isBuffering || state.userPaused)) return null
        val key = state.channelKey ?: return null
        return SportsLaunch.pickedGame(key) ?: SportsLive.cardByChannel.value[key]?.id
    }
}
