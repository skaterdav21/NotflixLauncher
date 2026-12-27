package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.NuvioTile
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.domain.model.CardDepthSurface
import com.nuvio.tv.ui.components.FocusMarqueeText
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.components.nuvioCardDepth
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/**
 * A search results row for Live TV and On Demand, laid out like Nuvio's own catalog rows in
 * search (same heading, spacing and card size), so all of search looks the same.
 */
@Composable
internal fun SearchResultsRow(
    title: String,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl, bottom = NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
        }
        LazyRow(
            contentPadding = PaddingValues(start = NuvioTheme.spacing.xxxl, end = 200.dp),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
            content = content
        )
    }
}

/**
 * One result, drawn the way Nuvio draws addon results (poster card with its focus ring and
 * zoom, title and lines of text under it), instead of the guide-style box around everything.
 * With no poster, [logo] (a channel logo) sits in the middle of the card, uncropped.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SearchResultCard(
    title: String,
    lines: List<String>,
    poster: String?,
    logo: String?,
    modifier: Modifier = Modifier,
    posterCardStyle: PosterCardStyle = PosterCardDefaults.Style,
    badge: (@Composable BoxScope.() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = remember(posterCardStyle.cornerRadius) { RoundedCornerShape(posterCardStyle.cornerRadius) }
    val depth = LocalCardDepthStyle.current
    val spoken = (listOf(title) + lines).joinToString(", ")
    val pictured = !poster.isNullOrBlank() || !logo.isNullOrBlank()
    Column(modifier = Modifier.width(posterCardStyle.width)) {
        NuvioTile(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
            shape = shape,
            fill = Color.Transparent
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(posterCardStyle.height)
                    .clip(shape)
                    .nuvioCardDepth(shape = shape, surface = CardDepthSurface.POSTERS, style = depth)
                    .background(NuvioTheme.colors.BackgroundCard),
                contentAlignment = Alignment.Center
            ) {
                when {
                    !poster.isNullOrBlank() -> AsyncImage(
                        model = poster,
                        contentDescription = spoken,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    !logo.isNullOrBlank() -> AsyncImage(
                        model = logo,
                        contentDescription = spoken,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(18.dp)
                    )
                    else -> Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = NuvioTheme.colors.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                badge?.invoke(this)
            }
        }
        // Under the card, not in it: with a picture, the card says all of this itself.
        Column(modifier = Modifier.fillMaxWidth().padding(top = NuvioTheme.spacing.sm).then(if (pictured) Modifier.clearAndSetSemantics { } else Modifier)) {
            FocusMarqueeText(
                text = title,
                focused = focused,
                style = MaterialTheme.typography.titleMedium,
                color = NuvioTheme.colors.TextPrimary
            )
            lines.forEach { line ->
                Spacer(Modifier.height(2.dp))
                FocusMarqueeText(
                    text = line,
                    focused = focused,
                    style = MaterialTheme.typography.labelMedium,
                    color = NuvioTheme.extendedColors.textSecondary
                )
            }
        }
    }
}

/**
 * A wide result for channels, whose names are long ("US: Spectrum News 1 Kentucky HD"): a small
 * picture on the left and the show and the channel's whole name (two lines each) on the right,
 * so nothing has to scroll to be read. [thumbText] stands in when there's no picture.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SearchResultWideCard(
    title: String,
    lines: List<String>,
    poster: String?,
    logo: String?,
    thumbText: String,
    modifier: Modifier = Modifier,
    posterCardStyle: PosterCardStyle = PosterCardDefaults.Style,
    badge: (@Composable BoxScope.() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val shape = remember(posterCardStyle.cornerRadius) { RoundedCornerShape(posterCardStyle.cornerRadius) }
    val depth = LocalCardDepthStyle.current
    NuvioTile(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        fill = NuvioTheme.colors.BackgroundCard
    ) {
        // A fixed card height: long names end in "…" here (the List view shows them whole).
        Row(modifier = Modifier.fillMaxWidth().height(WIDE_CARD_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(WIDE_THUMB_WIDTH)
                    .fillMaxSize()
                    .clip(shape)
                    .nuvioCardDepth(shape = shape, surface = CardDepthSurface.POSTERS, style = depth),
                contentAlignment = Alignment.Center
            ) {
                when {
                    !poster.isNullOrBlank() -> AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    !logo.isNullOrBlank() -> AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(8.dp))
                    else -> Text(text = thumbText, style = MaterialTheme.typography.titleLarge, color = NuvioTheme.colors.TextSecondary, maxLines = 1)
                }
                badge?.invoke(this)
            }
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    // A third line when there is no separate channel line under it.
                    maxLines = if (lines.size <= 1) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                lines.forEachIndexed { i, line ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelMedium,
                        color = NuvioTheme.extendedColors.textSecondary,
                        maxLines = if (i == 0) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private val WIDE_CARD_HEIGHT = 104.dp
private val WIDE_THUMB_WIDTH = 72.dp

/**
 * The list view: one channel per line, full width. The show, the channel's whole name and the
 * playlist sit side by side, so long names have room and nothing is cut off.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SearchResultListRow(
    title: String,
    channel: String?,
    playlist: String?,
    poster: String?,
    logo: String?,
    thumbText: String,
    modifier: Modifier = Modifier,
    posterCardStyle: PosterCardStyle = PosterCardDefaults.Style,
    badge: (@Composable BoxScope.() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val shape = remember(posterCardStyle.cornerRadius) { RoundedCornerShape(posterCardStyle.cornerRadius) }
    val depth = LocalCardDepthStyle.current
    NuvioTile(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        fill = NuvioTheme.colors.BackgroundCard
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(64.dp)
                    .clip(shape)
                    .nuvioCardDepth(shape = shape, surface = CardDepthSurface.POSTERS, style = depth),
                contentAlignment = Alignment.Center
            ) {
                when {
                    !poster.isNullOrBlank() -> AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    !logo.isNullOrBlank() -> AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
                    else -> Text(text = thumbText, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 1)
                }
                badge?.invoke(this)
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.weight(1.1f).padding(vertical = 8.dp)
            )
            if (channel != null) {
                Spacer(Modifier.width(14.dp))
                Text(
                    text = channel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.extendedColors.textSecondary,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp)
                )
            }
            if (playlist != null) {
                Spacer(Modifier.width(14.dp))
                Text(
                    text = playlist,
                    style = MaterialTheme.typography.labelMedium,
                    color = NuvioTheme.extendedColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp)
                )
            }
        }
    }
}
