package com.nuvio.tv.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.screens.home.contentId
import com.nuvio.tv.ui.screens.home.contentType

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
internal fun RecordingsRoute(navController: NavHostController, route: String) {
    com.nuvio.tv.livetv.record.RecordingsScreen(
        onPlay = { _, _, poster, recordingId, fromStart ->
            com.nuvio.tv.livetv.record.RecordingLaunch.open(recordingId, fromStart, route, poster)
            navController.navigate(Screen.LiveTvPlayer.route) { launchSingleTop = true }
        },
        onOpenSettings = com.nuvio.tv.ui.screens.settings.pageSettingsButton(com.nuvio.tv.ui.screens.settings.SettingsPanelPage.RECORDINGS) {
            navController.navigate(Screen.RecordingSettings.route) { launchSingleTop = true }
        },
        onLeave = if (route == Screen.RecordingsOpened.route) ({ navController.popBackStack() }) else null
    )
}
