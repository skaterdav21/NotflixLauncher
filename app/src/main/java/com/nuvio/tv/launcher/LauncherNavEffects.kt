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
import com.nuvio.tv.music.MusicPlayer
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.youtube.OneTubeBackground
import com.nuvio.tv.youtube.YouTubeProgress
import dagger.hilt.android.EntryPointAccessors

/**
 * Launcher: the navigation the Now playing card and OneTube's background audio need, in one place so the nav host only
 * calls this. Runs for as long as the nav host is on screen.
 */
@Composable
fun LauncherNavEffects(navController: NavHostController) {
    val context = LocalContext.current

    // Which screen is showing (OneTubeBackground checks whether another video took the player's place), and whether
    // Nuvio's own player is up, full screen Live TV included (the Now playing card makes way for it).
    LaunchedEffect(navController) {
        kotlinx.coroutines.flow.combine(
            navController.currentBackStackEntryFlow,
            com.nuvio.tv.livetv.ui.LiveTvFullscreen.active
        ) { entry, liveFullscreen ->
            OneTubeBackground.currentRoute = entry.destination.route
            entry.destination.route?.startsWith("player") == true || liveFullscreen
        }.collect { NowPlaying.onOwnPlayer(it) }
    }

    // Whether Nuvio is on screen: closing the app never starts OneTube's audio.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { OneTubeBackground.appVisible = true; NowPlaying.onAppVisible(true) }
                Lifecycle.Event.ON_STOP -> { OneTubeBackground.appVisible = false; NowPlaying.onAppVisible(false) }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Live TV going full screen takes over from a OneTube video carried on as audio (films and shows do the same
    // from the player screen, OneTubeBackgroundPlayerHooks).
    LaunchedEffect(Unit) {
        com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collect { if (it) OneTubeBackground.stop() }
    }

    // OK on the card for Nuvio's own Music: its page.
    LaunchedEffect(navController) {
        NowPlaying.navRequests.collect { route -> navController.openMenuPage(route) }
    }

    // A OneTube video carried on as audio, opened again (OK on the card, or OneTube in the side menu). The audio kept
    // OneTube's resume point up to date, and the player lines the video up with it when it starts.
    val extractor = remember {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                com.nuvio.tv.youtube.YouTubePlaybackEntryPoint::class.java
            ).youTubeExtractor()
        }.getOrNull()
    }
    LaunchedEffect(navController) {
        OneTubeBackground.reopenRequests.collect { req ->
            // From the side menu: the OneTube page first, so Back from the video goes there.
            if (req.fromOneTube) navController.openMenuPage(Screen.YouTube.route)
            val url = extractor?.let {
                runCatching { it.extractSingleUrl("https://www.youtube.com/watch?v=${req.videoId}") }
                    .getOrNull()?.takeIf { u -> u.isNotBlank() }
            }
            if (url == null) {
                Toast.makeText(context, R.string.youtube_continue_unavailable, Toast.LENGTH_SHORT).show()
                return@collect
            }
            val song = MusicPlayer.state.value.song?.takeIf { it.videoId == req.videoId }
            navController.navigate(
                Screen.Player.createRoute(
                    streamUrl = url,
                    title = song?.title?.takeIf { it.isNotBlank() } ?: "OneTube",
                    contentId = YouTubeProgress.ID_PREFIX + req.videoId,
                    contentType = "youtube",
                    contentName = song?.title,
                    poster = song?.thumbnailUrl,
                    videoId = req.videoId,
                    addonName = "OneTube",
                    returnToHomeOnBack = !req.fromOneTube,
                    startFromBeginning = false
                )
            )
        }
    }
}

/** Opens a side-menu page the way the menu does. */
private fun NavHostController.openMenuPage(route: String) {
    navigate(route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
