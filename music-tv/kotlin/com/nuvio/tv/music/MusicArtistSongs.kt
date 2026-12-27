package com.nuvio.tv.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.nuvio.tv.R
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.pageCardShape

private val YEAR = Regex("""\b(19|20)\d{2}\b""")

/** The year in a release's second line ("Album · 2015"), or null. */
internal fun releaseYear(subtitle: String): Int? = YEAR.find(subtitle)?.value?.toIntOrNull()

/** The albums and singles among an artist page's rows, each once. */
internal fun releasesOf(sections: List<HomeShelf>): List<ShelfItem> =
    sections.flatMap { it.items }.filter { it.browseId?.startsWith("MPRE") == true }.distinctBy { it.browseId }

/** The artist's newest release, or null when none says its year. */
internal fun latestRelease(sections: List<HomeShelf>): ShelfItem? =
    releasesOf(sections).filter { releaseYear(it.subtitle) != null }.maxByOrNull { releaseYear(it.subtitle) ?: 0 }

private const val POPULAR_SONGS = 5

/** How many of an artist's songs show before See All: a second column of them stands in for a missing [latest] release. */
@Composable
internal fun popularShown(latest: ShelfItem?): Int = if (latest == null && !rememberIsCompact()) POPULAR_SONGS * 2 else POPULAR_SONGS

/** An artist's best known songs in one column, with their [latest] release beside it (under it on a phone). [track] draws one song. */
@Composable
internal fun ArtistPopular(count: Int, latest: ShelfItem?, onOpenLatest: () -> Unit, track: @Composable (Int) -> Unit) {
    val songs: @Composable (Modifier, IntRange, Boolean) -> Unit = { width, range, named ->
        Column(width, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NuvioSectionHeading(
                stringResource(R.string.music_p2_popular),
                // Over the second column it only keeps the rows level.
                Modifier.padding(start = ARTIST_ROW_INSET, bottom = 8.dp).then(if (named) Modifier else Modifier.alpha(0f).clearAndSetSemantics { })
            )
            range.forEach { if (it < count) track(it) }
        }
    }
    val release: @Composable (Modifier) -> Unit = { width ->
        if (latest != null) Column(width) {
            NuvioSectionHeading(stringResource(R.string.music_latest_release), Modifier.padding(bottom = 10.dp))
            LatestReleaseCard(latest, onOpenLatest)
        }
    }
    if (rememberIsCompact()) Column(ArtistPageRow, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        songs(Modifier.fillMaxWidth(), 0 until POPULAR_SONGS, true)
        release(Modifier.padding(start = ARTIST_ROW_INSET))
    } else Row(ArtistPageRow, horizontalArrangement = Arrangement.spacedBy(ARTIST_COLUMN_GAP)) {
        songs(Modifier.weight(1f), 0 until POPULAR_SONGS, true)
        if (latest != null) release(Modifier.weight(RELEASE_WIDTH)) else songs(Modifier.weight(1f), POPULAR_SONGS until POPULAR_SONGS * 2, false)
    }
}

/** The room inside a song's row before its cover, so the covers line up with the heading over them. */
internal val ARTIST_ROW_INSET = 14.dp

/** Between an artist page's two columns, and how wide the latest release is against the songs beside it. */
internal val ARTIST_COLUMN_GAP = 28.dp
internal const val RELEASE_WIDTH = 0.8f

/** The page's sides round an artist's songs. */
internal val ArtistPageRow = Modifier.fillMaxWidth().padding(start = 26.dp - ARTIST_ROW_INSET, end = 26.dp)

/** One release, large: its cover with its name beside it, on the cover's colour. */
@Composable
private fun LatestReleaseCard(item: ShelfItem, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val hold = rememberShelfItemHold(item.title, item.subtitle, item.thumbnailUrl, item.videoId, item.browseId, item.isVideo, onClick)
    val (art, onArt) = rememberArtTint(item.thumbnailUrl)
    val tint = art ?: MusicPalette.surfaceRaised
    val page = MusicPalette.background
    val cover = if (rememberIsCompact()) 120.dp else 220.dp
    Row(
        Modifier
            .fillMaxWidth()
            .nuvioTileLook(focused, pageCardShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .then(hold)
            .background(Brush.horizontalGradient(listOf(lerp(tint, page, 0.4f), lerp(tint, page, 0.75f))))
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MusicArtwork(url = item.thumbnailUrl, name = item.title, onArtColor = onArt, artworkPx = 720, cornerRadius = 12.dp, modifier = Modifier.size(cover))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title, color = MusicLook.OnImage, fontSize = MusicType.Large, lineHeight = MusicType.HeadingLine,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.subtitle.withoutMusicServiceBrand(), color = MusicLook.OnImage.copy(alpha = 0.72f),
                fontSize = MusicType.Body, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}
