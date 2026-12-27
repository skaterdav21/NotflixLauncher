package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.FOCUS_ROOM
import com.nuvio.tv.youtube.IconChip
import com.nuvio.tv.youtube.ItemCard
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtItem
import com.nuvio.tv.youtube.YtYours
import com.nuvio.tv.youtube.checkBell
import com.nuvio.tv.youtube.openMenu
import com.nuvio.tv.youtube.openYours
import com.nuvio.tv.youtube.quickLike
import com.nuvio.tv.youtube.quickSave
import com.nuvio.tv.youtube.rememberNuTubeCardWidth

/** The You page's top: who is signed in, and the downloads. Its settings are behind the gear in the line above. */
@Composable
internal fun MobileNuTubeYou(picture: String?, name: String?, onDownloads: () -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = NUTUBE_EDGE, vertical = NuvioTheme.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically
    ) {
        ChannelPicture(picture, name.orEmpty(), 64.dp)
        NuvioSectionHeading(name.orEmpty(), Modifier.weight(1f))
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onDownloads).padding(horizontal = NUTUBE_EDGE, vertical = NuvioTheme.spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Download, contentDescription = null, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(24.dp))
        Text(stringResource(R.string.nutube_dl_downloads), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = NuvioTheme.colors.TextSecondary)
    }
}

/** A row's heading on the You page; See All opens the whole list. */
@Composable
internal fun YouHeading(title: String, all: YtYours, viewModel: YouTubeViewModel, modifier: Modifier) = Row(
    modifier.fillMaxWidth().padding(top = NuvioTheme.spacing.md), verticalAlignment = Alignment.CenterVertically
) {
    NuvioSectionHeading(title, Modifier.weight(1f))
    Text(
        stringResource(R.string.nutube_see_all), style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.Secondary,
        modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { viewModel.openYours(all) }.padding(NuvioTheme.spacing.md)
    )
}

/** Small cards in a row that scrolls sideways. */
@Composable
internal fun YouCards(items: List<YtItem>, viewModel: YouTubeViewModel, onPlay: (YtItem) -> Unit) {
    val width = rememberNuTubeCardWidth(0.dp)
    LazyRow(contentPadding = PaddingValues(horizontal = FOCUS_ROOM)) {
        items(items, key = { it.videoId ?: it.title }) { item ->
            ItemCard(item, viewModel, Modifier.width(width), onFocused = {}, onLongClick = { viewModel.openMenu(item) }) { onPlay(item) }
        }
    }
}

/** The bell beside your picture, with a dot when your channels have something new since it was last opened. */
@Composable
internal fun NuTubeBellButton(viewModel: YouTubeViewModel, onOpen: () -> Unit) {
    LaunchedEffect(Unit) { viewModel.checkBell() }
    val new by viewModel.bellNew.collectAsState()
    Box {
        IconChip(Icons.Default.Notifications, stringResource(R.string.nutube_new_videos)) { onOpen(); viewModel.openYours(YtYours.BELL) }
        if (new) Box(Modifier.align(Alignment.TopEnd).padding(NuvioTheme.spacing.sm).size(10.dp).clip(CircleShape).background(NuvioTheme.colors.Secondary))
    }
}

/** Like, Comments and Save under a video in the list. */
@Composable
internal fun QuickButtons(item: YtItem, viewModel: YouTubeViewModel) = Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
    val liked = viewModel.likes.of(item.videoId)
    QuickButton(Icons.Default.ThumbUp, stringResource(if (liked) R.string.nutube_label_unlike else R.string.nutube_label_like), on = liked) { viewModel.quickLike(item) }
    // A live video has its chat instead.
    if (!item.isLive) QuickButton(Icons.Default.Forum, stringResource(R.string.nutube_label_comments)) { viewModel.commentsOf.value = item }
    QuickButton(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.action_save)) { viewModel.quickSave(item) }
}

@Composable
private fun QuickButton(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(vertical = NuvioTheme.spacing.md),
    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically
) {
    val color = if (on) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
    Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
}
