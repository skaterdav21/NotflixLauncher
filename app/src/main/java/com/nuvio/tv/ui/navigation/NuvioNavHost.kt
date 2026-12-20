package com.nuvio.tv.ui.navigation

import kotlinx.coroutines.launch
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.components.PlaybackAvailabilityProvider
import com.nuvio.tv.ui.components.LocalPlaybackAvailability
import com.nuvio.tv.ui.components.canStream
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import com.nuvio.tv.LocalRootContentInset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import com.nuvio.tv.ui.screens.home.HOME_HERO_TRAILER_OWNER
import com.nuvio.tv.ui.components.BackgroundTrailerLayer
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder

import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.ondemand.settingsOnly
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.ui.LocalNotflixSoundPlayer
import com.nuvio.tv.core.ui.UiSoundEvent
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.ui.screens.CatalogSeeAllScreen
import com.nuvio.tv.ui.screens.ExperienceModeSelectionScreen
import com.nuvio.tv.ui.screens.LayoutSelectionScreen
import com.nuvio.tv.ui.screens.calendar.NotflixCalendarScreen
import com.nuvio.tv.ui.screens.calendar.toCalendarNuvioShow
import com.nuvio.tv.ui.screens.detail.MetaDetailsScreen
import com.nuvio.tv.ui.screens.detail.EpisodeDownloadChooser
import com.nuvio.tv.ui.screens.home.HomeScreen
import com.nuvio.tv.ui.screens.library.LibraryScreen
import com.nuvio.tv.ui.screens.player.PlayerExitReason
import com.nuvio.tv.ui.screens.player.PlayerScreen
import com.nuvio.tv.ui.screens.player.PostPlayRecommendation
import com.nuvio.tv.ui.screens.player.playerBackOpensCurrentEpisodeStreams
import com.nuvio.tv.ui.screens.party.PartyScreen
import com.nuvio.tv.ui.screens.plugin.PluginScreen
import com.nuvio.tv.ui.screens.search.DiscoverScreen
import com.nuvio.tv.ui.screens.search.SearchScreen
import com.nuvio.tv.ui.screens.settings.AboutScreen
import com.nuvio.tv.ui.screens.settings.LayoutSettingsScreen
import com.nuvio.tv.ui.screens.settings.LicensesAttributionsScreen
import com.nuvio.tv.ui.screens.settings.PlaybackSettingsScreen
import com.nuvio.tv.ui.screens.settings.SettingsScreen
import com.nuvio.tv.ui.screens.settings.NotflixSettingsEntry
import com.nuvio.tv.ui.screens.settings.openNotflixIntegrations
import com.nuvio.tv.ui.screens.settings.SupportersContributorsScreen
import com.nuvio.tv.ui.screens.settings.ThemeSettingsScreen
import com.nuvio.tv.ui.screens.settings.TrackingSettingsScreen
import com.nuvio.tv.ui.screens.settings.TmdbSettingsScreen
import com.nuvio.tv.ui.screens.stream.StreamScreen
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.contentId
import com.nuvio.tv.ui.screens.home.contentType
import com.nuvio.tv.ui.screens.account.AuthQrSignInScreen
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.nuvio.tv.youtube.NuTubeMiniWindowHost
import com.nuvio.tv.youtube.SponsorBlockUi
import com.nuvio.tv.youtube.SponsorSkipCard
import com.nuvio.tv.youtube.YouTubeChatOverlay
import com.nuvio.tv.youtube.YouTubePlayerPanel
import com.nuvio.tv.youtube.YouTubeUpNext
import com.nuvio.tv.ui.screens.cast.CastDetailScreen
import com.nuvio.tv.ui.screens.profile.ProfileSelectionMode
import com.nuvio.tv.ui.screens.profile.ProfileSelectionScreen
import com.nuvio.tv.ui.screens.tmdb.TmdbEntityBrowseScreen
import com.nuvio.tv.ui.screens.home.HeroBackdropState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.KeyboardArrowDown
import com.nuvio.tv.youtube.openChannel
import com.nuvio.tv.youtube.playById
import com.nuvio.tv.youtube.playNext
import com.nuvio.tv.youtube.playPrevious
import com.nuvio.tv.youtube.prefetchFirstContinueWatching

/** The player route for a YouTube video; used from the page and when autoplay moves on. */
internal fun youtubePlayerRoute(v: com.nuvio.tv.youtube.YtPlayable): String =
    Screen.Player.createRoute(
        streamUrl = v.url,
        title = v.title,
        headers = v.headers.takeIf { it.isNotEmpty() },
        contentId = com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX + v.videoId,
        contentType = "youtube",
        contentName = v.title,
        poster = v.poster,
        addonName = "nuTube",
        youtubeLive = v.isLive
    )

/** Opens the player for a nuTube video whose stream is still being looked up ([com.nuvio.tv.youtube.NuTubeStart]). */
internal fun youtubeStartRoute(item: com.nuvio.tv.youtube.YtItem): String =
    youtubeStartRoute(item.videoId.orEmpty(), item.title, item.thumbnail, item.isLive)

internal fun youtubeStartRoute(videoId: String, title: String, poster: String?, live: Boolean = false): String =
    Screen.Player.createRoute(
        streamUrl = com.nuvio.tv.youtube.NuTubeStart.address(videoId),
        title = title,
        contentId = com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX + videoId,
        contentType = "youtube",
        contentName = title,
        poster = poster,
        addonName = "nuTube",
        youtubeLive = live
    )

@Composable
fun NuvioNavHost(
    navController: NavHostController,
    startDestination: String = Screen.Home.route,
    hideBuiltInHeaders: Boolean = false,
    discoverIsRoot: Boolean = false
) {
    PlaybackAvailabilityProvider {
        // The NavController keeps its back stack ViewModels in the store of the owner it is
        // composed under, so use the session store when MainActivity provides one.
        val navViewModelStoreOwner = LocalNavViewModelStoreOwner.current
            ?: checkNotNull(LocalViewModelStoreOwner.current)
        CompositionLocalProvider(LocalViewModelStoreOwner provides navViewModelStoreOwner) {
            Box(modifier = Modifier.fillMaxSize()) {
                LocalBackgroundTrailerController.current?.let { controller ->
                    BackgroundTrailerLayer(controller = controller)
                }
                PlaybackNavHost(navController, startDestination, hideBuiltInHeaders, discoverIsRoot)
                NuTubeMiniWindowHost() // nuTube's small window over every page
            }
        }
    }
    // "Remind me" messages, shown on top of whatever screen you're on.
    com.nuvio.tv.livetv.reminders.LiveTvReminderHost(navController)
    // Nuvio account sync: starts when the app opens, and asks its one-time questions.
    com.nuvio.tv.livetv.sync.CloudSyncHost()
    // "Loading channels… / Importing movies…" pill while things download.
    com.nuvio.tv.livetv.ui.LiveTvLoadingHost(navController)
    // Sports reminders and scoring alerts, on top of whatever screen you're on.
    com.nuvio.tv.livetv.sports.SportsHost(navController)
    // Pinned game scoreboards in the corner while something plays.
    com.nuvio.tv.livetv.sports.SportsPinsHost(navController)
}

