/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicDetailScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.youtube.focusSoon
import kotlinx.coroutines.flow.first

/** An album, playlist or artist: its header over the cover's colour (an artist's photo), its songs, then its other releases. */
@Composable
internal fun MusicDetailScreen(
    state: MusicDetailState,
    onBack: () -> Unit,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    onRetry: () -> Unit,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    pageArt: MusicPageArt = remember { MusicPageArt() }
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.songs.size) {
        if (nearEnd) onLoadMore()
    }
    val artist = state.type == BrowseType.ARTIST
    val (tint, onArt) = rememberArtTint(state.thumbnailUrl)
    pageArt.Show(photo = state.thumbnailUrl.takeIf { artist }, tint = tint, list = listState, onBack = onBack)
    val playFocus = remember { FocusRequester() }
    val firstTrackFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(state.browseId, state.loading) {
        if (!state.loading && state.songs.isNotEmpty()) {
            focusSoon(playFocus)
        } else {
            // The card that opened this page is gone: hold the remote on Back while it loads, or if it can't.
            focusSoon(backFocus)
        }
    }
    val columns = rememberTrackColumns(state.songs).takeIf { !artist }
    val latest = remember(state.sections) { latestRelease(state.sections) }
    val popular = popularShown(latest)
    var allSongs by remember(state.browseId) { mutableStateOf(false) }
    // The button stays until the highlight has left it, or that would jump to the top of the page.
    var seeAll by remember(state.browseId) { mutableStateOf(true) }
    val moreFocus = remember { FocusRequester() }
    LaunchedEffect(allSongs) {
        if (!allSongs) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == "songs#0" } }.first { it }
        focusSoon(moreFocus)
        seeAll = false
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "detail-header") {
            // Down goes to the first song, whichever button you are on.
            val toSongs = Modifier.onPreviewKeyEvent { event ->
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && firstTrackFocus.tryRequestFocus()
            }
            val tracks = if (state.songs.isEmpty()) null else pluralStringResource(R.plurals.music_track_count, state.songs.size, state.songs.size)
            MusicCollectionHeader(
                kind = stringResource(
                    when (state.type) {
                        BrowseType.ALBUM -> R.string.music_p2_album
                        BrowseType.ARTIST -> R.string.music_p2_artist
                        BrowseType.PLAYLIST -> R.string.music_screen_playlist
                        BrowseType.OTHER -> R.string.music_nav_label
                    }
                ),
                title = state.title,
                line = listOfNotNull(state.subtitle.withoutMusicServiceBrand().takeIf { it.isNotBlank() && !artist }, tracks.takeIf { !artist })
                    .joinToString(" · "),
                description = if (artist || state.type == BrowseType.ALBUM) state.description else "",
                glow = tint,
                onBack = onBack,
                backFocus = backFocus,
                cover = if (artist) null else ({ size -> MusicCollectionCover(size, state.title, state.thumbnailUrl, onArtColor = onArt) })
            ) {
                if (state.songs.isNotEmpty()) {
                    MusicPlayButtons(playFocus, toSongs, onPlay = { onPlay(0) }, onShuffle = onShuffle)
                    MusicDownloadAllButton(state.songs.filterNot { it.isUnmatchedSpotify }, toSongs)
                }
                val context = LocalContext.current
                remember(context) { MusicHomePins.init(context) }
                val pins by MusicHomePins.pins.collectAsState()
                MusicHomePin.of(state.browseId, state.title, state.subtitle, state.thumbnailUrl)?.let { pin ->
                    val pinned = pins.any { it.key == pin.key }
                    MusicRoundButton(
                        icon = Icons.Default.PushPin,
                        label = stringResource(if (pinned) R.string.music_pinned else R.string.music_pin),
                        named = true,
                        modifier = toSongs,
                        active = pinned,
                        onClick = { MusicHomePins.toggle(context, pin) }
                    )
                }
            }
        }
        when {
            state.loading -> item(key = "detail-loading") {
                MusicLoading(Modifier.fillMaxWidth().height(240.dp))
            }
            state.error != null -> item(key = "detail-error") {
                MusicErrorState(
                    message = state.error,
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxWidth().height(260.dp)
                )
            }
            state.songs.isEmpty() && state.sections.isEmpty() -> item(key = "detail-empty") {
                MusicEmptyState(
                    title = stringResource(R.string.music_p2_nothing_to_play),
                    message = stringResource(R.string.music_p2_this_page_didn_t_list),
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    onRetry = onRetry
                )
            }
            state.songs.isEmpty() -> Unit
            artist -> {
                item(key = "detail-popular") {
                    ArtistPopular(state.songs.size, latest, onOpenLatest = {
                        state.sections.forEach { shelf -> shelf.items.indexOf(latest).takeIf { it >= 0 }?.let { return@ArtistPopular onShelfItemClick(shelf, it) } }
                    }) { index ->
                        ArtistTrack(state.songs[index], index, onPlay, if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier)
                    }
                }
                if (allSongs) {
                    val lines = state.songs.withIndex().drop(popular).chunked(ARTIST_SONG_COLUMNS)
                    itemsIndexed(lines, key = { line, _ -> "songs#$line" }) { _, line -> ArtistSongs(line, popular, moreFocus, second = if (latest == null) 1f else RELEASE_WIDTH, onPlay) }
                }
                if (seeAll && state.songs.size > popular) item(key = "detail-all") {
                    Box(Modifier.padding(horizontal = 26.dp, vertical = 6.dp)) { MusicButton(stringResource(R.string.action_see_all), onClick = { allSongs = true }) }
                }
            }
            else -> {
                if (columns != null) item(key = "detail-columns") { MusicTrackColumnNames(columns, Modifier.padding(horizontal = 26.dp)) }
                itemsIndexed(
                    items = state.songs,
                    // Not the song's id: a Spotify row gets its own while you stand on it.
                    key = { index, _ -> "song#$index" }
                ) { index, song ->
                    DetailTrack(song, index, columns, onPlay, Modifier.padding(horizontal = 26.dp).then(if (index == 0) Modifier.focusRequester(firstTrackFocus) else Modifier))
                }
                if (state.loadingMore) {
                    item(key = "detail-more") {
                        Box(
                            Modifier.fillMaxWidth().padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.material3.CircularProgressIndicator(
                                color = MusicPalette.accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
        // An artist can have no top songs but still list releases and playlists.
        if (!state.loading && state.error == null && state.sections.isNotEmpty()) {
            item(key = "detail-sections") {
                Spacer(Modifier.height(18.dp))
            }
            itemsIndexed(
                items = state.sections,
                key = { index, shelf -> "s:${shelf.title}#$index" }
            ) { _, shelf ->
                MusicShelfRow(
                    shelf = shelf,
                    onItemClick = { _, index -> onShelfItemClick(shelf, index) },
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}

private const val ARTIST_SONG_COLUMNS = 2

/**
 * One line of the rest of an artist's songs, [from] on: two beside each other, the [second] as
 * wide against the first as what stands beside the popular ones, or one above the other on a phone.
 */
@Composable
private fun ArtistSongs(line: List<IndexedValue<Song>>, from: Int, firstFocus: FocusRequester, second: Float, onPlay: (Int) -> Unit) {
    val track: @Composable (IndexedValue<Song>, Modifier) -> Unit = { (index, song), width ->
        ArtistTrack(song, index, onPlay, if (index == from) width.focusRequester(firstFocus) else width)
    }
    if (rememberIsCompact()) Column(ArtistPageRow, verticalArrangement = Arrangement.spacedBy(2.dp)) { line.forEach { track(it, Modifier) } }
    else Row(ArtistPageRow, horizontalArrangement = Arrangement.spacedBy(ARTIST_COLUMN_GAP)) {
        track(line.first(), Modifier.weight(1f))
        line.getOrNull(1)?.let { track(it, Modifier.weight(second)) } ?: Spacer(Modifier.weight(second))
    }
}

/** An artist's song: a larger cover first, without a number. */
@Composable
private fun ArtistTrack(song: Song, index: Int, onPlay: (Int) -> Unit, modifier: Modifier) = DetailTrack(song, index, null, onPlay, modifier, numbered = false, cover = 52.dp)

@Composable
private fun DetailTrack(
    song: Song, index: Int, columns: MusicTrackColumns?, onPlay: (Int) -> Unit, modifier: Modifier, numbered: Boolean = true, cover: Dp = 44.dp
) {
    val playing by rememberPlayingSong()
    MusicTrackRow(
        song = song,
        index = index,
        isCurrent = playing.videoId == song.videoId,
        isPlaying = playing.running && playing.videoId == song.videoId,
        onClick = { onPlay(index) },
        columns = columns,
        numbered = numbered,
        cover = cover,
        modifier = if (song.isMissingSpotify) modifier.alpha(0.5f) else modifier,
        trailing = if (song.isMissingSpotify) ({ MuiText(stringResource(R.string.ambient_mode_album_missing), size = 13, color = MusicPalette.textMuted) }) else null
    )
}
