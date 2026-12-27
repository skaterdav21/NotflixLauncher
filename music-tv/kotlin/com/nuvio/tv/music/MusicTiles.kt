package com.nuvio.tv.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.NuvioPageTop
import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.pageCardShape

/*
 * Music's larger tiles: tall cards and mix tiles in their cover's own colour ([MusicArtColors]), the compact list in
 * two columns, and a tab's page name.
 */

/** A tab's name at the top of its page, with a line under it. */
@Composable
internal fun MusicTabTitle(title: String, subtitle: String) =
    Box(Modifier.padding(horizontal = 26.dp)) { NuvioPageTop(title, subtitle = subtitle) }

/** A tall card: the cover on top, its colour running down behind the title. */
@Composable
internal fun MusicTallCard(item: ShelfItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val hold = rememberShelfItemHold(item.title, item.subtitle, item.thumbnailUrl, item.videoId, item.browseId, item.isVideo, onClick)
    val (art, onArt) = rememberArtTint(item.thumbnailUrl)
    val tint = art ?: MusicPalette.surfaceRaised
    val page = MusicPalette.background
    val shape = pageCardShape(16.dp)
    Column(
        modifier
            // The cover follows the poster size setting, as every Music card does.
            .width(rememberMusicCoverSize() + 20.dp)
            .nuvioTileLook(focused, shape) // theme-check: ok: its size comes from the poster size setting, or it is a wide card of text
            .onFocusChanged { focused = it.isFocused }
            .then(hold)
            .background(Brush.verticalGradient(listOf(lerp(tint, page, 0.35f), lerp(tint, page, 0.8f))))
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(10.dp)
    ) {
        MusicArtwork(
            url = item.thumbnailUrl, name = item.title, onArtColor = onArt,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f), cornerRadius = 10.dp
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = item.title,
            color = MusicLook.OnImage,
            fontSize = MusicType.Body,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = item.subtitle.withoutMusicServiceBrand().ifBlank { " " },
            color = MusicLook.OnImage.copy(alpha = 0.72f),
            fontSize = MusicType.Small,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A titled row of [MusicTallCard]s. */
@Composable
internal fun MusicTallCardRow(title: String, subtitle: String?, items: List<ShelfItem>, onClick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = title, subtitle = subtitle)
        Spacer(Modifier.height(10.dp))
        MusicCardRow(resetKey = items) { first ->
            itemsIndexed(items) { index, item ->
                MusicTallCard(item, if (index == 0) first else Modifier) { onClick(index) }
            }
        }
    }
}

/** One line of the compact list: a small cover, the title and a second line. */
@Composable
private fun MusicCompactRow(item: ShelfItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val hold = rememberShelfItemHold(item.title, item.subtitle, item.thumbnailUrl, item.videoId, item.browseId, item.isVideo, onClick)
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .then(hold)
            .musicHighlight(focused, rest = MusicPalette.surfaceRaised)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicArtwork(
            url = item.thumbnailUrl, name = item.title,
            modifier = Modifier.size(if (item.isVideo) 78.dp else 44.dp, 44.dp),
            cornerRadius = 7.dp, artworkPx = 160
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = MusicPalette.text,
                fontSize = MusicType.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = item.subtitle.withoutMusicServiceBrand()
            if (subtitle.isNotBlank()) Text(
                text = subtitle,
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private const val COMPACT_LINES = 4

/** A titled list of songs in two columns, four lines at most (one column on an upright phone). */
@Composable
internal fun MusicCompactGrid(title: String, subtitle: String?, items: List<ShelfItem>, onClick: (Int) -> Unit) {
    val columns = if (rememberIsMobileView()) 1 else 2
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = title, subtitle = subtitle)
        Spacer(Modifier.height(10.dp))
        MusicTileGrid(items.take(COMPACT_LINES * columns), columns, gap = 10) { index, item, width ->
            MusicCompactRow(item, width) { onClick(index) }
        }
    }
}

/** [items] in [columns] equal columns; [tile] gets each one's place in the list and the modifier for its width. */
@Composable
internal fun <T> MusicTileGrid(items: List<T>, columns: Int, gap: Int = 12, tile: @Composable (Int, T, Modifier) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(gap.dp)) {
        items.chunked(columns).forEachIndexed { line, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                row.forEachIndexed { column, item -> tile(line * columns + column, item, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A mix as a large tile: its name and artists on the cover's colour, the cover at the right. */
@Composable
internal fun MusicMixTile(title: String, subtitle: String, imageUrl: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val (art, onArt) = rememberArtTint(imageUrl)
    val tint: Color = art ?: MusicPalette.surfaceRaised
    val page = MusicPalette.background
    val shape = pageCardShape(16.dp)
    Row(
        modifier
            .height(132.dp)
            .nuvioTileLook(focused, shape) // theme-check: ok: its size comes from the poster size setting, or it is a wide card of text
            .onFocusChanged { focused = it.isFocused }
            .background(Brush.horizontalGradient(listOf(lerp(tint, page, 0.5f), lerp(tint, page, 0.75f))))
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(
                text = title,
                color = MusicLook.OnImage,
                fontSize = MusicType.Large,
                lineHeight = MusicType.HeadingLine,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = MusicLook.OnImage.copy(alpha = 0.72f),
                    fontSize = MusicType.Small,
                    lineHeight = MusicType.SmallLine,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        MusicArtwork(
            url = imageUrl, name = title, onArtColor = onArt,
            modifier = Modifier.fillMaxHeight().aspectRatio(1f), cornerRadius = 10.dp
        )
    }
}

/** A shelf the way its content suits: songs as the compact list, everything else (albums, playlists, videos) as a row of cards. */
@Composable
internal fun MusicLayoutShelf(shelf: HomeShelf, onItemClick: (Int) -> Unit) {
    val songs = shelf.layout == ShelfLayout.LIST || shelf.items.all { it.videoId != null && it.browseId == null && !it.isVideo }
    if (songs) MusicCompactGrid(shelf.title, shelf.subtitle.withoutMusicServiceBrand(), shelf.items, onItemClick)
    else MusicShelfRow(shelf = shelf, onItemClick = { _, index -> onItemClick(index) })
}
