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
import com.nuvio.tv.music.MusicVideoSession
import kotlinx.coroutines.flow.first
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
import com.nuvio.tv.youtube.start
import com.nuvio.tv.youtube.openChannel
import com.nuvio.tv.youtube.playById
import com.nuvio.tv.youtube.playNext
import com.nuvio.tv.youtube.playPrevious
import com.nuvio.tv.youtube.playsFromPlaylist
import com.nuvio.tv.youtube.prefetchFirstContinueWatching

/** The Player route, split out of NuvioNavHost.kt. */
internal fun NavGraphBuilder.playerDestination(
    navController: NavHostController,
    discoverMixNav: com.nuvio.tv.ui.screens.discover.DiscoverMixNavViewModel,
    openPartyMedia: (PartyMedia) -> Unit
) {
    composable(
        route = Screen.Player.route,
        arguments = listOf(
            navArgument("streamUrl") { type = NavType.StringType },
            navArgument("title") {
                type = NavType.StringType
                nullable = true
            },
            navArgument("streamName") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("year") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("headers") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentType") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentName") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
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
            navArgument("videoId") {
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
            navArgument("episodeTitle") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("bingeGroup") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("autoPlayNav") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("fromLinkCache") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("streamType") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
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
            navArgument("filename") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("videoHash") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("videoSize") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("startFromBeginning") {
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("addonName") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("addonLogo") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("streamDescription") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("contentLanguage") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("cloudSessionToken") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("launchStartedAtMs") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("profileId") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("audioDelayMs") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("audioDelayLanguage") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("youtubeLive") { // nuTube
                type = NavType.StringType
                nullable = true
                defaultValue = "false"
            },
            navArgument("clearKeys") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument("autoPlayAudioLanguage") {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            }
        )
    ) { backStackEntry ->
        fun popBackToStream(): Boolean {
            val autoPlayNavigation = backStackEntry.arguments
                ?.getString("autoPlayNav")
                ?.toBooleanStrictOrNull() == true
            val restoreEntry = navController.previousBackStackEntry?.takeIf { previousEntry ->
                shouldArmSourceSelectionRestore(
                    autoPlayNavigation = autoPlayNavigation,
                    previousRoute = previousEntry.destination.route
                )
            }
            val returnedToStream = navController.popBackStack(Screen.Stream.route, inclusive = false)
            if (returnedToStream && restoreEntry != null) {
                restoreEntry.savedStateHandle[SOURCE_SELECTION_RESTORE_STATE_KEY] = true
            }
            return returnedToStream
        }

        fun navigateFromPostPlay(
            recommendation: PostPlayRecommendation,
            playOnLoad: Boolean,
            manualSelection: Boolean = false
        ) {
            val returnToHomeOnBack = backStackEntry.arguments
                ?.getString("returnToHomeOnBack")
                ?.toBooleanStrictOrNull() == true
            val playbackRootRoute = postPlayRecommendationPopUpRoute(
                navController.previousBackStackEntry?.destination?.route
            )
            navController.navigate(
                Screen.Detail.createRoute(
                    itemId = recommendation.id,
                    itemType = recommendation.contentType,
                    addonBaseUrl = recommendation.sourceAddonBaseUrl,
                    returnToHomeOnBack = returnToHomeOnBack,
                    heroBackdropUrl = recommendation.backdrop,
                    playOnLoad = playOnLoad,
                    manualSelection = manualSelection
                )
            ) {
                popUpTo(playbackRootRoute) { inclusive = true }
            }
        }

        // The YouTube page is still underneath the player, and its view model knows what plays next.
        val playerContext = androidx.compose.ui.platform.LocalContext.current
        val youtubeEntry: androidx.navigation.NavBackStackEntry? =
            runCatching { navController.getBackStackEntry(Screen.YouTube.route) }.getOrNull()
        val upNextVideoId = backStackEntry.arguments?.getString("contentId")
            ?.takeIf { com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(it) }
            ?.removePrefix(com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX)
        // The nuTube page's view model when it's underneath; otherwise (Continue Watching on Home)
        // the player's own, so the nuTube controls still work. Only for nuTube videos.
        val youtubeVm: com.nuvio.tv.youtube.YouTubeViewModel? = when {
            youtubeEntry != null -> androidx.hilt.navigation.compose.hiltViewModel<com.nuvio.tv.youtube.YouTubeViewModel>(youtubeEntry)
            upNextVideoId != null -> androidx.hilt.navigation.compose.hiltViewModel<com.nuvio.tv.youtube.YouTubeViewModel>()
            else -> null
        }
        // The same view model the player screen uses, so the card can follow the playback position.
        val upNextPlayerVm: com.nuvio.tv.ui.screens.player.PlayerViewModel =
            androidx.hilt.navigation.compose.hiltViewModel()

        val ytPlayerVm: com.nuvio.tv.youtube.YouTubePlayerViewModel = androidx.hilt.navigation.compose.hiltViewModel()

        val ytState by ytPlayerVm.state.collectAsState()
        // Know the channel and whether you're subscribed from the start, so the buttons are right.
        androidx.compose.runtime.LaunchedEffect(upNextVideoId) { upNextVideoId?.let { ytPlayerVm.load(it) } }
        // Say what a button did, whether or not the panel is open.
        androidx.compose.runtime.LaunchedEffect(ytState.message) {
            ytState.message?.let { message ->
                android.widget.Toast.makeText(playerContext, message, android.widget.Toast.LENGTH_SHORT).show()
                ytPlayerVm.clearMessage()
            }
        }

        // Live chat on or off, and the OK press that has just answered the "skip?" card.
        val chatOn = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        // A song's music video: Previous, Next and the end of the video follow Music's queue (MusicVideoSession).
        val musicVideo = androidx.compose.runtime.remember { MusicVideoSession.owns(upNextVideoId) }
        val repeat = androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(
                when {
                    !musicVideo -> com.nuvio.tv.youtube.NuTubeRepeat.initial(playerContext)
                    MusicVideoSession.repeatsOne -> com.nuvio.tv.youtube.NuTubeRepeat.ONE
                    else -> com.nuvio.tv.youtube.NuTubeRepeat.NEXT
                }
            )
        }
        fun moveMusicVideo(direction: Int, ended: Boolean, onNone: () -> Unit) = MusicVideoSession.move(
            direction, ended,
            onVideo = { video ->
                navController.navigate(musicVideoRoute(video)) { popUpTo(backStackEntry.destination.id) { inclusive = true } }
            },
            onLeave = { navController.popBackStack() },
            onNone = onNone
        )
        // The chat's look, and the settings panel that changes it while the chat is on screen.
        val chatAppearance = androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(com.nuvio.tv.youtube.loadChatAppearance(playerContext))
        }
        androidx.compose.runtime.LaunchedEffect(musicVideo) {
            if (!musicVideo) return@LaunchedEffect
            upNextPlayerVm.playbackTimeline.first { it.duration > 0 } // The player is there by then
            upNextPlayerVm.setRepeatOne(repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.ONE)
        }
        // Videos queued to play next (NuTubeQueue.kt), unless Stop After This Video was pressed here.
        val queued = com.nuvio.tv.youtube.rememberNuTubeQueue()
        val stopHere = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val downloadOpen = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val chatSettingsOn = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        // nuTube's "Are you still watching?": what OK on it does (plays the next video), while it's up.
        val stillWatching = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<(() -> Unit)?>(null) }
        val consumeConfirmUp = androidx.compose.runtime.remember { booleanArrayOf(false) }
        androidx.compose.runtime.DisposableEffect(upNextVideoId) {
            onDispose {
                SponsorBlockUi.clear()
                ytPlayerVm.stopChat()
            }
        }
        // nuTube carries on when you leave a video with Background Audio or Picture-in-Picture.
        com.nuvio.tv.youtube.NuTubeBackgroundPlayerHooks(backStackEntry.arguments, upNextVideoId, upNextPlayerVm) { ytState.info }

        // TV: the row of other videos under the player's buttons
        val moreVideos = androidx.compose.runtime.remember(ytState.related) { com.nuvio.tv.youtube.playerRowVideos(ytState.related) }
        val moreVideosRow = if (upNextVideoId == null || youtubeVm == null || musicVideo) null else com.nuvio.tv.youtube.NuTubePlayerRowSource(moreVideos, ytPlayerVm::loadRelated, ytState.relatedRows, ytPlayerVm::loadMoreRelated) { item ->
            youtubeVm.start(item, ytState.related) { picked ->
                navController.navigate(youtubeStartRoute(picked)) { popUpTo(backStackEntry.destination.id) { inclusive = true } }
            }
        }
        CompositionLocalProvider(com.nuvio.tv.youtube.LocalNuTubePlayerRow provides moreVideosRow) { PlayerScreen(
            previewKeyHook = hook@{ e ->
                val key = e.key
                val confirm = key == androidx.compose.ui.input.key.Key.DirectionCenter ||
                    key == androidx.compose.ui.input.key.Key.Enter ||
                    key == androidx.compose.ui.input.key.Key.NumPadEnter
                if (!confirm) return@hook false
                when {
                    e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && SponsorBlockUi.accept() -> {
                        consumeConfirmUp[0] = true
                        true
                    }
                    e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && consumeConfirmUp[0] -> {
                        consumeConfirmUp[0] = false
                        true
                    }
                    else -> false
                }
            },
            youtubeChatOn = chatOn.value,
            youtubeRepeat = repeat.value,
            onYouTubeLoop = if (upNextVideoId != null) ({
                repeat.value = repeat.value.next()
                stopHere.value = repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.STOP
                upNextPlayerVm.setRepeatOne(repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.ONE)
                // Play Next and Stop After are the Autoplay setting, kept for the next video as SmartTube keeps it.
                if (!musicVideo && repeat.value != com.nuvio.tv.youtube.NuTubeRepeat.ONE) {
                    com.nuvio.tv.youtube.YouTubeSettings.setAutoplayNext(playerContext, repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.NEXT)
                }
            }) else null,
            // Background audio or picture-in-picture: the player closes and the video carries on (once it has started).
            onYouTubeCarryOn = if (upNextVideoId != null) ({ mode ->
                if (upNextPlayerVm.playbackTimeline.value.duration > 0) {
                    // A music video's sound alone is its song: Music carries on with that, and its queue.
                    if (!musicVideo || mode == com.nuvio.tv.youtube.NuTubeBackground.CarryOn.WINDOW) {
                        MusicVideoSession.end()
                        com.nuvio.tv.youtube.NuTubeBackground.carryOnAs(mode)
                    }
                    navController.popBackStack()
                }
            }) else null,
            // Previous and Next are a playlist's, or Music's queue's: a single video has neither.
            onYouTubePrevious = if (musicVideo) ({
                moveMusicVideo(-1, ended = false) { toastNoVideo(playerContext, com.nuvio.tv.R.string.player_no_previous_video) }
            }) else if (upNextVideoId != null && youtubeVm?.playsFromPlaylist(upNextVideoId) == true) ({
                youtubeVm.playPrevious(
                    currentVideoId = upNextVideoId,
                    onReady = { v ->
                        navController.navigate(youtubePlayerRoute(v)) {
                            popUpTo(backStackEntry.destination.id) { inclusive = true }
                        }
                    },
                    onNone = { toastNoVideo(playerContext, com.nuvio.tv.R.string.player_no_previous_video) }
                )
            }) else null,
            onYouTubeNext = if (musicVideo) ({
                moveMusicVideo(1, ended = false) { toastNoVideo(playerContext, com.nuvio.tv.R.string.player_no_next_video) }
            }) else if (upNextVideoId != null && youtubeVm != null && (queued.any { it.videoId != upNextVideoId } || youtubeVm.playsFromPlaylist(upNextVideoId))) ({
                youtubeVm.playNext(
                    currentVideoId = upNextVideoId,
                    onReady = { v ->
                        navController.navigate(youtubePlayerRoute(v)) {
                            popUpTo(backStackEntry.destination.id) { inclusive = true }
                        }
                    },
                    onNone = { toastNoVideo(playerContext, com.nuvio.tv.R.string.player_no_next_video) }
                )
            }) else null,
            onYouTubeChat = if (ytState.info?.liveChatKey != null) ({
                if (!chatOn.value) {
                    // First press: show the chat and its settings together, so changes are visible.
                    chatOn.value = true
                    chatSettingsOn.value = true
                    ytPlayerVm.startChat()
                } else {
                    chatOn.value = false
                    chatSettingsOn.value = false
                    ytPlayerVm.stopChat()
                }
            }) else null,
            // The YouTube page has to be underneath for the panel and buttons to work.
            showYouTubeButton = upNextVideoId != null && youtubeVm != null,
            youtubeLive = ytState.info?.isLive == true,
            youtubeSubscribed = ytState.info?.subscribed == true,
            youtubeLiked = ytState.info?.liked == true,
            youtubeDisliked = ytState.info?.disliked == true,
            youtubeChannelImage = ytState.info?.authorImage,
            youtubeChannelName = ytState.info?.author,
            youtubeSubscribers = ytState.info?.subscribers,
            youtubeViewCount = ytState.info?.viewCount,
            youtubePublishedDate = ytState.info?.publishedDate,
            youtubeLikeCount = ytState.info?.likeCount,
            youtubeDislikeCount = ytState.info?.dislikeCount,
            onYouTubeSubscribe = if (upNextVideoId != null) ({ ytPlayerVm.toggleSubscribe() }) else null,
            onYouTubeLike = if (upNextVideoId != null) ({ ytPlayerVm.toggleLike() }) else null,
            onYouTubeDislike = if (upNextVideoId != null) ({ ytPlayerVm.toggleDislike() }) else null,
            onYouTubeComments = if (upNextVideoId != null) ({
                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnShowYouTubeComments)
            }) else null,
            onYouTubeSavePlaylist = if (upNextVideoId != null) ({
                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnShowYouTubePlaylists)
            }) else null,
            onYouTubeDownload = if (upNextVideoId != null && youtubeVm != null && ytState.info?.isLive != true) ({ downloadOpen.value = true }) else null,
            onYouTubeChannel = ytState.info?.channelId?.let { channel ->
                {
                    youtubeVm?.openChannel(channel, ytState.info?.author.orEmpty())
                    navController.popBackStack()
                }
            },
            onYouTubeHideChannel = if (upNextVideoId != null) ({ ytPlayerVm.toggleHideChannel() }) else null,
            youtubeChannelHidden = ytState.channelHidden,
            youtubeUprightPage = {
                if (upNextVideoId != null && youtubeVm != null) {
                    val playerUi by upNextPlayerVm.uiState.collectAsState()
                    val openChannel: (String, String) -> Unit = { id, name ->
                        youtubeVm.openChannel(id, name)
                        navController.popBackStack()
                    }
                    com.nuvio.tv.youtube.NuTubeUprightPage(
                        state = ytState,
                        fallbackTitle = playerUi.title,
                        actions = com.nuvio.tv.youtube.NuTubeUprightActions(
                            onLoadRelated = ytPlayerVm::loadRelated,
                            onLoadComments = { ytPlayerVm.loadComments() },
                            onChannel = { ytState.info?.let { info -> info.channelId?.let { openChannel(it, info.author) } } },
                            onSubscribe = ytPlayerVm::toggleSubscribe,
                            onLike = ytPlayerVm::toggleLike,
                            onDislike = ytPlayerVm::toggleDislike,
                            onComments = { upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnShowYouTubeComments) },
                            onSave = { upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnShowYouTubePlaylists) },
                            onDownload = if (ytState.info?.isLive != true) ({ downloadOpen.value = true }) else null,
                            onSeekTo = { upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSeekTo(it)) },
                            onPlay = { item ->
                                youtubeVm.start(item, ytState.related) { picked ->
                                    navController.navigate(youtubeStartRoute(picked)) {
                                        popUpTo(backStackEntry.destination.id) { inclusive = true }
                                    }
                                }
                            },
                            onOpenChannel = openChannel,
                        ),
                    )
                }
            },
            extraOverlay = {
                if (upNextVideoId != null && youtubeVm != null) {
                    val timeline by upNextPlayerVm.playbackTimeline.collectAsState()
                    val playerUi by upNextPlayerVm.uiState.collectAsState()
                    // The video's own chapters; set again once the stream is playing, in case it reset them.
                    androidx.compose.runtime.LaunchedEffect(ytState.info?.chapters, timeline.duration > 0) {
                        val chapters = ytState.info?.chapters.orEmpty()
                        if (chapters.isNotEmpty() && timeline.duration > 0) {
                            upNextPlayerVm.setExternalChapters(
                                chapters.map { (title, start) ->
                                    com.nuvio.tv.ui.screens.player.PlayerChapter(startMs = start, title = title)
                                }
                            )
                        }
                    }
                    YouTubeUpNext(
                        upNextVideoId,
                        youtubeVm,
                        timeline,
                        isLiveStream = ytState.info?.isLive == true,
                        looping = if (musicVideo) repeat.value != com.nuvio.tv.youtube.NuTubeRepeat.NEXT else stopHere.value || repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.ONE,
                        musicVideo = musicVideo,
                        nextSong = if (musicVideo) MusicVideoSession.nextSong else null
                    )
                    if (ytState.info?.isLive == true && (playerUi.showControls || !playerUi.isPlaying)) {
                        com.nuvio.tv.youtube.YouTubeLiveBadge(
                            androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopStart)
                        )
                    }
                    SponsorSkipCard()
                    stillWatching.value?.let { playNext ->
                        com.nuvio.tv.youtube.NuTubeStillWatchingDialog(
                            onKeepWatching = { stillWatching.value = null; playNext() },
                            onStop = { stillWatching.value = null; navController.popBackStack() }
                        )
                    }
                    if (chatOn.value) YouTubeChatOverlay(ytPlayerVm, chatAppearance.value)
                    if (chatSettingsOn.value) {
                        com.nuvio.tv.youtube.YouTubeChatSettingsPanel(
                            appearance = chatAppearance.value,
                            onChange = { updated ->
                                chatAppearance.value = updated
                                com.nuvio.tv.youtube.saveChatAppearance(updated, playerContext)
                            },
                            onClose = { chatSettingsOn.value = false }
                        )
                    }
                    if (downloadOpen.value) com.nuvio.tv.youtube.NuTubeDownloadSheet(
                        com.nuvio.tv.youtube.YtDownloadTarget(
                            videoId = upNextVideoId,
                            title = ytState.info?.title?.takeIf { it.isNotBlank() } ?: backStackEntry.arguments?.getString("title").orEmpty(),
                            channel = ytState.info?.author,
                            channelId = ytState.info?.channelId,
                            thumbnail = null,
                            durationSec = (timeline.duration / 1000L).toInt()
                        ),
                        youtubeVm
                    ) { downloadOpen.value = false }
                    if (playerUi.showYouTubePanel) {
                        YouTubePlayerPanel(
                            videoId = upNextVideoId,
                            viewModel = ytPlayerVm,
                            onClose = {
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSetYouTubeScrollFraction(0f))
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnDismissTransientOverlay)
                            },
                            // Up from the related list: back to the video. Same as Back, which keeps the controls
                            // showing; toggling them here would hide the controls and drop focus.
                            onReturnToVideo = {
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSetYouTubeScrollFraction(0f))
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnDismissTransientOverlay)
                            },
                            onOpenChannel = { channelId, name ->
                                youtubeVm.openChannel(channelId, name)
                                navController.popBackStack()
                            },
                            onPlayVideo = { item ->
                                // Opens at once and loads under the spinner, as from the browse page.
                                youtubeVm.start(item, ytPlayerVm.state.value.related) { picked ->
                                    navController.navigate(youtubeStartRoute(picked)) {
                                        popUpTo(backStackEntry.destination.id) { inclusive = true }
                                    }
                                }
                            },
                            onSeekTo = { positionMs ->
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSeekTo(positionMs))
                            },
                            startWithRecommendations = playerUi.youTubePanelStartWithRecommendations,
                            startInComments = playerUi.youTubePanelStartWithComments,
                            startInPlaylists = playerUi.youTubePanelStartWithPlaylists,
                            startInDescription = playerUi.youTubePanelStartWithDescription,
                            scrollFraction = playerUi.youTubeScrollFraction,
                            onScrollFractionChange = { fraction ->
                                upNextPlayerVm.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSetYouTubeScrollFraction(fraction))
                            }
                        )
                    }
                }
            },
            onBackPress = { currentVideoId, currentSeason, currentEpisode, autoPlayEnabled, playbackCompleted ->
                val args = backStackEntry.arguments
                // A recording goes back to Recordings (it has no details page).
                if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(args?.getString("contentType"))) {
                    navController.popBackStack()
                    return@PlayerScreen
                }
                if (discoverMixNav.backToMix(navController, args?.getString("contentId"), playbackCompleted)) return@PlayerScreen
                val initialSeason = args?.getString("season")?.toIntOrNull()
                val initialEpisode = args?.getString("episode")?.toIntOrNull()
                val episodeChangedInPlace = (currentSeason != null || currentEpisode != null) &&
                    (currentSeason != initialSeason || currentEpisode != initialEpisode)
                val returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                    ?.toBooleanStrictOrNull() == true
                val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                    ?.toBooleanStrictOrNull() == true
                val contentType = args?.getString("contentType").orEmpty()
                val contentId = args?.getString("contentId").orEmpty()
                val focusSeason = currentSeason ?: initialSeason
                val focusEpisode = currentEpisode ?: initialEpisode
                fun returnToDetail() {
                    val detailEntry = navController.currentBackStack.value
                        .lastOrNull {
                            val itemId = it.arguments?.getString("itemId").orEmpty()
                            val itemType = it.arguments?.getString("itemType").orEmpty()
                            it.destination.route?.startsWith("detail/") == true &&
                                itemId == contentId &&
                                (itemType.isBlank() || contentType.isBlank() || itemType.equals(contentType, ignoreCase = true))
                        }
                    if (detailEntry != null) {
                        detailEntry.savedStateHandle["returnFocusSeason"] = focusSeason
                        detailEntry.savedStateHandle["returnFocusEpisode"] = focusEpisode
                        detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = playbackCompleted
                        navController.popBackStack(Screen.Detail.route, inclusive = false)
                    } else {
                        navController.navigate(
                            Screen.Detail.createRoute(
                                itemId = contentId,
                                itemType = contentType,
                                addonBaseUrl = null,
                                returnFocusSeason = focusSeason,
                                returnFocusEpisode = focusEpisode,
                                returnFocusAllowSeasonAdvance = playbackCompleted,
                                returnToHomeOnBack = returnToHomeOnBack,
                                heroBackdropUrl = args?.getString("backdrop")
                            )
                        ) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }

                when {
                    playbackCompleted && contentId.isNotBlank() -> {
                        returnToDetail()
                    }
                    episodeChangedInPlace && autoPlayEnabled -> {
                        // autoplay moved to next episode — skip Stream, go to detail
                        if (returnToDetailOnBack && contentType.equals("series", ignoreCase = true) && contentId.isNotBlank()) {
                            returnToDetail()
                        } else if (
                            navController.previousBackStackEntry?.destination?.route
                                ?.startsWith("stream/") == true
                        ) {
                            // Binge group reuse keeps the first episode's manual Stream screen
                            // below the player; drop it like the autoplay path does
                            navController.popBackStack(Screen.Stream.route, inclusive = true)
                            navController.currentBackStackEntry
                                ?.takeIf { it.destination.route?.startsWith("detail/") == true }
                                ?.savedStateHandle
                                ?.let { state ->
                                    state["returnFocusSeason"] = focusSeason
                                    state["returnFocusEpisode"] = focusEpisode
                                    state["returnFocusAllowSeasonAdvance"] = playbackCompleted
                                }
                        } else {
                            navController.popBackStack()
                        }
                    }
                    playerBackOpensCurrentEpisodeStreams(episodeChangedInPlace, autoPlayEnabled) -> {
                        // manual stream switch to next episode — go to Stream of current episode
                        val videoId = currentVideoId ?: args?.getString("videoId").orEmpty()
                        if (videoId.isNotBlank() && contentType.isNotBlank()) {
                            navController.navigate(
                                Screen.Stream.createRoute(
                                    videoId = videoId,
                                    contentType = contentType,
                                    title = args?.getString("title").orEmpty(),
                                    poster = args?.getString("poster"),
                                    backdrop = args?.getString("backdrop"),
                                    logo = args?.getString("logo"),
                                    season = focusSeason,
                                    episode = focusEpisode,
                                    year = args?.getString("year"),
                                    contentId = contentId.takeIf { it.isNotBlank() },
                                    contentName = args?.getString("contentName"),
                                    manualSelection = true,
                                    returnToDetailOnBack = returnToDetailOnBack,
                                    returnToHomeOnBack = returnToHomeOnBack,
                                    profileId = args?.getString("profileId")?.toIntOrNull()
                                )
                            ) {
                                popUpTo(Screen.Stream.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        } else {
                            navController.popBackStack()
                        }
                    }
                    else -> {
                        val returnedToStream = popBackToStream()
                        if (!returnedToStream) {
                            if (returnToDetailOnBack && contentType.equals("series", ignoreCase = true) && contentId.isNotBlank()) {
                                returnToDetail()
                            } else {
                                navController.popBackStack()
                            }
                        }
                    }
                }
            },
            onPlaybackEnded = { nextVideoId, nextSeason, nextEpisode, exitReason ->
                val args = backStackEntry.arguments
                if (discoverMixNav.endToMix(navController, args?.getString("contentId"), nextVideoId, exitReason)) return@PlayerScreen
                // A video that ends by itself carries on with the next one, if autoplay is on.
                val endedYouTubeId = args?.getString("contentId")
                    ?.takeIf { com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(it) }
                    ?.removePrefix(com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX)
                if (musicVideo && exitReason == null) {
                    if (repeat.value == com.nuvio.tv.youtube.NuTubeRepeat.STOP) navController.popBackStack()
                    else moveMusicVideo(1, ended = true) { navController.popBackStack() }
                    return@PlayerScreen
                }
                if (endedYouTubeId != null && exitReason == null && youtubeVm != null &&
                    (com.nuvio.tv.youtube.YouTubeSettings.autoplayNext(playerContext) ||
                        (!stopHere.value && com.nuvio.tv.youtube.NuTubeQueue.after(endedYouTubeId) != null))
                ) {
                    android.util.Log.i(
                        "YouTubeAutoplay",
                        "ended video=$endedYouTubeId, moving to next"
                    )
                    val playNext = {
                        youtubeVm.playNext(
                            currentVideoId = endedYouTubeId,
                            onReady = { v ->
                                android.util.Log.i(
                                    "YouTubeAutoplay",
                                    "next ready video=${v.videoId} title=${v.title}"
                                )
                                navController.navigate(youtubePlayerRoute(v)) {
                                    popUpTo(backStackEntry.destination.id) { inclusive = true }
                                }
                            },
                            onNone = { navController.popBackStack() }
                        )
                    }
                    // Nobody has touched the remote for a long while: ask before carrying on.
                    if (com.nuvio.tv.youtube.NuTubeStillWatching.shouldAsk(playerContext)) stillWatching.value = { playNext() }
                    else playNext()
                    return@PlayerScreen
                }
                // A recording that finishes goes back to Recordings.
                if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(args?.getString("contentType"))) {
                    navController.popBackStack()
                    return@PlayerScreen
                }
                val contentType = args?.getString("contentType").orEmpty()
                val contentId = args?.getString("contentId").orEmpty()
                val returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                    ?.toBooleanStrictOrNull() == true
                val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                    ?.toBooleanStrictOrNull() == true
                if (nextVideoId != null && nextSeason != null && nextEpisode != null) {
                    val route = Screen.Stream.createRoute(
                        videoId = nextVideoId,
                        contentType = contentType,
                        title = args?.getString("title").orEmpty(),
                        poster = args?.getString("poster"),
                        backdrop = args?.getString("backdrop"),
                        logo = args?.getString("logo"),
                        season = nextSeason,
                        episode = nextEpisode,
                        episodeName = null,
                        genres = null,
                        year = args?.getString("year"),
                        contentId = contentId.takeIf { it.isNotBlank() },
                        contentName = args?.getString("contentName"),
                        runtime = null,
                        returnToDetailOnBack = returnToDetailOnBack,
                        returnToHomeOnBack = returnToHomeOnBack,
                        profileId = args?.getString("profileId")?.toIntOrNull()
                    )
                    navController.navigate(route) {
                        popUpTo(Screen.Player.route) { inclusive = true }
                    }
                } else {
                    if (exitReason == PlayerExitReason.StillWatchingPrompt) {
                        val detailEntry = navController.currentBackStack.value
                            .lastOrNull { it.destination.route?.startsWith("detail/") == true }
                        if (detailEntry != null) {
                            detailEntry.savedStateHandle["returnFocusSeason"] = null
                            detailEntry.savedStateHandle["returnFocusEpisode"] = null
                            detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = true
                            val token = (detailEntry.savedStateHandle.get<Int>("heroRestoreToken") ?: 0) + 1
                            detailEntry.savedStateHandle["heroRestoreToken"] = token
                            navController.popBackStack(Screen.Detail.route, inclusive = false)
                        } else {
                            val contentId = args?.getString("contentId").orEmpty()
                            val contentType = args?.getString("contentType").orEmpty()
                            val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                                ?.toBooleanStrictOrNull() == true
                            if (contentId.isNotBlank()) {
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = contentId,
                                        itemType = contentType,
                                        addonBaseUrl = null,
                                        returnToHomeOnBack = returnToHomeOnBack,
                                        heroBackdropUrl = args?.getString("backdrop")
                                    )
                                ) {
                                    popUpTo(Screen.Player.route) { inclusive = true }
                                    launchSingleTop = true
                                }
                            } else {
                                val poppedToStream = navController.popBackStack(Screen.Stream.route, inclusive = true)
                                if (!poppedToStream) {
                                    navController.popBackStack()
                                }
                            }
                        }
                    } else {
                        val contentId = args?.getString("contentId").orEmpty()
                        val contentType = args?.getString("contentType").orEmpty()
                        val returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                            ?.toBooleanStrictOrNull() == true
                        val focusSeason = args?.getString("season")?.toIntOrNull()
                        val focusEpisode = args?.getString("episode")?.toIntOrNull()
                        if (contentId.isNotBlank()) {
                            val detailEntry = navController.currentBackStack.value
                                .lastOrNull {
                                    val itemId = it.arguments?.getString("itemId").orEmpty()
                                    val itemType = it.arguments?.getString("itemType").orEmpty()
                                    it.destination.route?.startsWith("detail/") == true &&
                                        itemId == contentId &&
                                        (itemType.isBlank() || contentType.isBlank() || itemType.equals(contentType, ignoreCase = true))
                                }
                            if (detailEntry != null) {
                                detailEntry.savedStateHandle["returnFocusSeason"] = focusSeason
                                detailEntry.savedStateHandle["returnFocusEpisode"] = focusEpisode
                                detailEntry.savedStateHandle["returnFocusAllowSeasonAdvance"] = true
                                navController.popBackStack(Screen.Detail.route, inclusive = false)
                            } else {
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = contentId,
                                        itemType = contentType,
                                        addonBaseUrl = null,
                                        returnFocusSeason = focusSeason,
                                        returnFocusEpisode = focusEpisode,
                                        returnToHomeOnBack = returnToHomeOnBack,
                                        heroBackdropUrl = args?.getString("backdrop")
                                    )
                                ) {
                                    popUpTo(Screen.Player.route) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        } else {
                            val poppedToStream = navController.popBackStack(Screen.Stream.route, inclusive = true)
                            if (!poppedToStream) {
                                navController.popBackStack()
                            }
                        }
                    }
                }
            },
            onPlayRecommendation = { recommendation, manualSelection ->
                navigateFromPostPlay(
                    recommendation = recommendation,
                    playOnLoad = true,
                    manualSelection = manualSelection
                )
            },
            onOpenRecommendationDetails = { recommendation ->
                navigateFromPostPlay(
                    recommendation = recommendation,
                    playOnLoad = false
                )
            },
            onOpenPartyMedia = openPartyMedia,
            onPlaybackErrorBack = {
                val returnedToStream = popBackToStream()
                if (!returnedToStream) {
                    val args = backStackEntry.arguments
                    val videoId = args?.getString("videoId").orEmpty()
                    val contentType = args?.getString("contentType").orEmpty()
                    val title = args?.getString("title").orEmpty()

                    if (videoId.isBlank() || contentType.isBlank() || title.isBlank()) {
                        navController.popBackStack()
                    } else {
                        val route = Screen.Stream.createRoute(
                            videoId = videoId,
                            contentType = contentType,
                            title = title,
                            poster = args?.getString("poster"),
                            backdrop = args?.getString("backdrop"),
                            logo = args?.getString("logo"),
                            season = args?.getString("season")?.toIntOrNull(),
                            episode = args?.getString("episode")?.toIntOrNull(),
                            episodeName = args?.getString("episodeTitle"),
                            genres = null,
                            year = args?.getString("year"),
                            contentId = args?.getString("contentId"),
                            contentName = args?.getString("contentName"),
                            runtime = null,
                            manualSelection = true,
                            returnToDetailOnBack = args?.getString("returnToDetailOnBack")
                                ?.toBooleanStrictOrNull() == true,
                            returnToHomeOnBack = args?.getString("returnToHomeOnBack")
                                ?.toBooleanStrictOrNull() == true,
                            profileId = args?.getString("profileId")?.toIntOrNull()
                        )

                        navController.navigate(route) {
                            popUpTo(Screen.Player.route) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
            }
        ) }
    }
}

/** Says there is no video that way. */
private fun toastNoVideo(context: android.content.Context, message: Int) =
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
