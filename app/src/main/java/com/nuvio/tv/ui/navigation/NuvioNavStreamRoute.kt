package com.nuvio.tv.ui.navigation

import kotlinx.coroutines.launch
import com.nuvio.tv.ui.theme.NuvioMotion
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
import androidx.compose.runtime.getValue
import com.nuvio.tv.livetv.ondemand.settingsOnly
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import com.nuvio.tv.mobile.mobilePage as composable // A phone's pages leave room for the bottom bar
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.ui.screens.CatalogSeeAllScreen
import com.nuvio.tv.ui.screens.ExperienceModeSelectionScreen
import com.nuvio.tv.ui.screens.LayoutSelectionScreen
import com.nuvio.tv.ui.screens.detail.MetaDetailsScreen
import com.nuvio.tv.ui.screens.detail.EpisodeDownloadChooser
import com.nuvio.tv.ui.screens.home.HomeScreen
import com.nuvio.tv.ui.screens.addon.AddonManagerScreen
import com.nuvio.tv.ui.screens.addon.CatalogOrderScreen
import com.nuvio.tv.ui.screens.library.LibraryScreen
import com.nuvio.tv.ui.screens.player.PlayerExitReason
import com.nuvio.tv.ui.screens.player.PlayerScreen
import com.nuvio.tv.ui.screens.player.PostPlayRecommendation
import com.nuvio.tv.ui.screens.player.playerBackOpensCurrentEpisodeStreams
import com.nuvio.tv.ui.screens.party.PartyScreen
import com.nuvio.tv.ui.screens.plugin.PluginScreen
import com.nuvio.tv.ui.screens.search.SearchScreen
import com.nuvio.tv.ui.screens.settings.AboutScreen
import com.nuvio.tv.ui.screens.settings.LayoutSettingsScreen
import com.nuvio.tv.ui.screens.settings.LicensesAttributionsScreen
import com.nuvio.tv.ui.screens.settings.PlaybackSettingsScreen
import com.nuvio.tv.ui.screens.settings.SettingsScreen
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

