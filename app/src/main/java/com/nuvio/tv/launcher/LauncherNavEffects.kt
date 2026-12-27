package com.nuvio.tv.launcher

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import com.nuvio.tv.R
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.youtube.NuTubeBackground
import com.nuvio.tv.youtube.YouTubeProgress
import dagger.hilt.android.EntryPointAccessors

/**
 * The navigation the Now playing card and nuTube's background audio need, in one place so the nav host only
 * calls this. Runs for as long as the nav host is on screen.
 */
@Composable
fun LauncherNavEffects(navController: NavHostController) {
    val context = LocalContext.current

    // Hold OK on a song or station on Home, and in the radio lists.
    com.nuvio.tv.music.MusicItemMenuHost()

    // Which screen is showing (NuTubeBackground checks whether another video took the player's place), and whether
    // Nuvio's own player is up, full screen Live TV included (the Now playing card makes way for it).
    // Told as the page changes, not a frame later: the old page is still what the screen shows.
    DisposableEffect(navController) {
        var before: String? = null
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, arguments ->
            val nuTube = arguments?.getString("contentId")?.startsWith(YouTubeProgress.ID_PREFIX) == true
            com.nuvio.tv.youtube.NuTubeHandoff.onRoute(context, before, destination.route, nuTube)
            before = destination.route
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    LaunchedEffect(navController) {
        kotlinx.coroutines.flow.combine(
            navController.currentBackStackEntryFlow,
            com.nuvio.tv.livetv.ui.LiveTvFullscreen.active,
            com.nuvio.tv.livetv.ui.LiveTvPip.active,
            androidx.compose.runtime.snapshotFlow { com.nuvio.tv.mobile.PhoneFilmWindow.session != null }
        ) { entry, liveFullscreen, liveWindow, filmWindow ->
            val route = entry.destination.route
            NuTubeBackground.currentRoute = route
            val player = route?.startsWith("player") == true || liveFullscreen
            NowPlaying.onPage(
                watching = player || liveWindow || filmWindow || route in LIVE_VIDEO_ROUTES,
                choosing = route == Screen.Detail.route || route == Screen.Stream.route
            )
            player
        }.collect { NowPlaying.onOwnPlayer(it) }
    }

    com.nuvio.tv.mobile.PhoneFilmWindow.NavEffect(navController)

    // Whether Nuvio is on screen: closing the app never starts nuTube's audio.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { NuTubeBackground.appVisible = true; NowPlaying.onAppVisible(true) }
                Lifecycle.Event.ON_STOP -> { NuTubeBackground.appVisible = false; NowPlaying.onAppVisible(false) }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Live TV going full screen takes over from a nuTube video carried on as audio (films and shows do the same
    // from the player screen, NuTubeBackgroundPlayerHooks).
    LaunchedEffect(Unit) {
        com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collect { if (it) NuTubeBackground.stop() }
    }

    // Live TV's Picture-in-Picture button: the channel shrinks to the small window, over Home.
    LaunchedEffect(navController) {
        com.nuvio.tv.livetv.ui.LiveTvPip.leaveRequests.collect { navController.openMenuPage(Screen.Home.route) }
    }

    // OK on the card for Nuvio's own Music: its page.
    LaunchedEffect(navController) {
        NowPlaying.navRequests.collect { route -> navController.openMenuPage(route) }
    }

    // A nuTube video carried on as audio, opened again (OK on the card, or nuTube in the side menu). The audio kept
    // nuTube's resume point up to date, and the player lines the video up with it when it starts.
    val extractor = remember {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                com.nuvio.tv.youtube.YouTubePlaybackEntryPoint::class.java
            ).youTubeExtractor()
        }.getOrNull()
    }
    LaunchedEffect(navController) {
        NuTubeBackground.reopenRequests.collect { req ->
            // A phone's window has grown to the video's place: its player opens under it at once, over the same page.
            if (com.nuvio.tv.youtube.NuTubeHandoff.growing == req.videoId) {
                val song = InAppMusic.state.value.song?.takeIf { it.videoId == req.videoId }
                navController.navigate(com.nuvio.tv.ui.navigation.youtubeStartRoute(req.videoId, song?.title?.takeIf { it.isNotBlank() } ?: "nuTube", song?.thumbnailUrl))
                return@collect
            }
            // From the side menu: the nuTube page first, so Back from the video goes there.
            if (req.fromNuTube) navController.openMenuPage(Screen.YouTube.route)
            val url = extractor?.let {
                runCatching { it.extractSingleUrl("https://www.youtube.com/watch?v=${req.videoId}") }
                    .getOrNull()?.takeIf { u -> u.isNotBlank() }
            }
            if (url == null) {
                Toast.makeText(context, R.string.youtube_continue_unavailable, Toast.LENGTH_SHORT).show()
                return@collect
            }
            val song = InAppMusic.state.value.song?.takeIf { it.videoId == req.videoId }
            navController.navigate(
                Screen.Player.createRoute(
                    streamUrl = url,
                    title = song?.title?.takeIf { it.isNotBlank() } ?: "nuTube",
                    contentId = YouTubeProgress.ID_PREFIX + req.videoId,
                    contentType = "youtube",
                    contentName = song?.title,
                    poster = song?.thumbnailUrl,
                    videoId = req.videoId,
                    addonName = "nuTube",
                    returnToHomeOnBack = !req.fromNuTube,
                    startFromBeginning = false
                )
            )
        }
    }
}

/** Pages that play live channels with sound without being full screen. */
private val LIVE_VIDEO_ROUTES = setOf(
    Screen.LiveTv.route, Screen.LiveTvPlayer.route, Screen.LiveTvMultiview.route, Screen.SportsMultiview.route
)

/** Opens a side-menu page the way the menu does. */
internal fun NavHostController.openMenuPage(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
