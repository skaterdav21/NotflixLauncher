@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.ui.theme.NuvioTheme
import java.util.Locale

/** The same title written a little differently ("The Chase", "the chase ") finds the same poster. */
internal fun posterKey(title: String): String = title.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

/** Recorded, Scheduled or Series: the one you're on filled in, the highlight its own ring. Highlighting it opens it. */
@Composable
internal fun RecordingsTab(label: String, count: Int, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val accent = colors.Secondary
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .height(42.dp)
            .clip(shape)
            .background(
                when {
                    selected -> accent
                    focused -> colors.FocusBackground
                    else -> Color.Transparent
                }
            )
            .border(
                2.dp,
                when {
                    focused -> colors.FocusRing
                    else -> Color.Transparent
                },
                shape
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && !selected) onSelect()
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSelect
            )
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(
            label,
            size = 17.sp,
            weight = FontWeight.SemiBold,
            color = when {
                selected -> colors.OnSecondary
                focused -> colors.TextPrimary
                else -> colors.TextSecondary
            }
        )
        if (count > 0) {
            Spacer(Modifier.width(8.dp))
            LiveText("$count", size = 14.sp, color = if (selected) colors.OnSecondary.copy(alpha = 0.8f) else colors.TextTertiary)
        }
    }
}

/**
 * A show's portrait poster, like the guide's. With no poster found, the channel's logo on the
 * tile color with the title under it.
 */
@Composable
internal fun PosterThumb(
    poster: String?,
    channelLogo: String?,
    title: String,
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(liveCorner()))
            .background(com.nuvio.tv.livetv.ui.guideSurfaceVariant())
    ) {
        if (poster != null) {
            AsyncImage(
                model = poster,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // A little darker at the bottom, so the progress bar and labels stand out.
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.7f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.6f)
                    )
                )
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (channelLogo != null) {
                    AsyncImage(
                        model = channelLogo,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(0.7f).height(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }
                LiveText(
                    title,
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 3,
                    align = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        content()
    }
}

/** A series (or a repeating recording) set to record: its poster, then the title and how it records. */
@Composable
internal fun SeriesPosterCard(
    title: String,
    poster: String?,
    channelLogo: String?,
    line: String,
    channel: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onClick(); true } else false
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onClick
            ),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        PosterThumb(
            poster, channelLogo, title,
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
        )
        LiveText(title, size = 14.sp, weight = FontWeight.SemiBold, marquee = focused)
        LiveText(line, size = 12.sp, color = colors.TextSecondary)
        LiveText(channel, size = 12.sp, color = colors.TextTertiary)
    }
}

/** A finished recording: its poster with how much you've watched, then title, day and length. */
@Composable
internal fun RecordedCard(
    rec: LiveTvRecording,
    poster: String?,
    resumeFraction: Float?,
    modifier: Modifier,
    /** Watched to the end (or marked watched): a tick on the picture, as in a show's folder. */
    watched: Boolean = false,
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    val failed = rec.status == RecordingStatus.FAILED
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onMenu(); true } else false
            }
            .okTapOrHold(onTap = onClick, onHold = onMenu)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onMenu
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PosterThumb(
            poster, rec.channelLogo, rec.title,
            Modifier
                // The same room a show folder leaves for its stacked edge, so posters line up.
                .padding(top = 10.dp)
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .border(2.dp, if (focused) colors.FocusRing else Color.Transparent, shape)
        ) {
            resumeFraction?.let { f ->
                ProgressLine(
                    f, colors.Secondary,
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }
            if (watched) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(50))
                        .background(colors.Secondary).padding(horizontal = 8.dp, vertical = 2.dp)
                ) { LiveText("✓", size = 13.sp, weight = FontWeight.Bold, color = colors.Background) }
            }
        }
        LiveText(
            rec.title + (rec.episode?.let { " · $it" } ?: ""),
            size = 14.sp,
            weight = FontWeight.SemiBold,
            color = if (focused) colors.TextPrimary else colors.TextPrimary.copy(alpha = 0.9f),
            marquee = focused
        )
        LiveText(
            if (failed) rec.problem ?: stringResource(R.string.iptv_recui_couldnt_record)
            else listOfNotNull(
                shortDayLabel(androidx.compose.ui.platform.LocalContext.current, rec.programStartMs.takeIf { it > 0 } ?: rec.startedAtMs),
                // Started but not finished: how much is left, instead of the full length.
                resumeFraction?.takeIf { rec.durationSec > 0 && !watched }
                    ?.let { f -> stringResource(R.string.iptv_recui_min_left, (((1f - f) * rec.durationSec) / 60f).toInt().coerceAtLeast(1)) }
                    ?: durationLabel(androidx.compose.ui.platform.LocalContext.current, rec.durationSec).takeIf { rec.durationSec > 0 }
            ).joinToString(" · ") + (rec.problem?.let { " · $it" } ?: ""),
            size = 12.sp,
            color = if (failed) colors.Error else colors.TextSecondary
        )
        CommercialStatusLine(rec)
    }
}