/** The Stream (source picker) route, split out of NuvioNavHost.kt. */
internal fun NavGraphBuilder.streamDestination(navController: NavHostController) {
    composable(
        route = Screen.Stream.route,
        arguments = listOf(
            navArgument("videoId") { type = NavType.StringType },
            navArgument("contentType") { type = NavType.StringType },
            navArgument("title") {
                type = NavType.StringType
                nullable = true
            },
            navArgument("poster") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("backdrop") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("logo") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("season") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("episode") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("episodeName") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("genres") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("year") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentName") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("runtime") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("downloadSelection") {
                type = NavType.StringType
                defaultValue = "false"
            },
            navArgument("manualSelection") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("returnToDetailOnBack") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("returnToHomeOnBack") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("startFromBeginning") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("contentLanguage") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("profileId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("downloadMode") {
                type = NavType.StringType
                defaultValue = "false"
            },
            navArgument("pickForMe") {
                type = NavType.StringType
                defaultValue = "false"
            }
        )
    ) { backStackEntry ->
        val streamArgs = backStackEntry.arguments
        val streamSavedState = backStackEntry.savedStateHandle
        val restoreSourceSelection by streamSavedState.getStateFlow(
            SOURCE_SELECTION_RESTORE_STATE_KEY, false
        ).collectAsState()
        val returnToDetailOnBack = streamArgs
            ?.getString("returnToDetailOnBack")
            ?.toBooleanStrictOrNull() == true
        val returnToHomeOnBack = streamArgs
            ?.getString("returnToHomeOnBack")
            ?.toBooleanStrictOrNull() == true
        val startFromBeginning = streamArgs
            ?.getString("startFromBeginning")
            ?.toBooleanStrictOrNull() == true
        val downloadMode = streamArgs?.getString("downloadMode")?.toBooleanStrictOrNull() == true
        val downloadSelection = streamArgs?.getString("downloadSelection") == "true"
        StreamScreen(
            onNavigateToAddons = { navController.navigate(Screen.AddonManager.route) },
            downloadSelection = downloadSelection,
            startFromBeginning = startFromBeginning,
            restoreSourceSelection = restoreSourceSelection,
            onSourceSelectionRestoreHandled = {
                streamSavedState[SOURCE_SELECTION_RESTORE_STATE_KEY] = false
            },
            onBackPress = onBackPress@{
                com.nuvio.tv.livetv.lists.ListChannelSourcePage.cancel() // Fork: a list channel keeps its source
                if (downloadMode || downloadSelection) {
                    navController.popBackStack()
                    return@onBackPress
                }
                val streamContentType = streamArgs?.getString("contentType").orEmpty()
                val streamContentId = streamArgs?.getString("contentId").orEmpty()
                val season = streamArgs?.getString("season")?.toIntOrNull()
                val episode = streamArgs?.getString("episode")?.toIntOrNull()
                if (streamContentType.equals("series", ignoreCase = true) && streamContentId.isNotBlank()) {
                    val detailEntry = runCatching { navController.getBackStackEntry(Screen.Detail.route) }.getOrNull()
                    if (detailEntry != null) {
                        detailEntry.savedStateHandle["returnFocusSeason"] = season
                        detailEntry.savedStateHandle["returnFocusEpisode"] = episode
                        detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = false
                        navController.popBackStack(Screen.Detail.route, inclusive = false)
                    } else {
                        navController.navigate(
                            Screen.Detail.createRoute(
                                itemId = streamContentId,
                                itemType = streamContentType,
                                addonBaseUrl = null,
                                returnFocusSeason = season,
                                returnFocusEpisode = episode,
                                returnFocusAllowSeasonAdvance = false,
                                returnToHomeOnBack = returnToHomeOnBack,
                                heroBackdropUrl = streamArgs?.getString("backdrop")
                            )
                        ) {
                            popUpTo(Screen.Stream.route) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                } else {
                    navController.popBackStack()
                }
            },
            onStreamSelected = onStreamSelected@{ playbackInfo ->
                // Fork: chosen for a Live TV list channel (ListChannelSourcePage.kt): back to the channel, which plays it
                if (com.nuvio.tv.livetv.lists.ListChannelSourcePage.take(playbackInfo.url, playbackInfo.headers)) {
                    com.nuvio.tv.livetv.ui.LiveTvFullscreen.request()
                    navController.popBackStack()
                    return@onStreamSelected
                }
                val streamUrl = playbackInfo.url
                    ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                streamUrl?.let { url ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = playbackInfo.title,
                            streamName = playbackInfo.streamName,
                            year = playbackInfo.year,
                            headers = playbackInfo.headers,
                            contentId = playbackInfo.contentId,
                            contentType = playbackInfo.contentType,
                            contentName = playbackInfo.contentName,
                            poster = playbackInfo.poster,
                            backdrop = playbackInfo.backdrop,
                            logo = playbackInfo.logo,
                            videoId = playbackInfo.videoId,
                            season = playbackInfo.season,
                            episode = playbackInfo.episode,
                            episodeTitle = playbackInfo.episodeTitle,
                            bingeGroup = playbackInfo.bingeGroup,
                            autoPlayNav = false,
                            returnToDetailOnBack = returnToDetailOnBack,
                            returnToHomeOnBack = returnToHomeOnBack,
                            filename = playbackInfo.filename,
                            videoHash = playbackInfo.videoHash,
                            videoSize = playbackInfo.videoSize,
                            startFromBeginning = startFromBeginning,
                            addonName = playbackInfo.addonName,
                            addonLogo = playbackInfo.addonLogo,
                            streamDescription = playbackInfo.streamDescription,
                            infoHash = playbackInfo.infoHash,
                            fileIdx = playbackInfo.fileIdx,
                            sources = playbackInfo.sources,
                            contentLanguage = playbackInfo.contentLanguage,
                            profileId = playbackInfo.profileId,
                            audioDelayMs = playbackInfo.audioDelayMs,
                            audioDelayLanguage = playbackInfo.audioDelayLanguage,
                            clearKeys = playbackInfo.clearKeys,
                            streamType = playbackInfo.streamType,
                            autoPlayAudioLanguage = playbackInfo.autoPlayAudioLanguage
                        )
                    )
                }
            },
            onAutoPlayResolved = onAutoPlayResolved@{ playbackInfo ->
                if (com.nuvio.tv.livetv.lists.ListChannelSourcePage.take(playbackInfo.url, playbackInfo.headers)) { // Fork: as above
                    com.nuvio.tv.livetv.ui.LiveTvFullscreen.request()
                    navController.popBackStack()
                    return@onAutoPlayResolved
                }
                val autoPlayUrl = playbackInfo.url
                    ?: if (playbackInfo.isTorrent) "torrent://${playbackInfo.infoHash}" else null
                autoPlayUrl?.let { url ->
                    navController.navigate(
                        Screen.Player.createRoute(
                            streamUrl = url,
                            title = playbackInfo.title,
                            streamName = playbackInfo.streamName,
                            year = playbackInfo.year,
                            headers = playbackInfo.headers,
                            contentId = playbackInfo.contentId,
                            contentType = playbackInfo.contentType,
                            contentName = playbackInfo.contentName,
                            poster = playbackInfo.poster,
                            backdrop = playbackInfo.backdrop,
                            logo = playbackInfo.logo,
                            videoId = playbackInfo.videoId,
                            season = playbackInfo.season,
                            episode = playbackInfo.episode,
                            episodeTitle = playbackInfo.episodeTitle,
                            bingeGroup = playbackInfo.bingeGroup,
                            autoPlayNav = true,
                            returnToDetailOnBack = returnToDetailOnBack,
                            returnToHomeOnBack = returnToHomeOnBack,
                            filename = playbackInfo.filename,
                            videoHash = playbackInfo.videoHash,
                            videoSize = playbackInfo.videoSize,
                            startFromBeginning = startFromBeginning,
                            addonName = playbackInfo.addonName,
                            addonLogo = playbackInfo.addonLogo,
                            streamDescription = playbackInfo.streamDescription,
                            infoHash = playbackInfo.infoHash,
                            fileIdx = playbackInfo.fileIdx,
                            sources = playbackInfo.sources,
                            contentLanguage = playbackInfo.contentLanguage,
                            profileId = playbackInfo.profileId,
                            audioDelayMs = playbackInfo.audioDelayMs,
                            audioDelayLanguage = playbackInfo.audioDelayLanguage,
                            clearKeys = playbackInfo.clearKeys,
                            fromLinkCache = playbackInfo.fromLinkCache,
                            streamType = playbackInfo.streamType,
                            autoPlayAudioLanguage = playbackInfo.autoPlayAudioLanguage
                        )
                    ) {
                        popUpTo(Screen.Stream.route) { inclusive = true }
                    }
                }
            }
        )
    }
}
