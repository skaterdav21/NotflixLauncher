package com.nuvio.tv.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import com.nuvio.tv.mobile.mobilePage as composable // A phone's pages leave room for the bottom bar
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.core.discover.DiscoverCatalogProvider
import com.nuvio.tv.core.discover.DiscoverMixCatalogProvider
import com.nuvio.tv.domain.model.DiscoverFeature
import com.nuvio.tv.ui.discover.DiscoverAskHost
import com.nuvio.tv.ui.screens.player.PlayerExitReason
import com.nuvio.tv.ui.screens.discover.DiscoverMixNavViewModel
import com.nuvio.tv.ui.screens.discover.DiscoverMixOwnScreen
import com.nuvio.tv.ui.screens.discover.DiscoverMixScreen
import com.nuvio.tv.ui.screens.discover.DiscoverNavViewModel
import com.nuvio.tv.ui.screens.discover.DiscoverPickerScreen
import com.nuvio.tv.ui.screens.discover.DiscoverQuickStartGate
import com.nuvio.tv.ui.screens.discover.DiscoverQuickStartScreen
import com.nuvio.tv.ui.screens.discover.DiscoverScreen
import com.nuvio.tv.ui.screens.discover.DiscoverWordsScreen
import com.nuvio.tv.ui.screens.discover.ask.AskAccessViewModel
import com.nuvio.tv.ui.screens.discover.ask.AskScreen

/** Discover's own pages. Those with the side menu ([DiscoverMenuPage], [DiscoverMixesPage]) are root pages, added by [NuvioNavHost]. */
internal fun NavGraphBuilder.discoverPages(navController: NavHostController) {
    composable(Screen.DiscoverAsk.route) { AskPage(navController) }

    composable(
        route = Screen.DiscoverAskQuestion.route,
        arguments = listOf(navArgument("q") { type = NavType.StringType })
    ) { AskPage(navController) }

    composable(
        route = Screen.DiscoverMix.route,
        arguments = listOf(
            navArgument("mixId") { type = NavType.StringType },
            navArgument("play") { type = NavType.StringType; nullable = true; defaultValue = null }
        )
    ) {
        DiscoverMixScreen(
            onBack = { navController.popBackStack() },
            onPlay = { pick, pickForMe ->
                navController.navigate(
                    Screen.Stream.createRoute(
                        videoId = pick.video.id,
                        contentType = pick.meta.apiType,
                        title = pick.meta.name,
                        poster = pick.meta.poster,
                        backdrop = pick.meta.backdropUrl,
                        logo = pick.meta.logo,
                        season = pick.video.season,
                        episode = pick.video.episode,
                        episodeName = pick.video.title,
                        genres = pick.meta.genres.joinToString(", "),
                        year = pick.meta.releaseInfo,
                        contentId = pick.meta.id,
                        contentName = pick.meta.name,
                        runtime = pick.video.runtime,
                        pickForMe = pickForMe
                    )
                )
            },
            onOpenShow = { show ->
                navController.navigate(Screen.Detail.createRoute(show.id, show.type, show.addonBaseUrl))
            },
            onFindShow = { navController.navigate(Screen.Search.route) },
            onAdjust = { recipe -> navController.navigate(Screen.DiscoverMixOwn.createRoute(recipe)) }
        )
    }

    composable(
        route = Screen.DiscoverMixOwn.route,
        arguments = listOf(navArgument("recipe") { type = NavType.StringType; nullable = true; defaultValue = null })
    ) {
        DiscoverMixOwnScreen(
            onBack = { navController.popBackStack() },
            onMade = { id -> navController.navigate(Screen.DiscoverMix.createRoute(id, play = true)) }
        )
    }

    composable(Screen.DiscoverQuickStart.route) {
        DiscoverQuickStartScreen(onDone = { navController.popBackStack() })
    }

    composable(Screen.DiscoverWords.route) { DiscoverWordsScreen() }

    composable(Screen.DiscoverTaste.route) { DiscoverPage(navController, startOnTaste = true) }

    composable(Screen.DiscoverPicker.route) {
        DiscoverPickerScreen(
            onOpenSlice = { sliceId ->
                navController.navigate(Screen.FolderDetail.createRoute(DiscoverCatalogProvider.TILES_COLLECTION_ID, sliceId))
            },
            onBack = { navController.popBackStack() }
        )
    }
}

/** Discover itself; offers the quick start the first time. [inMenu]: it has its own entry in the side menu. */
@Composable
internal fun DiscoverMenuPage(navController: NavHostController, inMenu: Boolean) {
    if (!inMenu) BackToOpener(navController)
    DiscoverQuickStartGate(onOffer = { navController.navigate(Screen.DiscoverQuickStart.route) })
    DiscoverPage(navController)
}

