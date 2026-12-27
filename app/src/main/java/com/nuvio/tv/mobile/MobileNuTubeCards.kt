package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.CardMarks
import com.nuvio.tv.youtube.NuTubeChannelPictures
import com.nuvio.tv.youtube.NuTubeColors
import com.nuvio.tv.youtube.YouTubeThumbnailPreview
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtItem
import com.nuvio.tv.youtube.YtKind
import com.nuvio.tv.youtube.cardInfoLines
import com.nuvio.tv.youtube.openChannel

/*
 * What stands in nuTube's pages on an upright phone (MobileNuTubeFeed.kt), as the YouTube app has them: a tap plays or
 * opens, press and hold or the three dots open its menu.
 */

/** A video across the page: its picture, then the channel's picture (not on the channel's [ownPage]) beside the name, the channel, views and time, and under those Like, Comments and Save. [preview]: it plays without sound. */
@Composable
internal fun LargeVideo(item: YtItem, viewModel: YouTubeViewModel, wide: Boolean, ownPage: Boolean, preview: Boolean, onPlay: () -> Unit, onMenu: () -> Unit) {
    val (channel, facts) = remember(item) { cardInfoLines(item) }
    Column(Modifier.fillMaxWidth().mobileHold(onMenu).clickable(role = Role.Button, onClick = onPlay)) {
        VideoPicture(item, Modifier.fillMaxWidth(), if (wide) null else RoundedCornerShape(NuvioTheme.radii.lg), large = true) {
            if (preview) YouTubeThumbnailPreview(item, viewModel, silent = true)
        }
        Row(
            Modifier.fillMaxWidth().padding(start = if (wide) NUTUBE_EDGE else 0.dp, top = NuvioTheme.spacing.md, bottom = if (item.kind == YtKind.VIDEO) NuvioTheme.spacing.sm else NuvioTheme.spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            if (channel != null && item.kind == YtKind.VIDEO && !ownPage) {
                LaunchedEffect(channel) { NuTubeChannelPictures.find(viewModel, item, channel) }
                val known = NuTubeChannelPictures.of(channel)
                val id = item.channelId ?: known?.id
                ChannelPicture(
                    known?.picture, channel, 40.dp,
                    if (id != null) Modifier.clickable(role = Role.Button) { viewModel.openChannel(id, channel) } else Modifier
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                Name(item.title, 2)
                // One line: a long channel name gives way to the views and time.
                Row {
                    if (channel != null) Facts(channel, 1, Modifier.weight(1f, fill = false))
                    if (facts.isNotBlank()) Facts(if (channel != null) DOT + facts else facts, 1)
                }
                if (item.kind == YtKind.VIDEO) QuickButtons(item, viewModel)
            }
            MenuDots(onMenu)
        }
    }
}

/** A video on one line, for History and playlists: its picture, then its name, channel and views beside it. */
@Composable
internal fun SmallVideo(item: YtItem, modifier: Modifier, onPlay: () -> Unit, onMenu: () -> Unit) {
    val (channel, facts) = remember(item) { cardInfoLines(item) }
    Row(
        Modifier.fillMaxWidth().mobileHold(onMenu).clickable(role = Role.Button, onClick = onPlay).then(modifier).padding(vertical = NuvioTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) {
        VideoPicture(item, Modifier.weight(SMALL_PICTURE), RoundedCornerShape(NuvioTheme.radii.md))
        Row(Modifier.weight(1f - SMALL_PICTURE)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                Name(item.title, 2)
                channel?.let { Facts(it, 1) }
                if (facts.isNotBlank()) Facts(facts, 1)
            }
            MenuDots(onMenu, Modifier.offset(x = NuvioTheme.spacing.md))
        }
    }
}

/** A Short: its upright picture with its name on it. */
@Composable
internal fun ShortCard(item: YtItem, modifier: Modifier, onPlay: () -> Unit, onMenu: () -> Unit) = Box(
    modifier.aspectRatio(2f / 3f).skinCard(RoundedCornerShape(NuvioTheme.radii.lg), NuvioTheme.colors.BackgroundCard)
        .mobileHold(onMenu).clickable(role = Role.Button, onClick = onPlay)
) {
    AsyncImage(item.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to NuTubeColors.Shade.copy(alpha = 0.8f))))
    Text(
        item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NuTubeColors.OnImage,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.BottomStart).padding(NuvioTheme.spacing.md)
    )
}