// Root destinations carry the legacy sidebar inset themselves so the NavHost container
// keeps a constant width while navigating between root and non-root routes.
private fun NavGraphBuilder.rootComposable(
    route: String,
    withInset: Boolean = true,
    content: @Composable (NavBackStackEntry) -> Unit
) {
    composable(route) { backStackEntry ->
        val inset = if (withInset) LocalRootContentInset.current else 0.dp
        Box(modifier = Modifier.padding(start = inset)) {
            if (withInset) com.nuvio.tv.launcher.LauncherSectionBack(route) // Back opens the side menu
            content(backStackEntry)
        }
    }
}

/** Plays a saved download as its movie/episode, so it saves its place (resume, Continue Watching). */
internal fun playDownload(navController: NavHostController, play: com.nuvio.tv.livetv.ondemand.VodDownloadPlay) {
    val id = play.contentId
    navController.navigate(Screen.Player.createRoute(
        streamUrl = play.uri.toString(), title = play.title,
        contentType = if (id == null) Screen.PlaylistDownloads.CONTENT_TYPE else play.contentType,
        contentId = id, contentName = id?.let { play.contentName }, poster = play.poster,
        videoId = id?.let { play.videoId }, season = play.season, episode = play.episode,
        episodeTitle = play.episodeTitle
    ))
}

/** The Recordings page; a recording played from it comes back to [route]. */
@Composable
private fun RecordingsRoute(navController: NavHostController, route: String) {
    com.nuvio.tv.livetv.record.RecordingsScreen(
        onPlay = { _, _, poster, recordingId, fromStart ->
            com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, fromStart, route, poster)
            navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
        },
        onOpenSettings = { navController.navigate(Screen.RecordingSettings.route) { launchSingleTop = true } },
        onLeave = if (route == Screen.RecordingsOpened.route) ({ navController.popBackStack() }) else null
    )
}

/**
 * Live TV fork pages that can be menu pages (Live TV, Recordings, On Demand, Sports, Calendar):
 * moved aside for the older side menu only while the menu is showing (not in Live TV full screen,
 * not when the page was opened from somewhere else), as they were before.
 */
private fun NavGraphBuilder.forkPageComposable(
    route: String,
    content: @Composable (NavBackStackEntry) -> Unit
) {
    composable(route) { backStackEntry ->
        val liveTvFullscreen = if (route == Screen.LiveTv.route) {
            val active by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
            active || com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
        } else false
        // Full screen must fill its first frame, without waiting for the sidebar inset animation.
        val inset = if (liveTvFullscreen) 0.dp else com.nuvio.tv.LocalForkPageInset.current
        Box(modifier = Modifier.padding(start = inset)) {
            content(backStackEntry)
        }
    }
}

