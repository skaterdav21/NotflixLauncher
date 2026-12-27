package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import coil3.compose.rememberAsyncImagePainter
import com.nuvio.tv.youtube.channelNewestVideo
import com.nuvio.tv.youtube.wideBanner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.liskovsoft.youtubeapi.community.ChannelPost
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioRoundButton
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.youtube.NuTubeChannel
import com.nuvio.tv.youtube.NuTubePinnedChannels
import com.nuvio.tv.youtube.TabChip
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtUiState
import com.nuvio.tv.youtube.allTabs
import com.nuvio.tv.youtube.nameRes
import com.nuvio.tv.youtube.retryPage
import com.nuvio.tv.youtube.selectChannelTab
import com.nuvio.tv.youtube.toggleChannelPin
import com.nuvio.tv.youtube.toggleChannelSubscribe

/**
 * The top of a channel's page on an upright phone, as the YouTube app has it: its banner over the whole top, picture and name, what it says
 * about itself, Subscribe across the page with Pin beside it, then its tabs.
 */
@Composable
internal fun MobileNuTubeChannel(channel: NuTubeChannel, viewModel: YouTubeViewModel) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        val side = Modifier.padding(horizontal = NUTUBE_EDGE)
        // Its picture shows here, from behind the page (MobileChannelPicture): what follows starts where that fades out.
        Spacer(Modifier.height(channelPictureHeight() - HEADER_ROOM - PICTURE_FADE))
        Row(side, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            ChannelPicture(channel.avatar, channel.name, 80.dp)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                    Text(
                        channel.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).spokenHeading()
                    )
                    if (channel.verified) Icon(
                        Icons.Default.CheckCircle, stringResource(R.string.nutube_channel_verified),
                        tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(18.dp)
                    )
                }
                channel.handle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                val facts = channel.facts.joinToString(DOT).ifBlank { channel.subscribers?.let { stringResource(R.string.nutube_channel_subscriber_count, it) }.orEmpty() }
                if (facts.isNotBlank()) Facts(facts, 1)
            }
        }
        channel.about?.let { about ->
            var open by rememberSaveable(channel.id) { mutableStateOf(false) }
            Column(Modifier.clickable(role = Role.Button) { open = !open }.then(side).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                Text(
                    if (open) about else about.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary,
                    maxLines = if (open) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis
                )
                channel.links?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Row(side, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
            val pinned = remember(NuTubePinnedChannels.changes, channel.id) { NuTubePinnedChannels.isPinned(context, channel.id) }
            val pinIcon = if (pinned) Icons.Default.PushPin else Icons.Outlined.PushPin
            val pinLabel = stringResource(if (pinned) R.string.nutube_channel_pinned else R.string.nutube_channel_pin)
            val subscribed = channel.subscribed
            if (subscribed != null) {
                PageWideButton(
                    stringResource(if (subscribed) R.string.nutube_channel_subscribed else R.string.nutube_channel_subscribe),
                    { viewModel.toggleChannelSubscribe() }, Modifier.weight(1f), primary = !subscribed, enabled = !channel.busy
                )
                NuvioRoundButton(pinIcon, pinLabel, { toggleChannelPin(context, channel) }, selected = pinned)
            } else {
                PageWideButton(pinLabel, { toggleChannelPin(context, channel) }, Modifier.weight(1f), selected = pinned)
            }
        }
        val tabs = channel.allTabs
        if (tabs.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = NUTUBE_EDGE, vertical = NuvioTheme.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            tabs.forEach { tab -> TabChip(stringResource(tab.nameRes()), selected = channel.tab == tab, lift = false) { viewModel.selectChannelTab(tab) } }
        }
    }
}

/** Under the header while a tab has no videos to show: the wait, or why there are none. */
@Composable
internal fun ChannelTabNote(page: YtUiState, viewModel: YouTubeViewModel) = Column(
    Modifier.fillMaxWidth().padding(NuvioTheme.spacing.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
) {
    if (page.loading) LoadingIndicator() else {
        Text(page.error ?: stringResource(R.string.nutube_nothing_here), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        PageWideButton(stringResource(R.string.nutube_try_again), { viewModel.retryPage() }, Modifier.fillMaxWidth())
    }
}

/** A post from the channel: who and when, what it says (a tap opens a long one), its picture and likes. */
@Composable
internal fun ChannelPostCard(post: ChannelPost, channel: NuTubeChannel) {
    var open by rememberSaveable(post.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = NUTUBE_EDGE, vertical = NuvioTheme.spacing.sm)
            .skinCard(RoundedCornerShape(NuvioTheme.radii.lg), NuvioTheme.colors.BackgroundCard)
            .clickable(role = Role.Button) { open = !open }.padding(NuvioTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
            ChannelPicture(channel.avatar, channel.name, 36.dp)
            Column {
                Text(channel.name, style = MaterialTheme.typography.titleSmall, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                post.published?.let { Facts(it, 1) }
            }
        }
        if (post.text.isNotBlank()) Text(
            post.text, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary,
            maxLines = if (open) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis
        )
        post.picture?.let {
            AsyncImage(it, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().skinCard(RoundedCornerShape(NuvioTheme.radii.md), NuvioTheme.colors.BackgroundElevated))
        }
        post.likes?.takeIf { it.isNotBlank() }?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ThumbUp, stringResource(R.string.nutube_comment_likes), tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(16.dp))
                Facts(it, 1)
            }
        }
    }
}

/** YouTube's banner on a phone is a wide strip. */
/** The page's top line (Back, Search, your picture), which lies on the banner. */
private val HEADER_ROOM = 67.dp

/** The channel's name starts this far up the banner's faded end. */
private val PICTURE_FADE = 52.dp

@Composable
private fun channelPictureHeight(): Dp = (LocalConfiguration.current.screenWidthDp.dp * 0.6f).coerceAtMost(340.dp)

/** The list a channel's page is in, for the picture behind it, which goes up with it. */
internal class ChannelPictureScroll { var grid by mutableStateOf<LazyGridState?>(null) }

internal val LocalChannelPictureScroll = compositionLocalOf<ChannelPictureScroll?> { null }

/** Behind the whole top of a channel's page, up behind the clock: its banner, or its newest video's still when it has none. */
@Composable
internal fun MobileChannelPicture(page: YtUiState, scroll: ChannelPictureScroll) {
    val channel = page.channel ?: return
    val newest = channelNewestVideo(page)
    // Until the channel's details are there, it isn't known whether it has a banner.
    val picture = channel.banner?.let(::wideBanner)
        ?: newest?.videoId?.takeIf { channel.facts.isNotEmpty() }?.let { "https://i.ytimg.com/vi/$it/maxresdefault.jpg" } ?: return
    val colour = NuvioTheme.colors.Background
    Box(
        Modifier.fillMaxWidth().height(channelPictureHeight()).behindStatusBar().graphicsLayer {
            val grid = scroll.grid
            if (grid != null) if (grid.firstVisibleItemIndex > 0) alpha = 0f else translationY = -grid.firstVisibleItemScrollOffset.toFloat()
        }
    ) {
        AsyncImage(
            picture, error = rememberAsyncImagePainter(newest?.thumbnail), contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
        )
        // It runs out into the page.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to colour)))
    }
    // The clock and the top line stay readable on it, also as it goes up under them.
    Box(Modifier.fillMaxWidth().height(HEADER_ROOM * 1.3f).behindStatusBar().background(Brush.verticalGradient(0f to colour.copy(alpha = 0.75f), 0.6f to colour.copy(alpha = 0.45f), 1f to Color.Transparent)))
}
