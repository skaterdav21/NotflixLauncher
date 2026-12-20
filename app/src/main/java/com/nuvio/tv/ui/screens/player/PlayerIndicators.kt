package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.mobile.mobileTap
import kotlinx.coroutines.delay
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.keepLtr
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.components.LoadingIndicator
import android.text.format.DateFormat
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import java.util.Date
import java.util.Locale

@Composable
private fun PlayerClockOverlay(
    currentPosition: Long,
    duration: Long,
    playbackSpeed: Float,
    isLive: Boolean = false
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    val timeFormatter = remember(context) { DateFormat.getTimeFormat(context) }

    LaunchedEffect(Unit) {
        while (true) {
            val current = System.currentTimeMillis()
            nowMs = current
            val delayMs = (1_000L - (current % 1_000L)).coerceAtLeast(250L)
            delay(delayMs)
        }
    }

    val effectiveSpeed = playbackSpeed.takeIf { it > 0f } ?: 1f
    val remainingMediaMs = (duration - currentPosition).coerceAtLeast(0L)
    val remainingMs = kotlin.math.ceil(remainingMediaMs.toDouble() / effectiveSpeed.toDouble()).toLong()
    val endTimeText = if (duration > 0L) {
        timeFormatter.format(Date(nowMs + remainingMs))
    } else {
        "--:--"
    }

    Column(
        modifier = Modifier
            .padding(horizontal = NuvioTheme.spacing.xxs, vertical = NuvioTheme.spacing.xxs),
        horizontalAlignment = Alignment.End
    ) {
        Text(
            text = timeFormatter.format(Date(nowMs)),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = Color.White.copy(alpha = 0.96f)
        )
        if (!isLive) {
            Text(
                text = stringResource(R.string.player_ends_at, endTimeText),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp),
                color = Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

@Composable
internal fun PlayerClockOverlayHost(viewModel: PlayerViewModel, playbackSpeed: Float) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()

    PlayerClockOverlay(
        currentPosition = playbackTimeline.currentPosition,
        duration = playbackTimeline.duration,
        playbackSpeed = playbackSpeed,
        isLive = playbackTimeline.isLive
    )
}

@Composable
internal fun SubtitleTimingDialogHost(
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
    subtitleDelayMs: Int,
    selectedAddonSubtitle: Subtitle?,
    cues: List<SubtitleSyncCue>,
    capturedVideoMs: Long?,
    statusMessage: String?,
    errorMessage: String?,
    isLoadingCues: Boolean,
    onCaptureNow: () -> Unit,
    onCueSelected: (SubtitleSyncCue) -> Unit
) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()

    SubtitleTimingDialog(
        modifier = modifier,
        currentPositionMs = playbackTimeline.currentPosition,
        subtitleDelayMs = subtitleDelayMs,
        selectedAddonSubtitle = selectedAddonSubtitle,
        cues = cues,
        capturedVideoMs = capturedVideoMs,
        statusMessage = statusMessage,
        errorMessage = errorMessage,
        isLoadingCues = isLoadingCues,
        onCaptureNow = onCaptureNow,
        onCueSelected = onCueSelected
    )
}

@Composable
internal fun AspectRatioIndicator(text: String) {
    val customAspectPainter = rememberRawSvgPainter(R.raw.ic_player_aspect_ratio)

    // Floating pill indicator for aspect ratio changes
    Row(
        modifier = Modifier
            .background(
                color = Color.Black.copy(alpha = 0.85f),
                shape = RoundedCornerShape(NuvioTheme.spacing.xl)
            )
            .padding(horizontal = 20.dp, vertical = NuvioTheme.spacing.md),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Icon background circle
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(
                    color = Color(0xFF3B3B3B),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = customAspectPainter,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))

        // Text
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = Color.White
        )
    }
}

@Composable
internal fun StreamSourceIndicator(text: String) {
    Row(
        modifier = Modifier
            .background(
                color = Color.Black.copy(alpha = 0.82f),
                shape = RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PlayerEngineSwitchIndicator(
    title: String,
    message: String
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.86f))
            .padding(horizontal = 22.dp, vertical = NuvioTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.SwapHoriz,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.92f),
            textAlign = TextAlign.Center
        )
    }
}

internal enum class SubtitleDelayFocusTarget {
    SLIDER,
    RESET,
    SYNC_LINE
}