/** A channel a search found, on its own line. */
@Composable
internal fun ChannelLine(item: YtItem, modifier: Modifier, onOpen: () -> Unit, onMenu: () -> Unit) = Row(
    Modifier.fillMaxWidth().mobileHold(onMenu).clickable(role = Role.Button, onClick = onOpen).then(modifier).padding(vertical = NuvioTheme.spacing.md),
    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
    verticalAlignment = Alignment.CenterVertically,
) {
    ChannelPicture(item.thumbnail, item.title, 64.dp)
    Column(Modifier.weight(1f)) {
        Name(item.title, 1)
        val facts = remember(item) { listOfNotNull(item.author, item.meta).filter { it.isNotBlank() && it != item.title }.distinct().joinToString(DOT) }
        if (facts.isNotBlank()) Facts(facts, 1)
    }
}

/** A channel in a row of them (Subscriptions), with a dot when it has something new. */
@Composable
internal fun ChannelCircle(item: YtItem, onOpen: () -> Unit, onMenu: () -> Unit) = Column(
    Modifier.width(76.dp).mobileHold(onMenu).clickable(role = Role.Button, onClick = onOpen).padding(NuvioTheme.spacing.xs),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
) {
    Box {
        ChannelPicture(item.thumbnail, item.title, 56.dp)
        if (item.hasNew) Box(Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape).background(NuvioTheme.colors.Secondary))
    }
    Text(
        item.title, style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextSecondary,
        textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

/** A button across the page, its name in the middle. */
@Composable
internal fun PageWideButton(text: String, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false, selected: Boolean = false, enabled: Boolean = true) =
    NuvioActionButton(text, onClick, modifier, primary = primary, selected = selected, enabled = enabled, lift = false, textModifier = Modifier.fillMaxWidth(), maxLines = 2)

/** A channel's round picture, or the first letter of its name until there is one. */
@Composable
internal fun ChannelPicture(url: String?, name: String, size: Dp, modifier: Modifier = Modifier) =
    Box(Modifier.size(size).skinCard(CircleShape, NuvioTheme.colors.BackgroundElevated).then(modifier), Alignment.Center) {
        if (url.isNullOrBlank()) Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextSecondary)
        else AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }

/** A video's 16:9 picture; [shape] null: edge to edge. [over] is drawn on it, under its marks. */
@Composable
private fun VideoPicture(item: YtItem, modifier: Modifier, shape: Shape?, large: Boolean = false, over: @Composable () -> Unit = {}) =
    Box(modifier.aspectRatio(16f / 9f).let { if (shape != null) it.skinCard(shape, NuvioTheme.colors.BackgroundCard) else it.background(NuvioTheme.colors.BackgroundCard) }) {
        // A card's own picture is a TV card's size; across a phone YouTube's larger one is sharper. Old videos have none.
        val usual = item.thumbnail
        var missing by remember(usual) { mutableStateOf(false) }
        val sharper = item.videoId?.takeIf { large && !missing && !item.isLive && usual != null && "/vi/$it/" in usual }?.let { "https://i.ytimg.com/vi/$it/hq720.jpg" }
        AsyncImage(
            sharper ?: usual, contentDescription = null,
            contentScale = if (item.isShorts) ContentScale.Fit else ContentScale.Crop,
            onError = { if (sharper != null) missing = true },
            modifier = Modifier.fillMaxSize()
        )
        over()
        CardMarks(item)
    }

@Composable
private fun MenuDots(onMenu: () -> Unit, modifier: Modifier = Modifier) =
    Box(modifier.size(width = 44.dp, height = 40.dp).clickable(role = Role.Button, onClick = onMenu), Alignment.TopCenter) {
        Icon(Icons.Default.MoreVert, stringResource(R.string.mui_options), tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(20.dp))
    }

@Composable
private fun Name(text: String, lines: Int) =
    Text(text, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun Facts(text: String, lines: Int, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary, maxLines = lines, overflow = TextOverflow.Ellipsis)

internal const val DOT = " · "

/** How much of the page's width a small video's picture takes. */
private const val SMALL_PICTURE = 0.42f
