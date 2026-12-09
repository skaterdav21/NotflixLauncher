package com.nuvio.tv.ui.screens.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.downloads.VodDownloads
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import java.io.File

/**
 * The Downloads view of Library: titles saved to this device, as posters.
 *
 * A title still saving shows its progress over its own artwork, the way a streaming app does,
 * rather than living in a separate management screen. Only a download has artwork to show, which
 * is why recordings are not part of this view.
 */
@Composable
internal fun LibraryDownloadsHeader(count: Int, activeCount: Int = 0) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
        Text(
            text = stringResource(R.string.library_downloads_title),
            style = MaterialTheme.typography.headlineSmall,
            color = NuvioTheme.colors.TextPrimary
        )
        Text(
            text = when {
                count == 0 && activeCount == 0 -> stringResource(R.string.library_downloads_empty)
                activeCount > 0 -> stringResource(R.string.library_downloads_summary_active, count, activeCount)
                else -> stringResource(R.string.library_downloads_summary, count)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary
        )
    }
}

/**
 * One poster per download.
 *
 * While it is still saving, the artwork is dimmed and a ring in the middle shows how far along it
 * is, with the percentage under it: the same card, rather than a row in another screen.
 *
 * The picture is the copy saved with the download when there is one, so it still draws after the
 * image cache is cleared or the add-on has gone; the stored URL is the fallback, and the title is
 * the last resort.
 */
@Composable
internal fun LibraryDownloadCard(
    card: VodDownloads.State.Card,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    focusModifier: Modifier = Modifier
) {
    val posterModel = downloadPosterModel(card)
    val saving = card.downloading.firstOrNull()
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    // Focus rings and scales the poster alone, so the title and episode line under it stay still —
    // they are the caption, not the thing being selected.
    Column(
        modifier = focusModifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
    ) {
    Card(
        onClick = {
            // A long press already ran its own action; do not also fire the plain click.
            if (longPressTriggered) longPressTriggered = false else onClick()
        },
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (onLongClick == null) return@onPreviewKeyEvent false
            if (native.action == AndroidKeyEvent.ACTION_DOWN &&
                native.keyCode == AndroidKeyEvent.KEYCODE_MENU
            ) {
                longPressTriggered = true
                onLongClick()
                return@onPreviewKeyEvent true
            }
            if (longPressKeyTracker.handle(native, ::downloadIsSelectKey) {
                    longPressTriggered = true
                    onLongClick()
                }
            ) {
                if (native.action == AndroidKeyEvent.ACTION_UP) longPressTriggered = false
                return@onPreviewKeyEvent true
            }
            if (native.action == AndroidKeyEvent.ACTION_UP && longPressTriggered &&
                (downloadIsSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU)
            ) {
                longPressTriggered = false
                return@onPreviewKeyEvent true
            }
            false
        },
        colors = CardDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.Transparent
        ),
        scale = CardDefaults.scale(focusedScale = 1.04f, pressedScale = 0.98f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            if (posterModel != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(posterModel)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                // No artwork: the title on its own, rather than an empty tile.
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(NuvioTheme.spacing.sm)
                    )
                }
            }
            if (saving != null) {
                SavingOverlay(item = saving, showCount = card.isSeries)
            } else if (card.isSeries && card.episodeCount > 1) {
                EpisodeCountBadge(count = card.episodeCount)
            }
        }
    }
        Text(
            text = card.title,
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // The sub-line says what the poster stands for: "3 episodes", or the episode's own name
        // for a show with only one saved. A film has nothing to add here.
        if (card.isSeries) {
            Text(
                text = if (card.episodeCount > 1) {
                    stringResource(R.string.library_downloads_episode_count, card.episodeCount)
                } else {
                    card.items.first().episodeLabel()
                },
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The remote's "OK" keys, for the long-press tracker. */
private fun downloadIsSelectKey(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER

/** "S1 E2", or the episode's own name when it has one, else nothing. */
private fun VodDownloads.Item.episodeLabel(): String {
    val number = episode ?: return episodeTitle.orEmpty()
    val seasonPart = season?.let { "S$it " }.orEmpty()
    return episodeTitle?.takeIf { it.isNotBlank() }?.let { "$seasonPart" + "E$number · $it" }
        ?: "$seasonPart" + "E$number"
}

/** A corner mark telling how many episodes a show's poster is holding. */
@Composable
private fun EpisodeCountBadge(count: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(NuvioTheme.spacing.sm),
        contentAlignment = Alignment.TopEnd
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = stringResource(R.string.library_downloads_episode_count, count),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

/**
 * The ring and percentage over a poster that is still saving.
 *
 * The percentage is percent of bytes when the server said how large the file is, and otherwise
 * how much has arrived, so it never sits at a fake number: with no size there is simply no
 * percentage and only the ring moves.
 */
@Composable
private fun SavingOverlay(item: VodDownloads.Item, showCount: Boolean) {
    val total = item.totalBytes?.takeIf { it > 0L }
    val fraction = total?.let { (item.bytesDownloaded.toFloat() / it.toFloat()).coerceIn(0f, 1f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            DownloadProgressRing(fraction = fraction, modifier = Modifier.size(56.dp))
            Text(
                text = if (fraction != null) "${(fraction * 100).toInt()}%"
                else stringResource(R.string.library_downloads_saving),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            // For a show, say which episode is the one saving: the poster stands for all of them.
            if (showCount) {
                Text(
                    text = item.episodeLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** A ring that fills clockwise as [fraction] goes from 0 to 1; a turning arc when it is null. */
@Composable
private fun DownloadProgressRing(fraction: Float?, modifier: Modifier = Modifier) {
    // Only runs while there is no size to show: the arc turns so it never looks frozen. A ring
    // with a real fraction is redrawn on each progress update instead.
    val spin: Float = if (fraction == null) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "download-ring")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(
                    durationMillis = 1100,
                    easing = androidx.compose.animation.core.LinearEasing
                )
            ),
            label = "download-ring-angle"
        )
        angle
    } else {
        0f
    }
    val accent = NuvioTheme.colors.FocusBackground

    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.12f
        val inset = stroke / 2f
        val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = Color.White.copy(alpha = 0.28f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
            size = arcSize,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
        )
        val sweep = if (fraction != null) 360f * fraction else 90f
        val start = if (fraction != null) -90f else spin - 90f
        if (sweep > 0f) {
            drawArc(
                color = accent,
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            )
        }
    }
}

/** The saved artwork if it is still there, else its URL, else nothing. */
internal fun downloadPosterModel(card: VodDownloads.State.Card): Any? =
    card.posterFile?.takeIf { runCatching { File(it).exists() }.getOrDefault(false) }
        ?: card.poster?.takeIf { it.isNotBlank() }
