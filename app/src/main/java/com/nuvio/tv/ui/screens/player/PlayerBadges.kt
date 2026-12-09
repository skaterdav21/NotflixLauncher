package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.streams.StreamBadgeMatcher
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.ui.components.GlassFill
import com.nuvio.tv.ui.components.GlassRimColor
import com.nuvio.tv.ui.components.StreamImportedBadgeChip
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.languageCodeToName
import kotlinx.coroutines.delay

@Composable
internal fun rememberPlayerBadges(viewModel: PlayerViewModel, uiState: PlayerUiState): List<StreamBadge> {
    val show = uiState.showPlayerBadges
    val filters = uiState.playerBadgeFilters
    var mediaInfo by remember { mutableStateOf(PlayerMediaInfo()) }
    var streamFilename by remember { mutableStateOf<String?>(null) }
    val selectedAudio = uiState.audioTracks.firstOrNull { it.isSelected }
    LaunchedEffect(
        show,
        filters,
        uiState.showControls,
        uiState.isBuffering,
        uiState.currentStreamUrl,
        uiState.internalPlayerEngine,
        selectedAudio?.index
    ) {
        if (show && uiState.showControls && !uiState.isBuffering) {
            mediaInfo = viewModel.playerMediaInfo()
            streamFilename = viewModel.playerStreamFilename()
        }
    }
    if (!show) return emptyList()
    val language = selectedAudio?.language
    val text = playbackMatchText(mediaInfo, listOfNotNull(language, language?.let(::languageCodeToName)))
    // Keep candidates separate so regex lookaheads in one don't bleed into another.
    // Collapse whitespace so \n in stream names doesn't break single-line regex patterns.
    val metaCandidates = listOfNotNull(
        streamFilename?.trim()?.takeIf { it.isNotBlank() },
        uiState.currentStreamName?.trim()?.takeIf { it.isNotBlank() }
    )
    // Refine decoder text with details the decoder can't report (Atmos in MKV, DTS-HD MA vs HRA,
    // HDR10+) before group exclusion runs, so those badges aren't lost.
    val playbackCandidate = refinePlaybackText(text, metaCandidates).takeIf { it.isNotBlank() }
    val imported = remember(playbackCandidate, metaCandidates, filters) {
        if (filters.isEmpty()) {
            emptyList()
        } else {
            StreamBadgeMatcher.matchedPlayerBadges(playbackCandidate, metaCandidates, filters)
                .filter { it.imageURL.isNotBlank() }
        }
    }
    // The user's own pack is king: whenever it matches anything for this video, its badges are
    // shown alone. The built-in set only shows when the pack matches nothing.
    if (imported.isNotEmpty()) return imported
    return builtInPlayerBadges(mediaInfo)
}

/**
 * The compact "1920x1080 • VP9 • 1.25x" line above the player title. Polls while the controls are
 * visible so it follows quality changes and the current speed.
 */
@Composable
internal fun rememberPlaybackInfoText(
    viewModel: PlayerViewModel,
    uiState: PlayerUiState,
    enabled: Boolean = true,
    includeFormat: Boolean = true
): String? {
    var mediaInfo by remember { mutableStateOf(PlayerMediaInfo()) }
    LaunchedEffect(enabled, uiState.showControls, uiState.currentStreamUrl, uiState.internalPlayerEngine) {
        if (!enabled) return@LaunchedEffect
        while (uiState.showControls) {
            mediaInfo = runCatching { viewModel.playerMediaInfo() }.getOrDefault(PlayerMediaInfo())
            delay(1_000)
        }
    }
    if (!enabled) return null
    val resolution = if (includeFormat) mediaInfo.videoWidth?.takeIf { it > 0 }?.let { width ->
        mediaInfo.videoHeight?.takeIf { it > 0 }?.let { height -> "${width}x$height" }
    } else null
    val codec = if (includeFormat) mediaInfo.videoCodec?.takeIf { it.isNotBlank() } else null
    val speed = uiState.playbackSpeed.takeIf { it > 0f }?.let(::playbackSpeedLabel)
    return listOfNotNull(resolution, codec, speed)
        .joinToString("  •  ")
        .takeIf { it.isNotBlank() }
}

private fun playbackSpeedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

@Composable
internal fun PlayerBadges(
    badges: List<StreamBadge>,
    modifier: Modifier = Modifier
) {    Layout(
        content = {
            badges.forEach { badge ->
                if (badge.imageURL.isBlank()) {
                    // Built-in text badges (resolution, HDR, codec, audio) match the genre chips:
                    // a translucent pill with a thin light rim and a semibold label.
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = badge.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                } else {
                    // Pack badges keep their own image and the shared glass backing.
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(GlassFill, RoundedCornerShape(8.dp))
                            .border(NuvioTheme.spacing.hairline, GlassRimColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        StreamImportedBadgeChip(badge = badge)
                    }
                }
            }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val placeables = measurables.map { it.measure(Constraints(maxWidth = constraints.maxWidth)) }
        var width = 0
        var visibleCount = 0
        for (placeable in placeables) {
            val next = if (visibleCount == 0) placeable.width else width + gap + placeable.width
            if (next > constraints.maxWidth) break
            width = next
            visibleCount++
        }
        val visible = placeables.take(visibleCount)
        val height = visible.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var x = 0
            visible.forEach { placeable ->
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width + gap
            }
        }
    }
}
