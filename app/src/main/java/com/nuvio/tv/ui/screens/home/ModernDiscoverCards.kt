package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection

/** A mix card's name and size, on a fade of the page colour that leaves the dealt posters clear. */
@Composable
internal fun BoxScope.DiscoverMixCardWords(name: String, shows: String, rtl: Boolean) {
    val page = NuvioTheme.colors.Background
    Box(
        Modifier
            .matchParentSize()
            .drawWithCache {
                val stops = arrayOf(
                    0f to page.copy(alpha = .86f),
                    .56f to page.copy(alpha = .5f),
                    .8f to page.copy(alpha = .05f),
                    1f to Color.Transparent
                )
                val brush = if (rtl) Brush.horizontalGradient(*stops, startX = size.width, endX = 0f)
                else Brush.horizontalGradient(*stops, startX = 0f, endX = size.width)
                onDrawBehind { drawRect(brush) }
            }
    )
    Column(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth(.62f)
            .padding(start = NuvioTheme.spacing.md, end = NuvioTheme.spacing.xs, bottom = NuvioTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                textDirection = name.contentTextDirection()
            ),
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            Icon(
                imageVector = Icons.Default.Shuffle,
                contentDescription = null,
                tint = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = shows,
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Why Discover picked the title, on a line of its own in the hero. */
@Composable
internal fun HeroDiscoverLine(reason: String, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = reason,
        modifier = modifier.fillMaxWidth(),
        style = style.copy(fontWeight = FontWeight.SemiBold),
        color = NuvioTheme.colors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** With Discover's line shown, the description gives up a line, so the rows below stay where they were. */
internal fun heroDescriptionLines(maxLines: Int, discoverLine: Boolean): Int =
    if (discoverLine) (maxLines - 1).coerceAtLeast(1) else maxLines

/** The logos of a mix's shows, side by side in the hero. */
@Composable
internal fun HeroLogoRow(logos: List<String>, scale: Float, modifier: Modifier = Modifier) {
    val height = NuvioTheme.spacing.xl * scale
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        logos.forEach { logo ->
            AsyncImage(
                model = logo,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.height(height).widthIn(max = height * 3.2f)
            )
        }
    }
}
