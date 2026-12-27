package com.nuvio.tv.livetv.lists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.navigation.Screen
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A list channel's Sources button opens the same source page a movie or episode uses (Play best, filters, sort,
 * Quality rules, debrid), for the title airing now. The source picked there goes back to the channel and plays on
 * it, instead of opening the movie player. Hooks: NuvioNavStreamRoute.kt (the pick), NuvioNavHost.kt (opening the
 * page), LiveTvPlayerScreen.kt (the Sources button, and playing the pick).
 */
object ListChannelSourcePage {
    /** The source page asked for, for this channel. */
    private val requests = MutableStateFlow<String?>(null)

    /** The channel the open source page is choosing for. */
    @Volatile
    private var choosingFor: String? = null

    /** A source picked for a channel: its link and headers, waiting for the channel to play it. */
    data class Pick(val channelUrl: String, val url: String, val headers: Map<String, String>)

    val picked = MutableStateFlow<Pick?>(null)

    /** True when the channel is playing a title the source page can look up. */
    fun canOpen(channelUrl: String): Boolean = ListChannels.openedSlot(channelUrl) != null

    fun open(channelUrl: String) {
        requests.value = channelUrl
    }

    /** From the source page: true when it was choosing for a channel; the pick (if it has a link) goes back to it. */
    fun take(url: String?, headers: Map<String, String>?): Boolean {
        val channel = choosingFor ?: return false
        choosingFor = null
        if (url != null && !url.startsWith("torrent://")) picked.value = Pick(channel, url, headers.orEmpty())
        return true
    }

    /** Back out of the source page: the channel keeps what it was playing. */
    fun cancel() {
        choosingFor = null
    }

    /** In the Live TV route: opens the source page when asked. */
    @Composable
    fun Navigator(navController: NavHostController) {
        LaunchedEffect(Unit) {
            requests.collect { channelUrl ->
                if (channelUrl == null) return@collect
                requests.value = null
                val slot = ListChannels.openedSlot(channelUrl)
                if (slot == null) return@collect
                choosingFor = channelUrl
                navController.navigate(
                    Screen.Stream.createRoute(
                        videoId = slot.videoId,
                        contentType = slot.itemType,
                        title = slot.title,
                        poster = slot.image,
                        backdrop = slot.image,
                        season = slot.season,
                        episode = slot.episode,
                        contentId = slot.itemId,
                        contentName = slot.title,
                        manualSelection = true,
                    )
                ) { launchSingleTop = true }
            }
        }
    }
}