@Composable
private fun PlaybackNavHost(
    navController: NavHostController,
    startDestination: String,
    hideBuiltInHeaders: Boolean,
    discoverIsRoot: Boolean
) {
    val playbackAvailability = LocalPlaybackAvailability.current
    val context = LocalContext.current

    // Music follows the user only when they asked for it, and never plays over a
    // full-screen video. Both checks are cheap and idempotent.
    val musicRouteEntry by navController.currentBackStackEntryAsState()
    val musicRoute = musicRouteEntry?.destination?.route
    com.nuvio.tv.launcher.LauncherNavEffects(navController) // Now playing and OneTube background audio.
    androidx.compose.runtime.LaunchedEffect(musicRoute) {
        if (musicRoute == Screen.Player.route) {
            // OneTube audio carried on keeps sounding until the video plays (OneTubeBackgroundPlayerHooks).
            if (!com.nuvio.tv.youtube.OneTubeBackground.isCarrying) com.nuvio.tv.music.MusicPlayer.pauseForVideo()
        }
    }
    val liveTvFullscreenForMusic by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
    androidx.compose.runtime.LaunchedEffect(liveTvFullscreenForMusic) {
        if (liveTvFullscreenForMusic) {
            com.nuvio.tv.music.MusicPlayer.pauseForVideo()
        }
    }
    // M44: único punto para el sonido al abrir una pantalla nueva. La primera
    // composición no suena y el reproductor no suena (lo silencia videoPlaying).
    val notflixSoundPlayer = LocalNotflixSoundPlayer.current
    val currentEntry by navController.currentBackStackEntryAsState()
    val currentDestinationRoute = currentEntry?.destination?.route
    var lastDestinationRoute by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentDestinationRoute) {
        val previous = lastDestinationRoute
        lastDestinationRoute = currentDestinationRoute
        if (previous != null && currentDestinationRoute != null && previous != currentDestinationRoute) {
            notflixSoundPlayer.play(UiSoundEvent.OPEN_SCREEN)
        }
    }
    val backgroundTrailerController = LocalBackgroundTrailerController.current
    fun isLeavingFramedHeroTrailer(): Boolean {
        val controller = backgroundTrailerController ?: return false
        return controller.activeRequest?.bounds != null &&
            controller.isRenderingFor(HOME_HERO_TRAILER_OWNER) &&
            !controller.isPinned(HOME_HERO_TRAILER_OWNER)
    }

    fun isStreamToPlayer(from: String, to: String): Boolean {
        return from.startsWith("stream/") && to.startsWith("player/")
    }

    fun isPlayerToStream(from: String, to: String): Boolean {
        return from.startsWith("player/") && to.startsWith("stream/")
    }

    fun openPartyMedia(media: PartyMedia) {
        if (navController.currentDestination?.route?.startsWith("player/") == true) navController.popBackStack()
        navController.navigate(
            Screen.Stream.createRoute(
                videoId = media.videoId ?: media.metaId,
                contentType = media.type,
                title = media.title,
                poster = media.poster,
                backdrop = media.background,
                logo = media.logo,
                season = media.season,
                episode = media.episode,
                episodeName = media.episodeTitle,
                contentId = media.metaId,
                contentName = media.title,
                manualSelection = true
            )
        )
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = targetState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (NuTubePlayerTransition.applies(from, to)) {
                NuTubePlayerTransition.enter
            } else if (isStreamToPlayer(from, to) && isAutoPlayNav) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        exitTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = targetState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (NuTubePlayerTransition.applies(from, to)) {
                NuTubePlayerTransition.exit
            } else if (isStreamToPlayer(from, to) && isAutoPlayNav) {
                ExitTransition.None
            } else if (isLeavingFramedHeroTrailer()) {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium), targetAlpha = 1f)
            } else {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        popEnterTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = initialState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (NuTubePlayerTransition.applies(from, to)) {
                NuTubePlayerTransition.enter
            } else if (isPlayerToStream(from, to) && isAutoPlayNav) {
                EnterTransition.None
            } else {
                fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        },
        popExitTransition = {
            val from = initialState.destination.route.orEmpty()
            val to = targetState.destination.route.orEmpty()
            val isAutoPlayNav = initialState.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            if (NuTubePlayerTransition.applies(from, to)) {
                NuTubePlayerTransition.exit
            } else if (isPlayerToStream(from, to) && isAutoPlayNav) {
                ExitTransition.None
            } else {
                fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.medium))
            }
        }
    ) {
        composable(Screen.ExperienceModeSelection.route) {
            ExperienceModeSelectionScreen(
                onContinue = { mode ->
                    val destination = if (mode == ExperienceMode.ESSENTIAL) {
                        Screen.Home.route
                    } else {
                        Screen.LayoutSelection.route
                    }
                    navController.navigate(destination) {
                        popUpTo(Screen.ExperienceModeSelection.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.LayoutSelection.route) {
            LayoutSelectionScreen(
                onContinue = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.LayoutSelection.route) { inclusive = true }
                    }
                }
            )
        }

        rootComposable(Screen.Home.route) {
            // Back from On Demand, Home starts from its own hero backdrop.
            com.nuvio.tv.livetv.ondemand.OnDemandBackdropGuard.restoreForHome()
            // Keep Home's latest layout settings for the On Demand page.
            // Collected in the background, never read while drawing: reading it here made the
            // whole Home page rebuild on every change (scrolling, posters, trailers).
            run {
                val homeVmForSettings: com.nuvio.tv.ui.screens.home.HomeViewModel = androidx.hilt.navigation.compose.hiltViewModel()
                androidx.compose.runtime.LaunchedEffect(homeVmForSettings) {
                    homeVmForSettings.uiState.collect { com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last = it }
                }
            }
            fun createContinueWatchingRoute(
                item: ContinueWatchingItem,
                manualSelection: Boolean = false,
                startFromBeginning: Boolean = false,
                downloadMode: Boolean = false
            ): String {
                return when (item) {
                    is ContinueWatchingItem.InProgress -> Screen.Stream.createRoute(
                        videoId = item.progress.videoId.ifBlank { if (downloadMode) item.progress.contentId else "" },
                        contentType = item.progress.contentType,
                        title = item.progress.name,
                        poster = item.progress.poster,
                        backdrop = item.progress.backdrop,
                        logo = item.progress.logo,
                        season = item.progress.season,
                        episode = item.progress.episode,
                        episodeName = item.progress.episodeTitle,
                        genres = null,
                        year = null,
                        contentId = item.progress.contentId,
                        contentName = item.progress.name,
                        runtime = null,
                        manualSelection = manualSelection,
                        returnToDetailOnBack = item.progress.contentType.equals("series", ignoreCase = true),
                        returnToHomeOnBack = true,
                        startFromBeginning = startFromBeginning,
                        contentLanguage = item.contentLanguage,
                        downloadMode = downloadMode
                    )
                    is ContinueWatchingItem.NextUp -> Screen.Stream.createRoute(
                        videoId = item.info.videoId.ifBlank { if (downloadMode) item.info.contentId else "" },
                        contentType = item.info.contentType,
                        title = item.info.name,
                        poster = item.info.poster,
                        backdrop = item.info.backdrop,
                        logo = item.info.logo,
                        season = item.info.season,
                        episode = item.info.episode,
                        episodeName = item.info.episodeTitle,
                        genres = null,
                        year = null,
                        contentId = item.info.contentId,
                        contentName = item.info.name,
                        runtime = null,
                        manualSelection = manualSelection,
                        returnToDetailOnBack = item.info.contentType.equals("series", ignoreCase = true),
                        returnToHomeOnBack = true,
                        startFromBeginning = startFromBeginning,
                        contentLanguage = item.info.contentLanguage,
                        downloadMode = downloadMode
                    )
                }
            }

            // A YouTube card resumes in Nuvio's player, resolving the stream first.
            // Continue Watching plays a OneTube video the same way the OneTube page does: the same lookup and
            // the same player route, so the controls match and the saved position is used.
            val youtubePlayVm: com.nuvio.tv.youtube.YouTubeViewModel = androidx.hilt.navigation.compose.hiltViewModel()
            // Warm the first Continue Watching video now, so the first click doesn't wait for a cold start.
            // A few seconds in, so it doesn't compete with Home's own loading.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(5_000L)
                youtubePlayVm.prefetchFirstContinueWatching()
            }
            fun playYouTubeContinueWatching(
                item: ContinueWatchingItem,
                startFromBeginning: Boolean
            ): Boolean {
                val progress = (item as? ContinueWatchingItem.InProgress)?.progress ?: return false
                if (!com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(progress.contentId)) return false
                val videoId = progress.contentId.removePrefix(
                    com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX
                )
                youtubePlayVm.playById(
                    videoId = videoId,
                    title = progress.name,
                    thumbnail = progress.poster,
                    positionMs = progress.position,
                    durationMs = progress.duration,
                    startFromBeginning = startFromBeginning,
                    onOpen = { navController.navigate(youtubeStartRoute(videoId, progress.name, progress.poster)) }
                )
                return true
            }

            // Get Live TV ready in the background, so the guide is there when opened.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                runCatching { com.nuvio.tv.livetv.startup.LiveTvPreload.start(context) }
            }
            // What the home screen's Live TV row opens.
            val openLiveTv = {
                navController.navigate(Screen.LiveTv.route) {
                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(
                com.nuvio.tv.livetv.home.LocalLiveTvHomeActions provides com.nuvio.tv.livetv.home.LiveTvHomeActions(
                    onHome = true,
                    openFullscreen = {
                        openLiveTv()
                        navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                    },
                    openGuide = { openLiveTv() },
                    openGame = { id ->
                        // Back on the game comes back to Home.
                        com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                            id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.Home.route, "Home")
                        )
                        navController.navigate(Screen.Sports.route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            ) {
            // On Demand rows on Home (their cards open like on the On Demand page).
            com.nuvio.tv.livetv.home.HomeVodRowsHost(
                onOpenDetail = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onOpenDownloadEpisodes = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(
                        itemId, itemType, addonBaseUrl, chooseDownloadEpisode = true
                    ))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlay = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                onOpenOnDemand = {
                    navController.navigate(Screen.OnDemand.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // Downloaded and Recordings rows.
                onPlayDownload = { play -> playDownload(navController, play) },
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) { launchSingleTop = true } },
                onPlayRecording = { recordingId, poster ->
                    // Like Recordings: full screen in Live TV's player; Back comes back to Home.
                    com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, false, Screen.Home.route, poster)
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                // Not as a menu page: Back comes straight back to Home.
                onOpenRecordings = { navController.navigate(Screen.RecordingsOpened.route) { launchSingleTop = true } },
                // nuTube and Music rows: a video opens at once; a playlist plays in the background; See all opens the page.
                appRows = com.nuvio.tv.livetv.home.HomeAppRowActions(
                    playNuTube = { videoId, title, thumbnail ->
                        youtubePlayVm.playById(
                            videoId = videoId, title = title, thumbnail = thumbnail,
                            positionMs = 0L, durationMs = 0L, startFromBeginning = false,
                            onOpen = { navController.navigate(youtubeStartRoute(videoId, title, thumbnail)) }
                        )
                    },
                    openNuTube = { navController.navigate(Screen.YouTube.route) { launchSingleTop = true } },
                    openMusic = { navController.navigate(Screen.Music.route) { launchSingleTop = true } }
                )
            ) {
            HomeScreen(
                onOpenMusic = {
                    // Same options as the side menu, so the menu's Home (and Back) works from Music.
                    navController.navigate(Screen.Music.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToSettings = { com.nuvio.tv.launcher.SettingsCategoryLaunch.openOver(navController, null) },
                onNavigateToBillboardPlay = { id, type, base, manual ->
                    navController.navigate(com.nuvio.tv.ui.screens.home.notflixBillboardPlayRoute(
                        id, type, base, manual, HeroBackdropState.consumeAndClear())) { launchSingleTop = true }
                },
                // The gear panel's Library button, opened like the side menu opens it.
                onOpenLibrary = {
                    navController.navigate(Screen.Library.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                },
                onContinueWatchingDetails = { item ->
                    val episode = (item as? ContinueWatchingItem.NextUp)?.info
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = item.contentId(),
                            itemType = item.contentType(),
                            heroBackdropUrl = HeroBackdropState.consumeAndClear(),
                            entryEpisodeFocus = episode?.let { DetailEntryEpisodeFocus(it.videoId, it.season, it.episode) }
                        )
                    )
                },
                onContinueWatchingClick = onContinueWatchingClick@{ item ->
                    if (playYouTubeContinueWatching(item, startFromBeginning = false)) {
                        return@onContinueWatchingClick
                    }
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingClick
                    }
                    navController.navigate(createContinueWatchingRoute(item))
                },
                onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginning@{ item ->
                    if (playYouTubeContinueWatching(item, startFromBeginning = true)) {
                        return@onContinueWatchingStartFromBeginning
                    }
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingStartFromBeginning
                    }
                    navController.navigate(
                        createContinueWatchingRoute(item, startFromBeginning = true)
                    )
                },
                onContinueWatchingPlayManually = onContinueWatchingPlayManually@{ item ->
                    if (!playbackAvailability.canStream(item)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@onContinueWatchingPlayManually
                    }
                    navController.navigate(
                        createContinueWatchingRoute(item, manualSelection = true)
                    )
                },
                onDownloadCatalogMovie = { item ->
                    navController.navigate(Screen.Stream.createRoute(
                        videoId = item.id,
                        contentType = item.apiType,
                        title = item.name,
                        poster = item.poster,
                        backdrop = item.backdropUrl,
                        logo = item.logo,
                        contentId = item.id,
                        downloadMode = true
                    ))
                },
                onDownloadCatalogSeries = { item, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(
                        item.id, item.apiType, addonBaseUrl, chooseDownloadEpisode = true
                    ))
                },
                onDownloadContinueWatching = { item ->
                    navController.navigate(createContinueWatchingRoute(item, downloadMode = true))
                },
                onNavigateToCatalogSeeAll = { catalogId, addonId, type ->
                    navController.navigate(Screen.CatalogSeeAll.createRoute(catalogId, addonId, type))
                },
                onNavigateToFolderDetail = { collectionId, folderId ->
                    navController.navigate(Screen.FolderDetail.createRoute(collectionId, folderId))
                },
                onNavigateToNotflixIntegrations = {
                    navController.openNotflixIntegrations()
                },
                onNavigateToAddons = { navController.navigate(Screen.AddonManager.route) }
            )
            }
            }
        }

        detailDestination(navController, context)

        streamDestination(navController)

        playerDestination(navController, ::openPartyMedia)

        rootComposable(Screen.Search.route) { backStackEntry ->
            val searchViewModel: com.nuvio.tv.ui.screens.search.SearchViewModel =
                androidx.hilt.navigation.compose.hiltViewModel(backStackEntry)
            SearchScreen(
                viewModel = searchViewModel,
                // The On Demand row (your provider's own titles).
                onOpenOnDemand = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlayOnDemand = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                onOpenLiveTv = {
                    // Put the guide underneath, so Back from full screen lands on the guide
                    // with this channel highlighted (not back in search).
                    navController.navigate(Screen.LiveTv.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                },
                onNavigateToSeeAll = { catalogId, addonId, type ->
                    navController.navigate(
                        Screen.CatalogSeeAll.createRoute(catalogId, addonId, type, fromSearch = true)
                    )
                },
                onOpenDiscover = { navController.navigate(Screen.Discover.route) }
            )
        }

        rootComposable(Screen.Discover.route, withInset = discoverIsRoot) {
            DiscoverScreen(
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = itemId,
                            itemType = itemType,
                            addonBaseUrl = addonBaseUrl,
                            heroBackdropUrl = heroBackdrop
                        )
                    )
                }
            )
        }

        composable(Screen.PlaylistDownloads.route) {
            com.nuvio.tv.livetv.ondemand.PlaylistDownloadsScreen(
                onLeave = { navController.popBackStack() }
            ) { play -> playDownload(navController, play) }
        }

        // The same page from the side menu: a menu page (Back opens the menu).
        forkPageComposable(Screen.DownloadsPage.route) {
            // Notflix Launcher: the Notflix skin shows its own offline downloads here.
            if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active) {
                com.nuvio.tv.core.offline.NotflixOfflineScreen(
                    onBack = { navController.popBackStack() },
                    onPlay = { item ->
                        val uri = item.playableUri ?: return@NotflixOfflineScreen
                        navController.navigate(
                            Screen.Player.createRoute(
                                streamUrl = uri.toString(),
                                title = item.video.title,
                                filename = item.video.filename,
                            )
                        )
                    },
                )
            } else {
                com.nuvio.tv.livetv.ondemand.PlaylistDownloadsScreen { play -> playDownload(navController, play) }
            }
        }

        rootComposable(Screen.Library.route) {
            LibraryScreen(
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) },
                onNavigateToHome = {
                    val popped = navController.popBackStack(Screen.Home.route, inclusive = false)
                    if (!popped) {
                        navController.navigate(Screen.Home.route) { launchSingleTop = true }
                    }
                },
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                },
                onNavigateToCatalogSeeAll = { catalogId, addonId, type ->
                    navController.navigate(Screen.CatalogSeeAll.createRoute(catalogId, addonId, type))
                },
                onCloudPlaybackResolved = { info ->
                    val filename = info.filename ?: info.file.name
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = info.url,
                            title = filename,
                            streamName = filename,
                            contentType = "cloud",
                            contentName = info.item.name,
                            videoId = "${info.item.stableKey}:${info.file.stableKey}",
                            season = 1,
                            episode = info.sequenceIndex + 1,
                            episodeTitle = filename,
                            filename = filename,
                            videoSize = info.videoSizeBytes,
                            addonName = info.item.providerName,
                            streamDescription = info.item.name,
                            cloudSessionToken = info.sessionToken
                        )
                    )
                }
            )
        }

        forkPageComposable(Screen.LiveTv.route) {
            com.nuvio.tv.livetv.ui.LiveTvGuideScreen(
                // Only these sit on top of the guide and come back to it; anywhere else counts as leaving Live TV.
                leftLiveTv = {
                    navController.currentDestination?.route !in setOf(
                        Screen.LiveTvPlayer.route, Screen.Settings.route, Screen.Recordings.route,
                        Screen.LiveTvMultiview.route, Screen.SportsMultiview.route, Screen.Search.route
                    )
                },
                onOpenFullscreen = {
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                // Settings › Live TV, over the guide (Back comes back to it).
                onOpenSettings = {
                    com.nuvio.tv.launcher.SettingsCategoryLaunch.openOver(navController, com.nuvio.tv.ui.screens.settings.SettingsCategory.LIVE_TV)
                },
                // Recordings opens from the guide now (Back comes back to the guide).
                onOpenRecordings = { navController.navigate(Screen.Recordings.route) { launchSingleTop = true } },
                onOpenMultiview = { navController.navigate(Screen.LiveTvMultiview.route) { launchSingleTop = true } },
                onOpenSportsMultiview = { panes, channelKey ->
                    com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(panes, channelKey)
                    navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                },
                onFindInNuvio = {
                    // Back from search returns to the guide.
                    navController.navigate(Screen.Search.route) { launchSingleTop = true }
                },
                onOpenNuvioTitle = { t ->
                    // The show's page in Nuvio (on its episode when the guide gives it); Back returns to the guide.
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = t.id,
                            itemType = t.type,
                            addonBaseUrl = t.addonBaseUrl,
                            returnFocusSeason = t.season,
                            returnFocusEpisode = t.episode
                        )
                    ) { launchSingleTop = true }
                },
                onReturnToSports = {
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // Full screen, the Games list: the game you're watching on its Sports page (the
                // picture carries on in the page's window); Back there goes back to full screen.
                onOpenSportsGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN, "Live TV")
                    )
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                // A recording played full screen: Back goes to the screen it was picked on.
                onReturnTo = { route ->
                    if (!navController.popBackStack(route, inclusive = false)) {
                        navController.navigate(route) { launchSingleTop = true }
                    }
                }
            )
        }

        forkPageComposable(Screen.Recordings.route) {
            // Recorded shows, played full screen in Live TV's own player (its seek
            // bar, 30 s skips); Back comes back here.
            RecordingsRoute(navController, Screen.Recordings.route)
        }

        // The same page opened from a Home row card: not a menu page, so Back returns to Home.
        composable(Screen.RecordingsOpened.route) {
            RecordingsRoute(navController, Screen.RecordingsOpened.route)
        }

        composable(Screen.YouTube.route) {
            // Browse and search, played in Nuvio's own player.
            com.nuvio.tv.youtube.YouTubeScreen(
                onOpenSettings = {
                    com.nuvio.tv.launcher.SettingsCategoryLaunch.openOver(navController, com.nuvio.tv.ui.screens.settings.SettingsCategory.YOUTUBE)
                },
                onPlay = { item -> navController.navigate(youtubeStartRoute(item)) }
            )
        }

        composable(Screen.Music.route) {
            // YouTube Music browsing and the audio-first player. Left opens Nuvio's menu over Music's own rail.
            // With the classic menu, Music moves aside for its rail, as the Live TV pages do.
            Box(modifier = Modifier.padding(start = com.nuvio.tv.LocalForkPageInset.current)) {
                com.nuvio.tv.music.MusicScreen()
            }
        }

        // Every app installed on the TV.
        rootComposable(Screen.Apps.route) {
            com.nuvio.tv.ui.screens.apps.AppsScreen()
        }

        composable(Screen.RecordingSettings.route) {
            com.nuvio.tv.ui.screens.settings.RecordingSettingsScreen()
        }

        forkPageComposable(Screen.Calendar.route) {
            // When your shows' new episodes and your movies come out.
            com.nuvio.tv.livetv.calendar.CalendarScreen(
                onOpenDetail = { id, type, addonBaseUrl, season, episode ->
                    navController.navigate(
                        Screen.Detail.createRoute(
                            itemId = id,
                            itemType = type,
                            addonBaseUrl = addonBaseUrl,
                            returnFocusSeason = season,
                            returnFocusEpisode = episode,
                            returnFocusAllowSeasonAdvance = false
                        )
                    )
                },
                onFindSources = { e ->
                    val videoId = e.videoId
                    if (videoId != null) {
                        navController.navigate(
                            Screen.Stream.createRoute(
                                videoId = videoId,
                                contentType = "series",
                                title = e.title,
                                poster = e.poster,
                                backdrop = e.background,
                                season = e.season,
                                episode = e.episode,
                                episodeName = e.episodeTitle,
                                contentId = e.contentId,
                                contentName = e.title,
                                runtime = e.runtimeMin
                            )
                        )
                    }
                },
                onOpenLive = { com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController) },
                onPlayRecording = { _, _, _, recordingId ->
                    // Like Recordings: full screen in Live TV's player; Back comes back here.
                    com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, false, Screen.Calendar.route)
                    navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
                },
                onOpenGame = { id ->
                    // Back on the game comes back here (the Calendar, where you were), not to the
                    // Sports hub.
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.Calendar.route, "Calendar")
                    )
                    // Like picking Sports in the menu: the Calendar keeps its own place, and picking
                    // Calendar in the menu afterwards opens the Calendar (not Sports again).
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            )
        }

        forkPageComposable(Screen.Sports.route) { sportsEntry ->
            // A Sports page that isn't the one on screen (left behind by a page switch that got
            // cut short) stays drawn and working out of sight, a second copy alongside the real one,
            // until Sports is picked again. Once it's been off screen longer than a page fade, it's
            // closed (its lists, video window and timers with it).
            val currentEntry by navController.currentBackStackEntryAsState()
            val onScreen = currentEntry?.id == sportsEntry.id
            var sportsShown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
            androidx.compose.runtime.LaunchedEffect(onScreen) {
                if (onScreen) sportsShown = true
                else {
                    kotlinx.coroutines.delay(1_500)
                    if (sportsShown) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sports: an extra copy of the page was left open off screen; closed it")
                    sportsShown = false
                }
            }
            // The Sports page (scores, schedules, which of your channels show each game).
            if (sportsShown) com.nuvio.tv.livetv.sports.SportsScreen(
                onOpenLive = { com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController) },
                onOpenMultiview = { channelKey ->
                    com.nuvio.tv.livetv.sports.SportsWatchLaunch.request(2, channelKey)
                    navController.navigate(Screen.SportsMultiview.route) { launchSingleTop = true }
                },
                // Back on a game opened from another page: that page again, as it was (like
                // picking it in the side menu).
                onReturnTo = { route ->
                    if (route == com.nuvio.tv.livetv.sports.SportsLaunch.LIVE_FULLSCREEN) {
                        // Opened from full screen (the Games list): back to full screen.
                        com.nuvio.tv.livetv.sports.openLiveTvFullscreen(navController)
                    } else if (route == Screen.LiveTvMultiview.route || route == Screen.SportsMultiview.route) {
                        // Multiview is still under this page: go back to it, the pages beneath stay as they were.
                        if (!navController.popBackStack(route, inclusive = false)) {
                            runCatching { navController.navigate(route) { launchSingleTop = true } }
                        }
                    } else runCatching {
                        navController.navigate(route) {
                            popUpTo(navController.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                }
            )
        }

        forkPageComposable(Screen.OnDemand.route) {
            // On Demand in Nuvio's own home layout (Classic, Grid or Modern, as set
            // for Home), with every layout option taken from Home itself.
            // Home's settings, read safely: Home may not be in the history (it's removed when the
            // side menu switches pages and a profile picker is the start), and a removed Home
            // must never be touched (that crashed the app, often on Back). Looked up afresh each
            // time, used only while alive; otherwise the last settings Home had are used.
            val homeEntry = runCatching { navController.getBackStackEntry(Screen.Home.route) }.getOrNull()
                ?.takeIf { it.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.CREATED) }
            val homeVm: com.nuvio.tv.ui.screens.home.HomeViewModel? = homeEntry?.let { androidx.hilt.navigation.compose.hiltViewModel(it) }
            // Only Home's settings (layout, poster size…), not its rows: Home loading or updating
            // its own rows in the background must not rebuild this page.
            val homeSettingsFlow = androidx.compose.runtime.remember(homeVm) {
                homeVm?.uiState?.map { it.settingsOnly() }?.distinctUntilChanged()
            }
            val homeSettings = homeSettingsFlow?.collectAsStateWithLifecycle(initialValue = null)?.value
                ?.also { com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last = it }
                ?: com.nuvio.tv.livetv.ondemand.OnDemandHomeSettings.last?.settingsOnly()
            com.nuvio.tv.livetv.ondemand.OnDemandHomeScreen(
                onOpenDownloads = { navController.navigate(Screen.PlaylistDownloads.route) },
                homeSettings = homeSettings,
                onOpenDetail = { itemId, itemType, addonBaseUrl, onDemandUid ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                    navController.currentBackStackEntry?.savedStateHandle?.set(
                        com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, onDemandUid
                    )
                },
                onPlay = { url, title, type, poster, contentId, contentName, season, episode, episodeName ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = title,
                            // A blank id (adult titles): played without saving its place.
                            contentId = contentId.ifBlank { null },
                            contentType = type,
                            contentName = contentName,
                            poster = poster,
                            videoId = if (contentId.isBlank()) null else if (type == "series" && season != null && episode != null) "$contentId:$season:$episode" else contentId,
                            season = season,
                            episode = episode,
                            episodeTitle = episodeName,
                            addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME
                        )
                    )
                },
                // Search goes to Nuvio's own search (results open the usual details page, where
                // your provider's copies are offered too).
                onOpenSearch = {
                    // What this search shows is set for On Demand in Live TV settings.
                    com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.ON_DEMAND
                    navController.navigate(Screen.Search.route) { launchSingleTop = true }
                }
            )
        }

        composable(Screen.LiveTvMultiview.route) {
            com.nuvio.tv.livetv.multiview.MultiviewScreen(
                onBack = { navController.popBackStack() },
                onOpenGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.LiveTvMultiview.route, "Multiview")
                    )
                    navController.navigate(Screen.Sports.route) { launchSingleTop = true }
                }
            )
        }

        composable(Screen.SportsMultiview.route) {
            // Opened from the Sports hub: Back goes back to the hub. Opened from Live TV: Back
            // goes to the single screen with the focused channel.
            val fromSportsHub = androidx.compose.runtime.remember {
                navController.previousBackStackEntry?.destination?.route == Screen.Sports.route
            }
            com.nuvio.tv.livetv.multiview.MultiviewScreen(
                onBack = { navController.popBackStack() },
                startOnSports = true,
                returnToSingle = !fromSportsHub,
                onOpenGame = { id ->
                    com.nuvio.tv.livetv.sports.SportsLaunch.openEvent(
                        id, com.nuvio.tv.livetv.sports.SportsLaunch.Origin(Screen.SportsMultiview.route, "Multiview")
                    )
                    navController.navigate(Screen.Sports.route) { launchSingleTop = true }
                },
                onSingle = {
                    // Return directly to the guide. Restoring its saved stack can resurrect a
                    // previous Multiview child that would release the incoming single player.
                    if (!navController.popBackStack(Screen.LiveTv.route, inclusive = false)) {
                        navController.navigate(Screen.LiveTv.route) {
                            popUpTo(Screen.SportsMultiview.route) { inclusive = true }
                            launchSingleTop = true
                            restoreState = false
                        }
                    }
                },
            )
        }

        composable(Screen.LiveTvPlayer.route) {
            // Full screen now happens inside the guide (one video view that just
            // grows), so this route hands over to the guide in full screen.
            androidx.compose.runtime.LaunchedEffect(Unit) {
                com.nuvio.tv.livetv.ui.LiveTvFullscreen.request()
                if (!navController.popBackStack(Screen.LiveTv.route, inclusive = false)) {
                    navController.navigate(Screen.LiveTv.route) {
                        popUpTo(Screen.LiveTvPlayer.route) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }



        composable(Screen.Match.route) {
            com.nuvio.tv.ui.screens.match.NotflixMatchScreen(onBackPress = { navController.popBackStack() })
        }

        rootComposable(Screen.Settings.route) { entry ->
            val collectionReturnToken by entry.savedStateHandle.getStateFlow("notflixCollectionReturnToken", 0).collectAsState()
            val notflixDestination by entry.savedStateHandle.getStateFlow<String?>(NotflixSettingsEntry.DESTINATION, null).collectAsState()
            SettingsScreen(
                initialNotflixIntegrations = NotflixSettingsEntry.isNotflixIntegrationsRequested(entry.savedStateHandle),
                initialNotflixDestination = notflixDestination,
                onNavigateToCollections = { navController.navigate(Screen.Collections.route) },
                collectionManagerReturnToken = collectionReturnToken,
                showBuiltInHeader = !hideBuiltInHeaders,
                onNavigateToSportsTeams = {
                    com.nuvio.tv.livetv.sports.SportsLaunch.openPicker()
                    navController.navigate(Screen.Sports.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                    }
                },
                onNavigateToAddons = { navController.navigate(Screen.AddonManager.route) },
                onNavigateToPlugins = { navController.navigate(Screen.Plugins.route) },
                onNavigateToCatalogOrder = { navController.navigate(Screen.CatalogOrder.route) },
                onNavigateToCollections = { navController.navigate(Screen.Collections.route) },
                onNavigateToAuthQrSignIn = { navController.navigate(Screen.AuthQrSignIn.route) },
                onNavigateToManageProfiles = { navController.navigate(Screen.ManageProfiles.route) },
                onNavigateToSupportersContributors = {
                    navController.navigate(Screen.SupportersContributors.route)
                },
                onNavigateToLicensesAttributions = {
                    navController.navigate(Screen.LicensesAttributions.route)
                },
                onNavigateToWatchParty = { navController.navigate(Screen.WatchParty.createRoute()) }
            )
        }

        composable(
            route = Screen.WatchParty.route,
            arguments = listOf(
                navArgument("code") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            PartyScreen(
                initialCode = backStackEntry.arguments?.getString("code").orEmpty(),
                onBackPress = { navController.popBackStack() },
                onWatch = ::openPartyMedia
            )
        }

        composable(Screen.ManageProfiles.route) {
            ProfileSelectionScreen(
                onProfileSelected = {},
                notflixSkin = LocalNotflixPresentation.current.active,
                screenMode = ProfileSelectionMode.Management,
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.Tracking.route) {
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.Tracking.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.ACCOUNTS)
            else
            TrackingSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.TmdbSettings.route) {
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.TmdbSettings.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.TMDB_OPTIONS)
            else
            TmdbSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.ThemeSettings.route) { entry ->
            val collectionReturnToken by entry.savedStateHandle.getStateFlow("notflixCollectionReturnToken", 0).collectAsState()
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.ThemeSettings.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.HOME)
            else
            ThemeSettingsScreen(
                onNavigateToCollections = { navController.navigate(Screen.Collections.route) },
                collectionManagerReturnToken = collectionReturnToken,
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.PlaybackSettings.route) {
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.PlaybackSettings.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.PLAYBACK)
            else
            PlaybackSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(Screen.About.route) {
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.About.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.ABOUT)
            else
            AboutScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToSupportersContributors = {
                    navController.navigate(Screen.SupportersContributors.route)
                },
                onNavigateToLicensesAttributions = {
                    navController.navigate(Screen.LicensesAttributions.route)
                }
            )
        }

        if (AppFeaturePolicy.supportNuvioEnabled) {
            composable(Screen.SupportersContributors.route) {
                SupportersContributorsScreen(
                    onBackPress = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.LicensesAttributions.route) {
            LicensesAttributionsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        addonManagerDestinations(navController, showBuiltInHeader = !hideBuiltInHeaders)

        composable(Screen.Collections.route) { entry ->
            val creatorOrigin = androidx.compose.runtime.remember(entry) {
                navController.previousBackStackEntry?.destination?.route.let {
                    it == Screen.Settings.route || it == Screen.ThemeSettings.route
                }
            }
            val leaveCollections: () -> Unit = {
                navController.previousBackStackEntry?.takeIf {
                    it.destination.route == Screen.Settings.route || it.destination.route == Screen.ThemeSettings.route
                }?.savedStateHandle?.let { saved ->
                    saved["notflixCollectionReturnToken"] = (saved.get<Int>("notflixCollectionReturnToken") ?: 0) + 1
                }
                navController.popBackStack()
            }
            // The official manager leaves hardware Back to its host. Only the creator's origin
            // needs this result; nested dialog handlers retain priority and other origins stay official.
            androidx.activity.compose.BackHandler(enabled = creatorOrigin) { leaveCollections() }
            com.nuvio.tv.ui.screens.collection.CollectionManagementScreen(
                onNavigateToEditor = { collectionId ->
                    navController.navigate(Screen.CollectionEditor.createRoute(collectionId))
                },
                onBack = leaveCollections
            )
        }

        composable(
            route = Screen.CollectionEditor.route,
            arguments = listOf(
                navArgument("collectionId") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) {
            com.nuvio.tv.ui.screens.collection.CollectionEditorScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.FolderDetail.route,
            arguments = listOf(
                navArgument("collectionId") { type = NavType.StringType },
                navArgument("folderId") { type = NavType.StringType }
            )
        ) {
            com.nuvio.tv.ui.screens.collection.FolderDetailScreen(
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    val heroBackdrop = HeroBackdropState.consumeAndClear()
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl, heroBackdropUrl = heroBackdrop))
                },
                onNavigateToPlay = { itemId, itemType, addonBaseUrl, manual ->
                    // M63: mismo camino de reproducción que el botón Reproducir de Inicio.
                    navController.navigate(
                        com.nuvio.tv.ui.screens.home.notflixBillboardPlayRoute(
                            itemId, itemType, addonBaseUrl, manual,
                            backdrop = HeroBackdropState.consumeAndClear()
                        )
                    ) { launchSingleTop = true }
                },
                onBack = { navController.popBackStack() }
            )
        }

        if (AppFeaturePolicy.pluginsEnabled) {
            composable(Screen.Plugins.route) {
                PluginScreen(
                    onBackPress = { navController.popBackStack() }
                )
            }
        }

        composable(Screen.Account.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() },
                notflixSkin = LocalNotflixPresentation.current.active
            )
        }

        composable(Screen.AuthSignIn.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() },
                notflixSkin = LocalNotflixPresentation.current.active
            )
        }

        composable(Screen.AuthQrSignIn.route) {
            AuthQrSignInScreen(
                onBackPress = { navController.popBackStack() },
                notflixSkin = LocalNotflixPresentation.current.active
            )
        }

        composable(Screen.LayoutSettings.route) {
            if (LocalNotflixPresentation.current.active) com.nuvio.tv.ui.screens.settings.RedirectNotflixSettings(
                navController, Screen.LayoutSettings.route, com.nuvio.tv.ui.screens.settings.NotflixSettingsPage.HOME_ADVANCED)
            else
            LayoutSettingsScreen(
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CatalogSeeAll.route,
            arguments = listOf(
                navArgument("catalogId") { type = NavType.StringType },
                navArgument("addonId") { type = NavType.StringType },
                navArgument("type") { type = NavType.StringType },
                navArgument("fromSearch") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val catalogId = backStackEntry.arguments?.getString("catalogId") ?: ""
            val addonId = backStackEntry.arguments?.getString("addonId") ?: ""
            val type = backStackEntry.arguments?.getString("type") ?: ""
            val fromSearch = backStackEntry.arguments?.getBoolean("fromSearch") ?: false
            if (ServerCatalog.isServerAddonId(addonId) && !fromSearch) {
                ServerCatalogDestination(navController, backStackEntry)
                return@composable
            }

            // When coming from search, get the SearchViewModel from the Search back stack entry
            // so we share the same data (existing results + pagination)
            val searchBackStackEntry = androidx.compose.runtime.remember(fromSearch) {
                if (fromSearch) {
                    try { navController.getBackStackEntry(Screen.Search.route) } catch (_: Exception) { null }
                } else null
            }
            val searchViewModel: com.nuvio.tv.ui.screens.search.SearchViewModel? =
                if (searchBackStackEntry != null) {
                    androidx.hilt.navigation.compose.hiltViewModel<com.nuvio.tv.ui.screens.search.SearchViewModel>(searchBackStackEntry)
                } else null
            val homeBackStackEntry = androidx.compose.runtime.remember {
                try { navController.getBackStackEntry(Screen.Home.route) } catch (_: Exception) { null }
            }
            val homeViewModel: com.nuvio.tv.ui.screens.home.HomeViewModel =
                if (homeBackStackEntry != null) {
                    androidx.hilt.navigation.compose.hiltViewModel(homeBackStackEntry)
                } else {
                    androidx.hilt.navigation.compose.hiltViewModel(backStackEntry)
                }

            CatalogSeeAllScreen(
                catalogId = catalogId,
                addonId = addonId,
                type = type,
                searchViewModel = searchViewModel,
                viewModel = homeViewModel,
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                },
                onNavigateToPlay = { itemId, itemType, addonBaseUrl, manual ->
                    // M63: mismo camino de reproducción que el botón Reproducir del Inicio.
                    navController.navigate(
                        com.nuvio.tv.ui.screens.home.notflixBillboardPlayRoute(itemId, itemType, addonBaseUrl, manual)
                    ) { launchSingleTop = true }
                },
                onBackPress = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.CastDetail.route,
            arguments = listOf(
                navArgument("personId") { type = NavType.StringType },
                navArgument("personName") { type = NavType.StringType },
                navArgument("preferCrew") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) {
            CastDetailScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                }
            )
        }

        composable(
            route = Screen.TmdbEntityBrowse.route,
            arguments = listOf(
                navArgument("entityKind") { type = NavType.StringType },
                navArgument("entityId") { type = NavType.IntType },
                navArgument("entityName") { type = NavType.StringType },
                navArgument("sourceType") {
                    type = NavType.StringType
                    defaultValue = "tv"
                }
            )
        ) {
            TmdbEntityBrowseScreen(
                onBackPress = { navController.popBackStack() },
                onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                    navController.navigate(Screen.Detail.createRoute(itemId, itemType, addonBaseUrl))
                }
            )
        }
    }
}
