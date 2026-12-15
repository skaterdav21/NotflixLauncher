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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import com.nuvio.tv.core.player.PlaybackDeviceSupport
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.core.player.StreamThroughputStore
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.detail.describeSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltViewModel
class StreamBestPickViewModel @Inject constructor(playerSettingsDataStore: PlayerSettingsDataStore) : ViewModel() {
    val settings = playerSettingsDataStore.playerSettings
}

/**
 * Nuvio One's Play best box, on Best quality: at the top of the source list, the link Best quality picks for
 * this TV (the same pick auto-play makes), what it is, and why: what this TV can show and how fast its internet
 * is. Select it to play that link. Nothing when auto-play is set to anything other than Best quality.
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
    val current = settings?.takeIf { it.streamAutoPlayMode == StreamAutoPlayMode.QUALITY_RANK } ?: return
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
        colors = CardDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.08f),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF0E2433)
        ),
        scale = CardDefaults.scale(focusedScale = 1.02f)
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Play Best  ·  ${describeSource(stream, current.streamQualityRules)}", fontSize = 15.sp, color = LocalContentColor.current)
                Text(whyText(), fontSize = 12.sp, color = LocalContentColor.current.copy(alpha = 0.7f))
            }
        }
    }
}

private fun bestPick(streams: List<Stream>, settings: PlayerSettings): Stream? = StreamAutoPlaySelector.selectAutoPlayStream(
    streams = streams,
    mode = settings.streamAutoPlayMode,
    regexPattern = settings.streamAutoPlayRegex,
    source = settings.streamAutoPlaySource,
    installedAddonNames = streams.map { it.addonName }.toSet(),
    selectedAddons = settings.streamAutoPlaySelectedAddons,
    selectedPlugins = settings.streamAutoPlaySelectedPlugins,
    qualityRules = settings.streamQualityRules,
    lowQualityGroups = settings.streamLowQualityGroups
)

/** "Picked for this TV: plays 4K and Dolby Vision · internet about 180 Mbps". */
private fun whyText(): String {
    val picture = buildList {
        add(if (PlaybackDeviceSupport.decodes4k) "4K" else "up to 1080p")
        when {
            PlaybackDeviceSupport.dolbyVisionScreen -> add("Dolby Vision")
            PlaybackDeviceSupport.hdrScreen -> add("HDR")
        }
    }.joinToString(" and ")
    val speed = StreamThroughputStore.baselineMbps()?.let { " · internet about ${it.toInt()} Mbps" }.orEmpty()
    return "Picked for this TV: plays $picture$speed"
}
