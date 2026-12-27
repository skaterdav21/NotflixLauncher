@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.components.skinCard
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.util.towardEnd
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.tv.mobile.MobileTouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlin.math.roundToInt
import com.nuvio.tv.ui.components.NuvioPlayerCard
import com.nuvio.tv.ui.components.NuvioStepButton
import com.nuvio.tv.ui.components.skinShape

/**
 * Manual zoom (adapted from TuvoraTV, GPL-3.0): width, height and position on top of the aspect mode, one D-pad row per
 * axis. It slides in from the right like the chapters, episodes and sources panels and is styled like them, but
 * stays a Dialog (like the speed picker) so it owns focus and Back. There is no scrim and the window is NOT dimmed,
 * because the whole point is watching the picture change while adjusting.
 */
@Composable
internal fun VideoZoomDialog(
    zoom: VideoZoom,
    onAdjust: (VideoZoomAxis, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = { if (!closing) { closing = true; shown.targetState = false } }
    // Dismiss once the panel has slid out, so it leaves the way it came in.
    LaunchedEffect(shown.isIdle, shown.currentState) {
        if (closing && shown.isIdle && !shown.currentState) onDismiss()
    }
    LaunchedEffect(Unit) {
        delay(PANEL_SLIDE_MS.toLong())
        runCatching { firstFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            AnimatedVisibility(
                visibleState = shown,
                enter = slideInHorizontally(tween(PANEL_SLIDE_MS)) { it.towardEnd(isRtl) },
                exit = slideOutHorizontally(tween(PANEL_SLIDE_MS)) { it.towardEnd(isRtl) },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(520.dp)
                        .skinPanel(
                            RoundedCornerShape(topStart = NuvioTheme.spacing.lg, bottomStart = NuvioTheme.spacing.lg),
                            border = null,
                            kind = SkinPanelKind.OVER_VIDEO
                        )
                        .padding(NuvioTheme.spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.player_zoom_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = NuvioTheme.colors.TextPrimary,
                                modifier = Modifier.spokenHeading(),
                            )
                            Text(
                                text = VideoZoomPolicy.scaleLabel(zoom),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NuvioTheme.colors.TextSecondary,
                            )
                        }
                        DialogButton(
                            text = stringResource(R.string.episodes_panel_close),
                            onClick = close,
                            isPrimary = false,
                        )
                    }
                    Spacer(Modifier.size(NuvioTheme.spacing.sm))
                    ZoomRow(
                        label = stringResource(R.string.player_zoom_both),
                        value = VideoZoomPolicy.scaleLabel(zoom),
                        onDecrease = { onAdjust(VideoZoomAxis.Both, -1) },
                        onIncrease = { onAdjust(VideoZoomAxis.Both, +1) },
                        decreaseModifier = Modifier.focusRequester(firstFocus),
                    )
                    ZoomRow(
                        label = stringResource(R.string.player_zoom_width),
                        value = percent(zoom.scaleX),
                        onDecrease = { onAdjust(VideoZoomAxis.Width, -1) },
                        onIncrease = { onAdjust(VideoZoomAxis.Width, +1) },
                    )
                    ZoomRow(
                        label = stringResource(R.string.player_zoom_height),
                        value = percent(zoom.scaleY),
                        onDecrease = { onAdjust(VideoZoomAxis.Height, -1) },
                        onIncrease = { onAdjust(VideoZoomAxis.Height, +1) },
                    )
                    ZoomRow(
                        label = stringResource(R.string.player_zoom_position_horizontal),
                        value = signedPercent(zoom.panX),
                        onDecrease = { onAdjust(VideoZoomAxis.PanX, -1) },
                        onIncrease = { onAdjust(VideoZoomAxis.PanX, +1) },
                    )
                    ZoomRow(
                        label = stringResource(R.string.player_zoom_position_vertical),
                        value = signedPercent(zoom.panY),
                        onDecrease = { onAdjust(VideoZoomAxis.PanY, -1) },
                        onIncrease = { onAdjust(VideoZoomAxis.PanY, +1) },
                    )
                    Spacer(Modifier.size(NuvioTheme.spacing.xs))
                    NuvioPlayerCard(
                        onClick = onReset,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(NuvioTheme.radii.xl),
                        fill = NuvioTheme.colors.BackgroundCard,
                        focusFill = NuvioTheme.colors.FocusBackground,
                        lift = 1.01f
                    ) {
                        Text(
                            text = stringResource(R.string.player_zoom_reset),
                            style = MaterialTheme.typography.titleMedium,
                            color = NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val PANEL_SLIDE_MS = 220

@Composable
private fun ZoomRow(
    label: String,
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    decreaseModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .skinCard(RoundedCornerShape(NuvioTheme.radii.xl), NuvioTheme.colors.BackgroundCard)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        ZoomStepButton(icon = Icons.Default.Remove, spokenLabel = "$label, ${stringResource(R.string.cd_decrease)}", onClick = onDecrease, modifier = decreaseModifier)
        Box(
            modifier = Modifier
                .widthIn(min = 96.dp)
                .clip(skinShape(NuvioTheme.skin.parts.overlayCorner))
                .background(Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, // Said again after each step
            )
        }
        ZoomStepButton(icon = Icons.Default.Add, spokenLabel = "$label, ${stringResource(R.string.cd_increase)}", onClick = onIncrease)
    }
}

@Composable
private fun ZoomStepButton(icon: ImageVector, spokenLabel: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    NuvioStepButton(icon, spokenLabel, onClick, modifier, focusFill = NuvioTheme.colors.FocusBackground)

private fun percent(value: Float): String = "${(value * 100).roundToInt()}%"

private fun signedPercent(value: Float): String {
    val p = (value * 100).roundToInt()
    return if (p > 0) "+$p%" else "$p%"
}
