package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.player.PlaybackDeviceSupport
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.core.player.StreamThroughputStore
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.screens.detail.describeSource
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltViewModel
class StreamBestPickViewModel @Inject constructor(playerSettingsDataStore: PlayerSettingsDataStore) : ViewModel() {
    val settings = playerSettingsDataStore.playerSettings
}

/**
 * Nuvio One's Play best box, on Best Match: at the top of the source list, the link Best quality picks for
 * this TV (the same pick auto-play makes), what it is, and why: what this TV can show and how fast its internet
 * is. Select it to play that link. Nothing when Best Match is off. Shown whatever the auto-play mode is.
 */
@Composable
internal fun StreamBestPickCard(
    streams: List<Stream>,
    onPlay: (Stream) -> Unit,
    modifier: Modifier = Modifier,
    /** Whether the card is on screen, so the source chips above can send Down to it. */
    onShown: (Boolean) -> Unit = {}
) {
    val viewModel: StreamBestPickViewModel = hiltViewModel()
    val settings by viewModel.settings.collectAsState(initial = null)
    val current = settings?.takeIf { it.bestMatch } ?: return
    // Ranking a long list is heavy: off the main thread.
    val pick by produceState<Stream?>(null, streams, current) {
        value = withContext(Dispatchers.Default) { bestPick(streams, current) }
    }
    val stream = pick ?: return
    androidx.compose.runtime.DisposableEffect(Unit) {
        onShown(true)
        onDispose { onShown(false) }
    }
    Card(
        onClick = { onPlay(stream) },
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
        // Like the source cards below: the theme's focus ring, not a white fill.
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundElevated,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = skinFocusFill(NuvioTheme.colors.BackgroundElevated),
            focusedContentColor = NuvioTheme.colors.TextPrimary
        ),
        border = CardDefaults.border(
            focusedBorder = Border(border = skinControlRing(NuvioTheme.spacing.xxs), shape = RoundedCornerShape(14.dp))
        ),
        scale = CardDefaults.scale(focusedScale = 1.02f)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(R.string.stream_play_best, describeSource(stream, current.streamQualityRules)), fontSize = 15.sp, color = LocalContentColor.current)
                if (!com.nuvio.tv.mobile.rememberIsCompact()) Text(whyText(), fontSize = 12.sp, color = LocalContentColor.current.copy(alpha = 0.7f))
            }
        }
    }
}

private fun bestPick(streams: List<Stream>, settings: PlayerSettings): Stream? = StreamAutoPlaySelector.selectAutoPlayStream(
    streams = streams,
    mode = StreamAutoPlayMode.QUALITY_RANK,
    regexPattern = settings.streamAutoPlayRegex,
    source = settings.streamAutoPlaySource,
    installedAddonNames = streams.map { it.addonName }.toSet(),
    selectedAddons = settings.streamAutoPlaySelectedAddons,
    selectedPlugins = settings.streamAutoPlaySelectedPlugins,
    qualityRules = settings.streamQualityRules,
    lowQualityGroups = settings.streamLowQualityGroups
)

/** "Picked for this TV: plays 4K and Dolby Vision · internet about 180 Mbps". */
@Composable
private fun whyText(): String {
    val first = if (PlaybackDeviceSupport.decodes4k) "4K" else stringResource(R.string.stream_picked_up_to_1080p)
    val screen = when {
        PlaybackDeviceSupport.dolbyVisionScreen -> "Dolby Vision"
        PlaybackDeviceSupport.hdrScreen -> "HDR"
        else -> null
    }
    val picture = screen?.let { stringResource(R.string.stream_picked_and, first, it) } ?: first
    val why = stringResource(R.string.stream_picked_for_tv, picture)
    val speed = StreamThroughputStore.baselineMbps() ?: return why
    return stringResource(R.string.stream_picked_speed, why, speed.toInt().toString())
}
