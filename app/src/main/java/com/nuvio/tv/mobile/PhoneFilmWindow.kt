package com.nuvio.tv.mobile

import android.content.Context
import android.view.LayoutInflater
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.navigation.NavHostController
import androidx.navigation.navOptions
import com.nuvio.tv.R
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.launcher.PipWindow
import com.nuvio.tv.livetv.ui.KeepScreenAwake
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.player.PlayerEvent
import com.nuvio.tv.ui.screens.player.PlayerViewModel

/**
 * A film, show, On Demand title or recording in Nuvio's small window on a phone ([com.nuvio.tv.launcher.PipWindowHost]).
 * The player isn't closed for it: its page is put aside with everything it has (Navigation keeps a page's view model
 * while its state is saved), only its picture moves, and full screen brings the same page back. So nothing loads again,
 * the place is kept, and a torrent or a debrid link goes on over the one connection it has.
 *
 * Everything here runs on the main thread.
 */
internal object PhoneFilmWindow {
    /** The player whose picture is in the window. */
    var session by mutableStateOf<Session?>(null)
        private set

    class Session(val player: PlayerViewModel, private val nav: NavHostController, private val destination: Int) {
        fun togglePause() = player.onEvent(PlayerEvent.OnPlayPause)

        /** How far it is, 0 to 1. */
        fun progress(): Float? = player.playbackTimeline.value.let { if (it.isLive || it.duration <= 0L) null else (it.currentPosition.toFloat() / it.duration).coerceIn(0f, 1f) }

        /** Back into the player's own page. */
        fun expand() {
            if (session !== this) return
            session = null
            nav.navigate(destination, null, navOptions { restoreState = true; launchSingleTop = true })
        }

        /** Stops it, and lets go of the page. */
        fun close() {
            if (session !== this) return
            session = null
            player.stopAndRelease()
            nav.clearBackStack(destination)
        }
    }

    /** The player's page is going away for the window, so leaving it doesn't pause the film. */
    fun keeps(player: PlayerViewModel): Boolean = session?.player === player

    /** Whether this player can go on in the window: started, not on MPV (its picture can't move), and not nuTube, which has its own. */
    fun canShrink(player: PlayerViewModel): Boolean {
        val state = player.uiState.value
        return MobileMode.phoneDevice && !player.isYouTubePlayback() && player.exoPlayer != null && state.error == null &&
            state.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER && player.playbackTimeline.value.duration > 0L
    }

    /** From the player's page to the window, over the page it was opened from. False when it can't. */
    fun shrink(context: Context, player: PlayerViewModel): Boolean {
        val nav = navController ?: return false
        val entry = nav.currentBackStackEntry ?: return false
        if (!canShrink(player) || entry.destination.route != Screen.Player.route) return false
        session?.close()
        PipWindow.toCorner(context)
        player.hideControls()
        val destination = entry.destination.id
        session = Session(player, nav, destination)
        nav.popBackStack(destination, inclusive = true, saveState = true)
        // The list of sources would start it again.
        while (nav.currentDestination?.route == Screen.Stream.route && nav.popBackStack()) Unit
        return true
    }

    private var navController: NavHostController? = null

    /** Knows the way between the pages, and makes way for whatever plays next (LauncherNavEffects). */
    @Composable
    fun NavEffect(nav: NavHostController) {
        DisposableEffect(nav) {
            navController = nav
            onDispose { if (navController === nav) navController = null }
        }
        LaunchedEffect(nav) {
            nav.currentBackStackEntryFlow.collect { if (it.destination.route == Screen.Player.route) session?.close() }
        }
        LaunchedEffect(Unit) { com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collect { if (it) session?.close() } }
    }
}

/** The film's picture, filling the window. It pauses with the app, and the window closes at the film's end. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun PhoneFilmPicture(session: PhoneFilmWindow.Session) {
    val state by session.player.uiState.collectAsState()
    KeepScreenAwake(state.isPlaying || state.isBuffering)
    LaunchedEffect(session, state.playbackEnded, state.error) { if (state.playbackEnded || state.error != null) session.close() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) session.player.pauseForLifecycle() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val exo = session.player.exoPlayer
    AndroidView(
        // A texture, not a surface: it sits over other pages and has round corners.
        factory = { LayoutInflater.from(it).inflate(R.layout.live_tv_texture_player_view, null) as PlayerView },
        modifier = Modifier.fillMaxSize(),
        update = { it.player = exo },
        onRelease = { it.player = null }
    )
}