/** Discover opened on its Channels, from their row on Home. */
@Composable
internal fun DiscoverMixesPage(navController: NavHostController) {
    BackToOpener(navController)
    DiscoverPage(navController, startOnMixes = true)
}

/** Back returns to the page this one was opened from, where a menu page's Back opens the side menu. */
@Composable
private fun BackToOpener(navController: NavHostController) {
    BackHandler(enabled = !LocalSidebarExpanded.current) { navController.popBackStack() }
}

@Composable
private fun DiscoverPage(navController: NavHostController, startOnTaste: Boolean = false, startOnMixes: Boolean = false) {
    val askAccess: AskAccessViewModel = hiltViewModel()
    val askHasKey by askAccess.hasKey.collectAsStateWithLifecycle()
    DiscoverScreen(
        onOpenTitle = { id, type -> navController.navigate(Screen.Detail.createRoute(id, type, null)) },
        onOpenPicker = { navController.navigate(Screen.DiscoverPicker.route) },
        onOpenPerson = { id, name, crew -> navController.navigate(Screen.CastDetail.createRoute(id, name, crew)) },
        onOpenSlice = { sliceId ->
            navController.navigate(Screen.FolderDetail.createRoute(DiscoverCatalogProvider.TILES_COLLECTION_ID, sliceId))
        },
        onAsk = if (askHasKey) { { navController.navigate(Screen.DiscoverAsk.route) } } else null,
        startOnTaste = startOnTaste,
        startOnMixes = startOnMixes,
        onPlayMix = { id -> navController.navigate(Screen.DiscoverMix.createRoute(id, play = true)) },
        onOpenMix = { id -> navController.navigate(Screen.DiscoverMix.createRoute(id)) },
        onMixOwn = { recipe -> navController.navigate(Screen.DiscoverMixOwn.createRoute(recipe)) }
    )
}

@Composable
private fun AskPage(navController: NavHostController) {
    AskScreen(
        onOpenTitle = { itemId, itemType ->
            navController.navigate(Screen.Detail.createRoute(itemId = itemId, itemType = itemType))
        },
        onBack = { navController.popBackStack() }
    )
}

/** "How was it?" after a title, on top of whatever screen you're on. */
@Composable
internal fun DiscoverAskOverlay(navController: NavHostController) {
    if (!DiscoverFeature.available) return
    val entry = navController.currentBackStackEntryAsState().value
    DiscoverAskHost(isPlayerShowing = entry?.destination?.route?.startsWith("player/") == true)
}

/** A tile picked on Home: Discover's and the Mixes' own tiles go to their pages, the rest open their folder. */
internal fun openHomeFolder(
    navController: NavHostController,
    discoverNav: DiscoverNavViewModel,
    collectionId: String,
    folderId: String
) {
    val discoverTile = collectionId == DiscoverCatalogProvider.TILES_COLLECTION_ID
    val surprise = if (discoverTile && folderId == DiscoverCatalogProvider.FOLDER_SURPRISE) discoverNav.surprisePick() else null
    val route = when {
        collectionId == DiscoverMixCatalogProvider.COLLECTION_ID ->
            if (folderId == DiscoverMixCatalogProvider.FOLDER_MORE) Screen.DiscoverMixes.route else Screen.DiscoverMix.createRoute(folderId)
        surprise != null ->
            Screen.Detail.createRoute("tmdb:${surprise.tmdbId}", if (surprise.tv) "series" else "movie", null)
        discoverTile && (folderId == DiscoverCatalogProvider.FOLDER_SURPRISE || folderId == DiscoverCatalogProvider.FOLDER_MORE) ->
            Screen.Discover.route
        else -> Screen.FolderDetail.createRoute(collectionId, folderId)
    }
    navController.navigate(route)
}

/** Back from the player while a Mix plays: true once it's back on the Mix's page. */
internal fun DiscoverMixNavViewModel.backToMix(navController: NavHostController, contentId: String?, watched: Boolean): Boolean =
    backPressed(contentId, watched = watched) && navController.popBackStack(Screen.DiscoverMix.route, inclusive = false)

/** Something ended while a Mix plays, or its Next was picked: true once the Mix's page has taken over. */
internal fun DiscoverMixNavViewModel.endToMix(
    navController: NavHostController,
    contentId: String?,
    nextVideoId: String?,
    exitReason: PlayerExitReason?
): Boolean {
    fun toMix() = navController.popBackStack(Screen.DiscoverMix.route, inclusive = false)
    return (exitReason == PlayerExitReason.DiscoverMixNext && nextChosen(contentId) && toMix()) ||
        (nextVideoId == null && playbackEnded(contentId) && toMix())
}
