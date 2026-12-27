package com.nuvio.tv.youtube

import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.Song
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.screens.player.PlaybackTimelineState
import com.nuvio.tv.R

/** When the card appears, and when the next video is picked so it's ready in time. */
private const val SHOW_WITHIN_MS = 12_000L
private const val PICK_WITHIN_MS = 45_000L

/**
 * A small card at the bottom right near the end of a YouTube video, showing what plays next and how
 * long until it does. Only while autoplay is on.
 */
@Composable
fun BoxScope.YouTubeUpNext(
    videoId: String,
    viewModel: YouTubeViewModel,
    timeline: PlaybackTimelineState,
    /** The video playing right now is a live stream: nothing is stringResource(R.string.nutube_up_next_lower). */
    isLiveStream: Boolean = false,
    /** While the video is repeating, nothing is coming up next. */
    looping: Boolean = false,
    /** A music video: what follows it is the [nextSong] in Music's queue, whatever nuTube's Autoplay says. */
    musicVideo: Boolean = false,
    nextSong: Song? = null
) {
    val context = LocalContext.current
    val next by viewModel.upNext.collectAsState()
    val queue = rememberNuTubeQueue()
    val queued = queue.firstOrNull { it.videoId != videoId }?.videoId
    val playsOn = queued != null || YouTubeSettings.autoplayNext(context)
    val remaining = timeline.duration - timeline.currentPosition
    val inRange = !isLiveStream && !timeline.isLive && timeline.duration > 0 && remaining in 1..PICK_WITHIN_MS

    // Pick the next video early enough that it's ready, and its stream is looked up.
    LaunchedEffect(videoId, inRange, queued) {
        if (inRange && !looping && !musicVideo && playsOn) viewModel.prepareNext(videoId)
    }

    val picture = if (musicVideo) nextSong?.thumbnailUrl else next?.thumbnail
    val title = (if (musicVideo) nextSong?.title else next?.title) ?: return
    if (looping || !inRange || remaining > SHOW_WITHIN_MS || !(musicVideo || playsOn)) return

    val seconds = ((remaining + 999) / 1000).toInt().coerceAtLeast(1)
    Column(
        Modifier
            .align(Alignment.BottomEnd)
            // Above the seek bar, so it doesn't sit on the controls.
            .padding(end = 28.dp, bottom = 100.dp)
            .width(140.dp)
            .skinPanel(RoundedCornerShape(NuvioTheme.radii.sm), border = null, kind = SkinPanelKind.OVER_VIDEO)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AsyncImage(
                model = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            )
        }
        Column(Modifier.padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text(stringResource(R.string.nutube_up_next_seconds, seconds), color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary, style = androidx.tv.material3.MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            Text(
                title,
                color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary,
                style = androidx.tv.material3.MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
