package com.nuvio.tv.livetv.home

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicVideo
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.youtube.NuTubeHomeFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What OK, hold OK and See all do on Home's nuTube and Music rows (given by the navigation). */
data class HomeAppRowActions(
    /** Opens a nuTube video in the player (id, title, thumbnail). */
    val playNuTube: (videoId: String, title: String, thumbnail: String?) -> Unit = { _, _, _ -> },
    val openNuTube: () -> Unit = {},
    val openMusic: () -> Unit = {}
)

/** The nuTube rows Home can show. Each [Feed.source] is one of [NuTubeHomeFeed]'s. */
object NuTubeHomeRows {
    class Feed(val source: String, val icon: ImageVector, @StringRes val title: Int, @StringRes val hint: Int)

    /** In the order the "Add a row" list shows them. */
    val ALL = listOf(
        Feed(NuTubeHomeFeed.RECOMMENDED, Icons.Default.PlayCircleOutline, R.string.home_rows_nutube_home_title, R.string.home_rows_pick_nutube_home_hint),
        Feed(NuTubeHomeFeed.SUBSCRIPTIONS, Icons.Default.Subscriptions, R.string.home_rows_nutube_subs_title, R.string.home_rows_pick_nutube_subs_hint),
        Feed(NuTubeHomeFeed.HISTORY, Icons.Default.Replay, R.string.home_rows_nutube_history_title, R.string.home_rows_pick_nutube_history_hint),
        Feed(NuTubeHomeFeed.LIVE, Icons.Default.Sensors, R.string.home_rows_nutube_live_title, R.string.home_rows_pick_nutube_live_hint),
        Feed(NuTubeHomeFeed.MUSIC, Icons.Default.MusicVideo, R.string.home_rows_nutube_music_title, R.string.home_rows_pick_nutube_music_hint),
        Feed(NuTubeHomeFeed.GAMING, Icons.Default.SportsEsports, R.string.home_rows_nutube_gaming_title, R.string.home_rows_pick_nutube_gaming_hint),
        Feed(NuTubeHomeFeed.NEWS, Icons.Default.Public, R.string.home_rows_nutube_news_title, R.string.home_rows_pick_nutube_news_hint),
        Feed(NuTubeHomeFeed.SPORTS, Icons.Default.SportsSoccer, R.string.home_rows_nutube_sports_title, R.string.home_rows_pick_nutube_sports_hint)
    )

    private fun feed(source: String) = ALL.firstOrNull { it.source == source } ?: ALL.first()

    @StringRes fun titleRes(source: String): Int = feed(source).title
    @StringRes fun hintRes(source: String): Int = feed(source).hint
}

/** A nuTube row's cards: wide thumbnails, the channel and views underneath, as on the nuTube page. */
@Composable
internal fun nuTubeHomeCards(source: String): List<SavedCard> {
    val context = LocalContext.current
    val videos by produceState(NuTubeHomeFeed.cached(source), source) {
        value = withContext(Dispatchers.IO) { NuTubeHomeFeed.load(context.applicationContext, source) }
    }
    return videos.map { v ->
        SavedCard(
            id = SavedHomeIds.nuTubeVideo(v.videoId),
            name = v.title,
            series = false,
            poster = v.thumbnail,
            wide = v.thumbnail,
            background = v.thumbnail,
            description = listOfNotNull(v.channel, v.details).joinToString(" · ").ifBlank { null },
            releaseInfo = v.channel,
            shape = PosterShape.LANDSCAPE
        )
    }
}
