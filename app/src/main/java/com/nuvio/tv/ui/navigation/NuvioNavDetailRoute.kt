package com.nuvio.tv.ui.navigation

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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

/** The Detail route, split out of NuvioNavHost.kt to keep that file under the line limit. */
internal fun NavGraphBuilder.detailDestination(navController: NavHostController, context: android.content.Context) {
    composable(
        route = Screen.Detail.route,
        arguments = listOf(
            navArgument("itemId") { type = NavType.StringType },
            navArgument("itemType") { type = NavType.StringType },
            navArgument("addonBaseUrl") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("returnFocusSeason") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("returnFocusEpisode") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("returnFocusAllowSeasonAdvance") {
                type = NavType.BoolType
                defaultValue = true
            },
            navArgument("returnToHomeOnBack") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("heroBackdropUrl") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("entryVideoId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("entrySeason") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("entryEpisode") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("playOnLoad") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("manualSelection") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("chooseDownloadEpisode") {
                type = NavType.StringType
                defaultValue = "false"
            }
        )
    ) { backStackEntry ->
        val detailArgs = backStackEntry.arguments
        if (ServerCatalog.isCollection(detailArgs?.getString("itemId"), detailArgs?.getString("itemType"))) {
            ServerCatalogDestination(navController, backStackEntry)
            return@composable
        }
        val savedState = backStackEntry.savedStateHandle
        val returnToHomeOnBack = detailArgs
            ?.getString("returnToHomeOnBack")
            ?.toBooleanStrictOrNull() == true
        val returnFocusSeason by savedState.getStateFlow(
            "returnFocusSeason", detailArgs?.getString("returnFocusSeason")?.toIntOrNull()
        ).collectAsState()
        val returnFocusEpisode by savedState.getStateFlow(
            "returnFocusEpisode", detailArgs?.getString("returnFocusEpisode")?.toIntOrNull()
        ).collectAsState()
        val returnFocusAllowSeasonAdvance by savedState.getStateFlow(
            "returnFocusAllowSeasonAdvance",
            detailArgs?.getBoolean("returnFocusAllowSeasonAdvance", true) ?: true
        ).collectAsState()
        val heroRestoreToken by savedState.getStateFlow(
            "heroRestoreToken", 0
        ).collectAsState()
        val heroBackdropUrl = detailArgs?.getString("heroBackdropUrl")?.takeIf { it.isNotBlank() }
        val playOnLoad = detailArgs?.getString("playOnLoad")?.toBooleanStrictOrNull() == true
        val manualSelection = detailArgs?.getString("manualSelection")?.toBooleanStrictOrNull() == true
        val onDemandScope = androidx.compose.runtime.rememberCoroutineScope()
        var onDemandVersions by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<List<com.nuvio.tv.livetv.ondemand.OnDemandRepository.Version>?>(null)
        }
        var onDemandPlayVersion by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<(String) -> Unit>({}) }
        onDemandVersions?.let { versions ->
            com.nuvio.tv.livetv.ondemand.OnDemandVersionPicker(
                versions = versions,
                onPick = { v -> onDemandVersions = null; onDemandPlayVersion(v.item.uid) },
                onDismiss = { onDemandVersions = null }
            )
        }
        val playlistUid by savedState.getStateFlow<String?>(
            com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY, null
        ).collectAsState()
        val playlistDownload = playlistUid?.let { uid ->
            com.nuvio.tv.livetv.ondemand.rememberMatchedDownloadAction(uid)
        }
        val download: (Meta, Video?) -> Unit = { meta, video ->
            if (playlistDownload != null) playlistDownload(video?.season, video?.episode)
            else navController.navigate(catalogDownloadRoute(meta, video))
        }
        if (detailArgs?.getString("chooseDownloadEpisode")?.toBooleanStrictOrNull() == true) {
            EpisodeDownloadChooser(onDismiss = { navController.popBackStack() }, onDownload = download)
            return@composable
        }
        val entryEpisodeFocus = DetailEntryEpisodeFocus.fromRouteArgs(
            videoId = detailArgs?.getString("entryVideoId"),
            season = detailArgs?.getString("entrySeason"),
            episode = detailArgs?.getString("entryEpisode")
        )
        DetailChildHost(parentNavController = navController) { childNav ->
        MetaDetailsScreen(
            onDownload = download,
            entryEpisodeFocus = entryEpisodeFocus,
            returnFocusSeason = returnFocusSeason,
            returnFocusEpisode = returnFocusEpisode,
            returnFocusAllowSeasonAdvance = returnFocusAllowSeasonAdvance,
            heroRestoreToken = heroRestoreToken,
            heroBackdropUrl = heroBackdropUrl,
            playOnLoad = playOnLoad,
            playOnLoadManually = manualSelection,
            onReturnFocusConsumed = {
                savedState["returnFocusSeason"] = null
                savedState["returnFocusEpisode"] = null
                savedState["returnFocusAllowSeasonAdvance"] = true
            },
            onBackPress = {
                if (returnToHomeOnBack) {
                    val popped = navController.popBackStack(Screen.Home.route, inclusive = false)
                    if (!popped) {
                        navController.navigate(Screen.Home.route) {
                            launchSingleTop = true
                        }
                    }
                } else {
                    navController.popBackStack()
                }
            },
            onNavigateToCastDetail = { personId, personName, preferCrew ->
                childNav.navigate(Screen.CastDetail.createRoute(personId, personName, preferCrew))
            },
            onNavigateToTmdbEntityBrowse = { entityKind, entityId, entityName, sourceType ->
                childNav.navigate(
                    Screen.TmdbEntityBrowse.createRoute(
                        entityKind = entityKind,
                        entityId = entityId,
                        entityName = entityName,
                        sourceType = sourceType
                    )
                )
            },
            onNavigateToDetail = { itemId, itemType, addonBaseUrl ->
                childNav.navigateNestedDetail(itemId, itemType, addonBaseUrl)
            },
            onPlayClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
              // Play shows every source, also for titles opened from On Demand.
              val onDemandUid = savedState.get<String>(com.nuvio.tv.livetv.ondemand.OnDemandPlay.KEY)
              val openStreams = {
                navController.navigate(
                    Screen.Stream.createRoute(
                        videoId = videoId,
                        contentType = contentType,
                        title = title,
                        poster = poster,
                        backdrop = backdrop,
                        logo = logo,
                        season = season,
                        episode = episode,
                        episodeName = episodeName,
                        genres = genres,
                        year = year,
                        contentId = contentId,
                        contentName = title,
                        runtime = runtime,
                        returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                        contentLanguage = contentLanguage
                    )
                )
              }
              fun playVersion(uid: String) = onDemandScope.launch {
                  val resolved = runCatching {
                      com.nuvio.tv.livetv.ondemand.OnDemandPlay.resolve(context, uid, season, episode)
                  }.getOrNull()
                  if (resolved == null) openStreams()
                  else navController.navigate(
                      Screen.Player.createRoute(
                          streamUrl = resolved.url,
                          title = resolved.title,
                          // Everything Nuvio needs to track progress, so it shows up in
                          // Continue Watching (and Trakt / watched marks) like any stream.
                          year = year,
                          contentId = contentId,
                          contentType = contentType,
                          contentName = title,
                          poster = poster ?: resolved.poster,
                          backdrop = backdrop,
                          logo = logo,
                          videoId = videoId,
                          season = season,
                          episode = episode,
                          episodeTitle = episodeName,
                          addonName = com.nuvio.tv.livetv.ondemand.OnDemandStreams.GROUP_NAME,
                          bingeGroup = com.nuvio.tv.livetv.ondemand.OnDemandStreams.BINGE_GROUP,
                          contentLanguage = contentLanguage
                      )
                  )
              }
              // Play shows every source (your addons, debrid and 📡 On Demand) unless "Play Straight
              // from My Provider" is on and the title was opened from On Demand.
              if (onDemandUid == null) openStreams() else onDemandScope.launch {
                  if (!com.nuvio.tv.livetv.ondemand.OnDemandPlay.playDirect(context)) {
                      openStreams()
                      return@launch
                  }
                  // Several copies (4K / HD, other providers): ask which one.
                  val versions = runCatching {
                      com.nuvio.tv.livetv.ondemand.OnDemandPlay.versions(context, onDemandUid)
                  }.getOrDefault(emptyList())
                  if (versions.size > 1) {
                      onDemandVersions = versions
                      onDemandPlayVersion = { uid -> playVersion(uid) }
                  } else playVersion(onDemandUid)
              }
            },
            onPlayManuallyClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
                navController.navigate(
                    Screen.Stream.createRoute(
                        videoId = videoId,
                        contentType = contentType,
                        title = title,
                        poster = poster,
                        backdrop = backdrop,
                        logo = logo,
                        season = season,
                        episode = episode,
                        episodeName = episodeName,
                        genres = genres,
                        year = year,
                        contentId = contentId,
                        contentName = title,
                        runtime = runtime,
                        manualSelection = true,
                        returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                        contentLanguage = contentLanguage
                    )
                )
            },
            onDownloadClick = navController::navigateToDetailDownload,
            onPlayStartFromBeginningClick = { videoId, contentType, contentId, title, poster, backdrop, logo, season, episode, episodeName, genres, year, runtime, contentLanguage ->
                navController.navigate(
                    Screen.Stream.createRoute(
                        videoId = videoId,
                        contentType = contentType,
                        title = title,
                        poster = poster,
                        backdrop = backdrop,
                        logo = logo,
                        season = season,
                        episode = episode,
                        episodeName = episodeName,
                        genres = genres,
                        year = year,
                        contentId = contentId,
                        contentName = title,
                        runtime = runtime,
                        startFromBeginning = true,
                        returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                        contentLanguage = contentLanguage
                    )
                )
            }
        )
        }
    }
}
