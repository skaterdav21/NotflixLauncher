package com.nuvio.tv.youtube

import android.content.Context
import android.content.Intent
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.components.skinCard
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileHold
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/** What the buttons and cards under the upright video do. */
class NuTubeUprightActions(
    val onLoadRelated: () -> Unit,
    val onLoadComments: () -> Unit,
    val onChannel: () -> Unit,
    val onSubscribe: () -> Unit,
    val onLike: () -> Unit,
    val onDislike: () -> Unit,
    val onComments: () -> Unit,
    val onSave: () -> Unit,
    /** Null when the video can't be downloaded (live). */
    val onDownload: (() -> Unit)?,
    val onSeekTo: (Long) -> Unit,
    val onPlay: (YtItem) -> Unit,
    val onOpenChannel: (channelId: String, name: String) -> Unit,
)

/**
 * The page under an upright nuTube video on a phone, as in the YouTube app: the title and description, the channel
 * with Subscribe, the video's buttons, its chapters, then related videos. [fallbackTitle] shows until the details load.
 */
@Composable
fun NuTubeUprightPage(state: YtPlayerState, fallbackTitle: String, actions: NuTubeUprightActions) {
    val info = state.info
    LaunchedEffect(info?.videoId) { if (info != null) actions.onLoadRelated() }
    LaunchedEffect(info?.videoId, info?.commentsKey) { if (info?.commentsKey != null) actions.onLoadComments() }
    val edge = NuvioTheme.spacing.lg
    val queued = rememberNuTubeQueue()
    var menuFor by remember { mutableStateOf<YtItem?>(null) }
    menuFor?.let { NuTubeQueueMenu(it) { menuFor = null } }
    LazyColumn(
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(vertical = edge),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) {
        item(key = "title") { TitleBlock(info, fallbackTitle, actions.onSeekTo, Modifier.padding(horizontal = edge)) }
        if (info != null) {
            item(key = "channel") { ChannelLine(info, actions, Modifier.padding(horizontal = edge)) }
            item(key = "actions") { ActionRow(info, actions, edge) }
            if (info.commentsKey != null && state.comments.isNotEmpty()) {
                item(key = "comments") { NuTubeCommentsCard(info.commentCount, state.comments, actions.onComments, Modifier.padding(horizontal = edge)) }
            }
            if (info.chapters.isNotEmpty()) {
                item(key = "chapters") { Chapters(info, actions.onSeekTo, edge) }
            }
        }
        if (queued.isNotEmpty()) {
            item(key = "queue") { Heading(stringResource(R.string.iptv_od_queue), Modifier.padding(horizontal = edge)) }
            items(queued) { item -> RelatedLine(item, actions, { menuFor = item }, Modifier.padding(horizontal = edge)) }
        }
        if (state.related.isNotEmpty()) {
            item(key = "related") { Heading(stringResource(R.string.nutube_related_videos), Modifier.padding(horizontal = edge)) }
            items(state.related) { item -> RelatedLine(item, actions, { menuFor = item }.takeIf { NuTubeQueue.canHold(item) }, Modifier.padding(horizontal = edge)) }
        }
        // The details couldn't be loaded: without this the page under the video was blank.
        state.message?.takeIf { info == null && !state.loading }?.let { message ->
            item(key = "message") {
                Text(message, Modifier.padding(horizontal = edge), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
            }
        }
        if (state.loading || state.relatedLoading) {
            item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(edge), Alignment.Center) { LoadingIndicator() }
            }
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) = NuvioSectionHeading(text, modifier, small = true)

/** The title, views and date, and the description, cut short until it's tapped. */
@Composable
private fun TitleBlock(info: YtVideoInfo?, fallbackTitle: String, onSeekTo: (Long) -> Unit, modifier: Modifier) {
    var open by remember(info?.videoId) { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open },
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
    ) {
        Text(
            info?.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = if (open) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        val facts = listOfNotNull(info?.viewCount, info?.publishedDate).joinToString("  ·  ")
        if (facts.isNotBlank()) {
            Text(facts, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }
        info?.description?.let {
            Text(
                withTappableTimes(it, NuvioTheme.colors.Secondary, onSeekTo),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = if (open) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChannelLine(info: YtVideoInfo, actions: NuTubeUprightActions, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, enabled = info.channelId != null, onClick = actions.onChannel),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val picture = Modifier.size(NuvioTheme.spacing.xxxl).clip(CircleShape)
            if (info.authorImage != null) {
                AsyncImage(info.authorImage, contentDescription = null, modifier = picture, contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = picture, tint = NuvioTheme.colors.TextSecondary)
            }
            Column {
                Text(
                    info.author,
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                info.subscribers?.let { subscriberCountOnly(it) }?.let {
                    Text(
                        stringResource(R.string.nutube_channel_subscriber_count, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
        Pill(
            label = stringResource(if (info.subscribed) R.string.nutube_channel_subscribed else R.string.nutube_channel_subscribe),
            onClick = actions.onSubscribe,
            filled = !info.subscribed,
        )
    }
}

@Composable
private fun ActionRow(info: YtVideoInfo, actions: NuTubeUprightActions, edge: androidx.compose.ui.unit.Dp) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = edge),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
    ) {
        Pill(
            label = info.likeCount?.takeIf { it.isNotBlank() } ?: stringResource(R.string.nutube_label_like),
            icon = Icons.Default.ThumbUp,
            iconLabel = stringResource(if (info.liked) R.string.nutube_label_unlike else R.string.nutube_label_like),
            on = info.liked,
            onClick = actions.onLike,
        )
        Pill(
            label = info.dislikeCount ?: stringResource(R.string.nutube_label_dislike),
            icon = Icons.Default.ThumbDown,
            iconLabel = stringResource(if (info.disliked) R.string.nutube_label_undislike else R.string.nutube_label_dislike),
            on = info.disliked,
            onClick = actions.onDislike,
        )
        Pill(stringResource(R.string.nutube_label_comments), actions.onComments, icon = Icons.Default.Forum)
        val context = LocalContext.current
        Pill(stringResource(R.string.nutube_share), { shareVideo(context, info) }, icon = Icons.Default.Share)
        actions.onDownload?.let { Pill(stringResource(R.string.nutube_download), it, icon = Icons.Default.Download) }
        Pill(stringResource(R.string.nutube_save_to_playlist), actions.onSave, icon = Icons.AutoMirrored.Filled.PlaylistAdd)
    }
}

/** The phone's own share sheet, with the video's address. */
private fun shareVideo(context: Context, info: YtVideoInfo) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, info.title).putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${info.videoId}")
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}

@Composable
private fun Pill(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    /** Said for the icon when [label] is only a number. */
    iconLabel: String? = null,
    on: Boolean = false,
    filled: Boolean = false,
) {
    val colors = NuvioTheme.colors
    Row(
        Modifier
            .skinCard(CircleShape, if (filled) colors.Secondary else colors.BackgroundCard)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = when {
            filled -> colors.OnSecondary
            on -> colors.Secondary
            else -> colors.TextPrimary
        }
        icon?.let { Icon(it, contentDescription = iconLabel, tint = ink, modifier = Modifier.size(NuvioTheme.spacing.xl)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
    }
}

@Composable
private fun Chapters(info: YtVideoInfo, onSeekTo: (Long) -> Unit, edge: androidx.compose.ui.unit.Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        Heading(stringResource(R.string.nutube_chapters_label), Modifier.padding(horizontal = edge))
        LazyRow(
            contentPadding = PaddingValues(horizontal = edge),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            items(info.chapters) { (title, startMs) ->
                Column(
                    Modifier.fillParentMaxWidth(CHAPTER_WIDTH).clickable(role = Role.Button) { onSeekTo(startMs) },
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                ) {
                    Picture(info.chapterThumbnails[startMs], formatChapterTime(startMs), Modifier.fillMaxWidth())
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A related video or channel: its picture on the left, what it is on the right. */
@Composable
private fun RelatedLine(item: YtItem, actions: NuTubeUprightActions, onHold: (() -> Unit)?, modifier: Modifier) {
    val channelId = item.channelId.takeIf { item.kind == YtKind.CHANNEL }
    Row(
        modifier.fillMaxWidth().mobileHold(onHold).clickable(role = Role.Button) { if (channelId != null) actions.onOpenChannel(channelId, item.title) else actions.onPlay(item) },
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) {
        Picture(item.thumbnail, item.badge, Modifier.weight(RELATED_PICTURE))
        Column(Modifier.weight(1f - RELATED_PICTURE), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = listOfNotNull(item.author, item.meta, item.postTime).filter { it.isNotBlank() }.distinct().joinToString("  ·  ")
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A 16:9 picture with the length or start time on its corner. */
@Composable
private fun Picture(url: String?, badge: String?, modifier: Modifier) {
    Box(modifier.aspectRatio(16f / 9f).skinCard(RoundedCornerShape(NuvioTheme.radii.md), NuvioTheme.colors.SurfaceVariant)) {
        if (!url.isNullOrBlank()) AsyncImage(url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (!badge.isNullOrBlank()) {
            Text(
                badge,
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(NuvioTheme.spacing.xs)
                    .clip(RoundedCornerShape(NuvioTheme.radii.sm))
                    .background(NuvioTheme.colors.Background.copy(alpha = 0.8f))
                    .padding(horizontal = NuvioTheme.spacing.xs),
            )
        }
    }
}

/** How much of the screen's width a chapter card takes, and a related video's picture of its line. */
private const val CHAPTER_WIDTH = 0.42f
private const val RELATED_PICTURE = 0.42f
