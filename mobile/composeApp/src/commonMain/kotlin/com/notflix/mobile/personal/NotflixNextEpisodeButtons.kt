package com.notflix.mobile.personal

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_postplay_watch_credits
import nuvio.composeapp.generated.resources.player_next_episode
import nuvio.composeapp.generated.resources.player_next_episode_finding_source
import nuvio.composeapp.generated.resources.player_next_episode_unaired
import org.jetbrains.compose.resources.stringResource

/** Share of the «Next episode» button filled when [countdownSec] of [totalSec] seconds are left. */
internal fun notflixNextEpisodeFill(countdownSec: Int?, totalSec: Int): Float =
    if (countdownSec == null || totalSec <= 0) 0f else ((totalSec - countdownSec + 1).toFloat() / totalSec).coerceIn(0f, 1f)

private val ButtonShape = RoundedCornerShape(4.dp)

/**
 * Netflix-style end-of-episode buttons for the phone, same as the TV: «Watch credits» and «Next episode»,
 * whose grey background fills with white during the autoplay countdown. Same events as the official card.
 */
@Composable
internal fun NotflixNextEpisodeButtons(
    nextEpisode: NextEpisodeInfo?,
    visible: Boolean,
    isAutoPlaySearching: Boolean,
    autoPlayCountdownSec: Int?,
    onPlayNext: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (nextEpisode == null) return
    PlatformBackHandler(enabled = visible, onBack = onDismiss)
    val playable = nextEpisode.hasAired
    // The countdown only reports seconds left; its first value is the total.
    var total by remember(nextEpisode.videoId) { mutableIntStateOf(0) }
    autoPlayCountdownSec?.let { if (it > total) total = it }
    val fill by animateFloatAsState(
        notflixNextEpisodeFill(autoPlayCountdownSec, total),
        tween(if (autoPlayCountdownSec == null) 0 else 1000, easing = LinearEasing),
        label = "notflix-next-fill",
    )

    AnimatedVisibility(visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(160)), modifier = modifier) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.testTag("notflix-next-episode")) {
            val status = when {
                !playable -> nextEpisode.unairedMessage?.takeIf { it.isNotBlank() }
                    ?: stringResource(Res.string.player_next_episode_unaired)
                isAutoPlaySearching && autoPlayCountdownSec == null -> stringResource(Res.string.player_next_episode_finding_source)
                else -> null
            }
            if (status != null) {
                Text(status, color = Color.White.copy(alpha = .8f), fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 320.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(ButtonShape)
                        .background(Color.Black.copy(alpha = .55f))
                        .border(1.5.dp, Color.White.copy(alpha = .75f), ButtonShape)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                        .testTag("notflix-next-episode-credits"),
                ) {
                    Text(stringResource(Res.string.notflix_postplay_watch_credits), color = Color.White,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Box(
                    Modifier.clip(ButtonShape)
                        .background(if (playable) Color(0xFF8C8C8C) else Color.White.copy(alpha = .18f))
                        .drawBehind { if (playable && fill > 0f) drawRect(Color.White, size = Size(size.width * fill, size.height)) }
                        .clickable(enabled = playable, role = Role.Button, onClick = onPlayNext)
                        .padding(start = 12.dp, end = 16.dp, top = 9.dp, bottom = 9.dp)
                        .testTag("notflix-next-episode-play"),
                ) {
                    val content = if (playable) Color.Black else Color.White.copy(alpha = .6f)
                    val buttonLabel = if (playable && autoPlayCountdownSec != null) {
                        "${stringResource(Res.string.player_next_episode)} (${autoPlayCountdownSec}s)"
                    } else {
                        stringResource(Res.string.player_next_episode)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.PlayArrow, null, tint = content, modifier = Modifier.size(18.dp))
                        Text(buttonLabel, color = content,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}
