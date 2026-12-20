@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.nuvio.tv.R
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.livetv.ui.okTapOrHold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.ui.theme.NuvioTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SectionTitle(text: String, color: Color = NuvioTheme.colors.TextSecondary) {
    LiveText(
        text.uppercase(),
        size = 13.sp,
        weight = FontWeight.Bold,
        color = color,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
internal fun EmptyNote(text: String) {
    LiveText(text, size = 14.sp, color = NuvioTheme.colors.TextTertiary, modifier = Modifier.padding(top = 4.dp))
}

/** A card's look: the guide's tile color, the theme's focus color and ring when highlighted. */
@Composable
internal fun cardColors(focused: Boolean): Pair<Color, Color> {
    val colors = NuvioTheme.colors
    return (if (focused) colors.FocusBackground else com.nuvio.tv.livetv.ui.guideSurface()) to
        (if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge)
}

/**
 * A recording's picture, like Nuvio's landscape cards: the show's backdrop with its title logo
 * over the bottom (or the title in text when there's no logo). With no backdrop found, the
 * channel's logo on the tile color, with the title under it.
 */
@Composable
internal fun ArtThumb(
    art: RecordingArt?,
    channelLogo: String?,
    title: String,
    modifier: Modifier,
    /** Smaller title and logo (the Recording Now card). */
    compact: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant())
    ) {
        if (art?.backdrop != null) {
            AsyncImage(
                model = art.backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Darker toward the bottom, so the logo and the progress bar stand out.
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.8f)
                    )
                )
            )
            if (art.logo != null) {
                AsyncImage(
                    model = art.logo,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, end = 12.dp, bottom = if (compact) 10.dp else 16.dp)
                        .fillMaxWidth(if (compact) 0.75f else 0.6f)
                        .fillMaxHeight(0.36f)
                )
            } else {
                LiveText(
                    title,
                    size = if (compact) 13.sp else 17.sp,
                    weight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, end = 12.dp, bottom = if (compact) 10.dp else 16.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (channelLogo != null) {
                    AsyncImage(
                        model = channelLogo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.5f).height(if (compact) 36.dp else 52.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                }
                LiveText(
                    title,
                    size = if (compact) 13.sp else 15.sp,
                    weight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 2,
                    align = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        content()
    }
}

@Composable
private fun RecTag() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(LIVE_RED)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        LiveText(stringResource(R.string.iptv_recordings_rec), size = 12.sp, weight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
internal fun ProgressLine(fraction: Float, color: Color, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

/** What's recording now, as a thin strip: REC, title, channel and times, how far along, Watch and Stop. */
@Composable
internal fun RecordingNowCard(
    rec: LiveTvRecording,
    nowMs: Long,
    onWatch: () -> Unit,
    onStop: () -> Unit,
    onMenu: () -> Unit
) {
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    var watchFocused by remember { mutableStateOf(false) }
    var stopFocused by remember { mutableStateOf(false) }
    val (bg, ring) = cardColors(watchFocused || stopFocused)
    val time = SimpleDateFormat(com.nuvio.tv.livetv.ui.LiveClock.timePattern(), Locale.getDefault())
    val from = rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs
    val to = rec.programStopMs.takeIf { it > 0 } ?: rec.stopAtMs
    // Catch-up downloads come faster than the show and have a long time limit: go by how much
    // is saved against the show's length (show plus extra time when known), not the time limit.
    val catchupLenSec = if (rec.fromCatchup) rec.expectedSec.takeIf { it > 0 } ?: (rec.programStopMs - rec.programStartMs).takeIf { it > 0 }?.div(1000.0) else null
    val fraction = when {
        catchupLenSec != null -> (rec.durationSec / catchupLenSec).toFloat().coerceIn(0f, 1f)
        rec.stopAtMs > rec.startedAtMs -> ((nowMs - rec.startedAtMs).toFloat() / (rec.stopAtMs - rec.startedAtMs))
        else -> 0f
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RecTag()
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(rec.title + (rec.episode?.let { " · $it" } ?: ""), size = 16.sp, weight = FontWeight.Bold, marquee = watchFocused || stopFocused)
            val status = when {
                rec.durationSec <= 0 -> stringResource(R.string.iptv_recui_starting) + (rec.problem?.let { " ($it)" } ?: "")
                else -> stringResource(R.string.iptv_recui_recorded_length, durationLabel(androidx.compose.ui.platform.LocalContext.current, rec.durationSec)) + (rec.problem?.let { " · $it" } ?: "")
            }
            LiveText(
                listOf(rec.channelName, time.format(Date(from)) + " – " + time.format(Date(to)), status).joinToString(" · "),
                size = 13.sp,
                color = colors.TextSecondary
            )
        }
        Spacer(Modifier.width(14.dp))
        ProgressLine(fraction, LIVE_RED, Modifier.width(140.dp))
        Spacer(Modifier.width(16.dp))
        PillButton(stringResource(R.string.iptv_recui_watch), primary = true, onFocus = { watchFocused = it }, onClick = onWatch, onMenu = onMenu)
        Spacer(Modifier.width(10.dp))
        PillButton(stringResource(R.string.iptv_recui_stop), primary = false, onFocus = { stopFocused = it }, onClick = onStop, onMenu = onMenu)
    }
}

@Composable
internal fun PillButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onFocus: (Boolean) -> Unit,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(50)
    val bg = when {
        primary -> colors.Secondary
        focused -> colors.FocusBackground
        else -> com.nuvio.tv.livetv.ui.guideSurfaceVariant()
    }
    val fg = if (primary) colors.OnSecondary else colors.TextPrimary
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(bg)
            .border(2.dp, if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge, shape)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            )
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        LiveText(label, size = 16.sp, weight = FontWeight.SemiBold, color = fg)
    }
}

/** A round gear button the height of [PillButton], in the same look. */
@Composable
internal fun RecordingsGearButton(onClick: () -> Unit) {
    val gearLabel = stringResource(R.string.iptv_recui_gear_a11y)
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (focused) colors.FocusBackground else com.nuvio.tv.livetv.ui.guideSurfaceVariant())
            .border(2.dp, if (focused) colors.FocusRing else com.nuvio.tv.livetv.ui.GuideGlassEdge, androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = gearLabel }
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.tv.material3.Icon(
            androidx.compose.material.icons.Icons.Default.Settings,
            contentDescription = null,
            tint = colors.TextPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}