@Composable
internal fun SubtitleDelayOverlay(
    subtitleDelayMs: Int,
    isResetButtonFocused: Boolean,
    isSyncLineButtonFocused: Boolean,
    isSliderFocused: Boolean,
    onResetDelay: () -> Unit,
    onOpenSyncByLine: () -> Unit,
    resetFocusRequester: FocusRequester,
    syncLineFocusRequester: FocusRequester,
    onResetFocused: () -> Unit = {},
    onSyncLineFocused: () -> Unit = {}
) {
    val fraction = ((subtitleDelayMs - SUBTITLE_DELAY_MIN_MS).toFloat() /
        (SUBTITLE_DELAY_MAX_MS - SUBTITLE_DELAY_MIN_MS).toFloat()).coerceIn(0f, 1f)
    val sliderAccent = if (isSliderFocused) Color(0xFF4AA3FF) else Color.White

    Column(
        modifier = Modifier
            .fillMaxWidth(0.6f)
            .clip(RoundedCornerShape(26.dp))
            .background(Color(0xCC0F0F0F))
            .padding(horizontal = 26.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.player_subtitle_delay),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White
            )
            Text(
                text = formatSubtitleDelay(subtitleDelayMs).keepLtr(),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White.copy(alpha = 0.95f)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(NuvioTheme.spacing.xl)
        ) {
            val thumbWidth = 22.dp
            val thumbOffset = (maxWidth - thumbWidth) * fraction

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(NuvioTheme.spacing.xs)
                    .clip(RoundedCornerShape(NuvioTheme.radii.xxs))
                    .align(AbsoluteAlignment.CenterLeft)
                    .background(Color.White.copy(alpha = 0.15f))
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(5) { index ->
                    val tickHeight = if (index == 2) 13.dp else 9.dp
                    Box(
                        modifier = Modifier
                            .width(NuvioTheme.spacing.hairline)
                            .height(tickHeight)
                            .background(sliderAccent.copy(alpha = if (isSliderFocused) 0.52f else 0.22f))
                    )
                }
            }

            Box(
                modifier = Modifier
                    .absoluteOffset(x = thumbOffset)
                    .align(AbsoluteAlignment.CenterLeft)
                    .width(thumbWidth)
                    .height(NuvioTheme.spacing.sm)
                    .clip(RoundedCornerShape(NuvioTheme.radii.sm))
                    .background(sliderAccent.copy(alpha = 0.95f))
            )
        }

        Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Card(
                onClick = onResetDelay,
                modifier = Modifier
                    .mobileTap(onClick = onResetDelay) // A finger tap in the mobile view
                    .weight(1f)
                    .focusRequester(resetFocusRequester)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            onResetFocused()
                        }
                    },
                colors = CardDefaults.colors(
                    containerColor = if (isResetButtonFocused) {
                        Color.White.copy(alpha = 0.22f)
                    } else {
                        Color.White.copy(alpha = 0.11f)
                    },
                    focusedContainerColor = Color.White.copy(alpha = 0.22f)
                ),
                shape = CardDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.subtitle_delay_reset),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }

            Card(
                onClick = onOpenSyncByLine,
                modifier = Modifier
                    .mobileTap(onClick = onOpenSyncByLine) // A finger tap in the mobile view
                    .weight(1f)
                    .focusRequester(syncLineFocusRequester)
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            onSyncLineFocused()
                        }
                    },
                colors = CardDefaults.colors(
                    containerColor = if (isSyncLineButtonFocused) {
                        Color.White.copy(alpha = 0.22f)
                    } else {
                        Color.White.copy(alpha = 0.11f)
                    },
                    focusedContainerColor = Color.White.copy(alpha = 0.22f)
                ),
                shape = CardDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.player_sync_line),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun formatSubtitleDelay(delayMs: Int): String {
    return String.format(Locale.US, "%+.3fs", delayMs / 1000f)
}

/**
 * Buffering indicator extracted into its own composable to isolate
 * recomposition scope. When [isBuffering] toggles, only this subtree
 * is recomposed — the rest of [PlayerScreen] is skipped by Compose.
 */
@Composable
internal fun PlayerBufferingIndicator(
    isBuffering: Boolean,
    showLoadingOverlay: Boolean,
    isTorrentStream: Boolean,
    torrentBufferingMessage: String?,
    torrentBufferingProgress: Float,
    modifier: Modifier = Modifier
) {
    if (!isBuffering || showLoadingOverlay) return

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (isTorrentStream && torrentBufferingMessage != null) {
            // Torrent rebuffer: spinner + download stats + progress bar
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LoadingIndicator()
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
                Text(
                    text = torrentBufferingMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.8f)
                )
                if (torrentBufferingProgress > 0f) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
                    Box(
                        modifier = Modifier
                            .width(200.dp)
                            .height(3.dp)
                            .background(
                                color = Color.White.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(torrentBufferingProgress.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(
                                    color = Color.White.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                                )
                        )
                    }
                }
            }
        } else {
            LoadingIndicator()
        }
    }
}
