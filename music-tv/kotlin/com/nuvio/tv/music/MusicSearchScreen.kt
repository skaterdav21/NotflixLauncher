/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSearchScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.listTopFade
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.BrowseItem
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.mobile.mobileSp
import com.nuvio.tv.radio.RADIO_SEARCH_SHOWN
import com.nuvio.tv.radio.RADIO_SEARCH_SHOWN_ALL
import com.nuvio.tv.radio.RadioStationRow
import com.nuvio.tv.radio.rememberRadioSearch
import com.nuvio.tv.ui.util.spokenHeading

@Composable
internal fun MusicSearchScreen(
    state: MusicSearchState,
    onSubmit: (String) -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onTrackClick: (Song) -> Unit,
    onBrowseClick: (BrowseItem) -> Unit,
    onLoadMore: () -> Unit,
    /** A radio station was started: show Now Playing. */
    onStationPlayed: () -> Unit,
    modifier: Modifier = Modifier,
    /** The picked filter, and the magnifier Up goes to from the filters. */
    filterFocus: FocusRequester = remember { FocusRequester() },
    searchFocus: FocusRequester? = null,
    onFiltersShown: (Boolean) -> Unit = {}
) {
    DisposableEffect(Unit) {
        onFiltersShown(true)
        onDispose { onFiltersShown(false) }
    }
    val playback by MusicPlayer.state.collectAsState()

    // Radio Stations is a filter of its own: Music's others are YouTube Music's.
    var stationsOnly by remember { mutableStateOf(false) }
    val stations = rememberRadioSearch(
        state.query, active = (stationsOnly || state.filter == SearchFilter.ALL),
        limit = if (stationsOnly) RADIO_SEARCH_SHOWN_ALL else RADIO_SEARCH_SHOWN
    )

    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.rows.size) {
        if (nearEnd) onLoadMore()
    }

    Column(modifier.fillMaxSize()) {
        Row(
            // Up from the filters goes back to the magnifier.
            Modifier.padding(start = 26.dp, end = 26.dp, top = 12.dp).focusProperties { if (searchFocus != null) up = searchFocus }.mobileScrollX(fade = true),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchFilter.entries.forEach { filter ->
                MusicSubTab(
                    label = stringResource(filter.nameRes),
                    selected = !stationsOnly && state.filter == filter,
                    onClick = { stationsOnly = false; onFilterChange(filter) },
                    modifier = if (!stationsOnly && state.filter == filter) Modifier.focusRequester(filterFocus) else Modifier
                )
            }
            MusicSubTab(stringResource(R.string.radio_stations), selected = stationsOnly, onClick = { stationsOnly = true },
                modifier = if (stationsOnly) Modifier.focusRequester(filterFocus) else Modifier)
        }

        Spacer(Modifier.height(14.dp))

        when {
            // Addon answers can arrive before YouTube's; show them instead of hiding the list.
            // Stations come from Radio's own search, so they show whatever YouTube Music says.
            stations.isNotEmpty() && (stationsOnly || (state.rows.isEmpty() && !state.loading)) -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 26.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(stations, key = { _, station -> "r:${station.id}" }) { index, _ -> RadioStationRow(stations, index, onStationPlayed) }
            }
            stationsOnly -> MusicEmptyState(
                title = stringResource(R.string.music_p2_no_results),
                message = stringResource(R.string.music_search_no_match, state.query),
                modifier = Modifier.weight(1f)
            )
            state.loading && state.rows.isEmpty() -> MusicLoading(Modifier.weight(1f).fillMaxWidth())
            state.error != null && state.rows.isEmpty() -> MusicErrorState(
                message = state.error,
                onRetry = { onSubmit(state.query) },
                modifier = Modifier.weight(1f)
            )
            state.rows.isEmpty() -> MusicEmptyState(
                title = stringResource(R.string.music_p2_no_results),
                message = stringResource(R.string.music_search_no_match, state.query),
                modifier = Modifier.weight(1f)
            )
            else -> {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 26.dp, end = 26.dp, top = 6.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.music_p2_results),
                            color = MusicPalette.text,
                            fontFamily = MusicDisplay,
                            fontSize = MusicType.Large,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.spokenHeading()
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = state.rows.size.toString(),
                            color = MusicPalette.textMuted,
                            fontSize = MusicType.Small
                        )
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f).listTopFade(listState),
                        contentPadding = PaddingValues(horizontal = 26.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (state.filter == SearchFilter.ALL) {
                            state.topResult?.let { top ->
                                item(key = "search-top") {
                                    SearchTopResult(
                                        row = top,
                                        onTrackClick = onTrackClick,
                                        onBrowseClick = onBrowseClick
                                    )
                                }
                            }
                            if (state.songResults.isNotEmpty()) {
                                item(key = "search-songs-header") {
                                    SearchGroupHeader(stringResource(R.string.music_search_songs)) {
                                        onFilterChange(SearchFilter.SONGS)
                                    }
                                }
                                itemsIndexed(
                                    items = state.songResults.take(5),
                                    key = { index, row -> searchKey(row, index) }
                                ) { _, row ->
                                    TrackResult(
                                        song = row.song,
                                        state = state,
                                        playingSongId = playback.song?.videoId,
                                        playing = playback.isPlaying,
                                        onTrackClick = onTrackClick
                                    )
                                }
                            }
                            if (state.videoResults.isNotEmpty()) {
                                item(key = "search-videos-header") {
                                    SearchGroupHeader(stringResource(R.string.music_search_videos)) {
                                        onFilterChange(SearchFilter.VIDEOS)
                                    }
                                }
                                itemsIndexed(
                                    items = state.videoResults.take(5),
                                    key = { index, row -> searchKey(row, index) }
                                ) { _, row ->
                                    TrackResult(
                                        song = row.song,
                                        state = state,
                                        playingSongId = playback.song?.videoId,
                                        playing = playback.isPlaying,
                                        onTrackClick = onTrackClick
                                    )
                                }
                            }
                            if (state.albumResults.isNotEmpty()) {
                                item(key = "search-albums-header") {
                                    SearchGroupHeader(stringResource(R.string.music_navidrome_albums)) {
                                        onFilterChange(SearchFilter.ALBUMS)
                                    }
                                }
                                itemsIndexed(
                                    items = state.albumResults.take(5),
                                    key = { index, row -> searchKey(row, index) }
                                ) { _, row ->
                                    MusicBrowseRow(
                                        title = row.item.title,
                                        subtitle = row.item.subtitle,
                                        thumbnailUrl = row.item.thumbnailUrl,
                                        type = row.item.type,
                                        onClick = { onBrowseClick(row.item) },
                                        browseId = row.item.browseId
                                    )
                                }
                            }
                            if (state.artistResults.isNotEmpty()) {
                                item(key = "search-artists-header") {
                                    SearchGroupHeader(stringResource(R.string.music_search_artists)) {
                                        onFilterChange(SearchFilter.ARTISTS)
                                    }
                                }
                                itemsIndexed(
                                    items = state.artistResults.take(5),
                                    key = { index, row -> searchKey(row, index) }
                                ) { _, row ->
                                    MusicBrowseRow(
                                        title = row.item.title,
                                        subtitle = row.item.subtitle,
                                        thumbnailUrl = row.item.thumbnailUrl,
                                        type = row.item.type,
                                        onClick = { onBrowseClick(row.item) },
                                        browseId = row.item.browseId
                                    )
                                }
                            }
                            if (state.playlistResults.isNotEmpty()) {
                                item(key = "search-playlists-header") {
                                    SearchGroupHeader(stringResource(R.string.music_section_playlists)) {
                                        onFilterChange(SearchFilter.PLAYLISTS)
                                    }
                                }
                                itemsIndexed(
                                    items = state.playlistResults.take(5),
                                    key = { index, row -> searchKey(row, index) }
                                ) { _, row ->
                                    MusicBrowseRow(
                                        title = row.item.title,
                                        subtitle = row.item.subtitle,
                                        thumbnailUrl = row.item.thumbnailUrl,
                                        type = row.item.type,
                                        onClick = { onBrowseClick(row.item) },
                                        browseId = row.item.browseId
                                    )
                                }
                            }
                            if (stations.isNotEmpty()) {
                                item(key = "search-stations-header") {
                                    SearchGroupHeader(stringResource(R.string.radio_stations)) { stationsOnly = true }
                                }
                                itemsIndexed(stations, key = { _, station -> "r:${station.id}" }) { index, _ ->
                                    RadioStationRow(stations, index, onStationPlayed)
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = state.rows,
                                key = { index, row -> searchKey(row, index) }
                            ) { _, row ->
                                when (row) {
                                    is SearchResult.TopTrack -> TrackResult(
                                        song = row.song,
                                        state = state,
                                        playingSongId = playback.song?.videoId,
                                        playing = playback.isPlaying,
                                        onTrackClick = onTrackClick
                                    )
                                    is SearchResult.Track -> TrackResult(
                                        song = row.song,
                                        state = state,
                                        playingSongId = playback.song?.videoId,
                                        playing = playback.isPlaying,
                                        onTrackClick = onTrackClick
                                    )
                                    is SearchResult.Browse -> MusicBrowseRow(
                                        title = row.item.title,
                                        subtitle = row.item.subtitle,
                                        thumbnailUrl = row.item.thumbnailUrl,
                                        type = row.item.type,
                                        onClick = { onBrowseClick(row.item) },
                                        browseId = row.item.browseId
                                    )
                                }
                            }
                        }
                        if (state.loadingMore) {
                            item(key = "search-loading-more") {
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
            }
        }
    }
}

private fun searchKey(row: SearchResult, index: Int): String = when (row) {
    is SearchResult.TopTrack -> "t:${row.song.videoId}#$index"
    is SearchResult.Track -> "t:${row.song.videoId}#$index"
    is SearchResult.Browse -> "b:${row.item.browseId}#$index"
}

private fun Song.toSearchShelfItem(): ShelfItem = ShelfItem(
    title = title,
    subtitle = artist,
    thumbnailUrl = thumbnailUrl,
    videoId = videoId,
    browseId = null,
    isVideo = isVideo
)

@Composable
private fun SearchTopResult(
    row: SearchResult,
    onTrackClick: (Song) -> Unit,
    onBrowseClick: (BrowseItem) -> Unit
) {
    val song = when (row) {
        is SearchResult.TopTrack -> row.song
        is SearchResult.Track -> row.song
        is SearchResult.Browse -> null
    }
    val browse = (row as? SearchResult.Browse)?.item
    val title = song?.title ?: browse?.title ?: return
    val subtitle = song?.artist ?: browse?.subtitle.orEmpty()
    val artwork = song?.thumbnailUrl ?: browse?.thumbnailUrl
    val action: () -> Unit = {
        when (row) {
            is SearchResult.TopTrack -> onTrackClick(row.song)
            is SearchResult.Track -> onTrackClick(row.song)
            is SearchResult.Browse -> onBrowseClick(row.item)
        }
    }
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu, or an album/playlist's.
    val holdKeys = rememberShelfItemHold(title, subtitle, artwork, song?.videoId, browse?.takeIf { it.type != BrowseType.ARTIST }?.browseId, song?.isVideo == true, action)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .then(holdKeys)
            .onFocusChanged { focused = it.isFocused }
            .musicHighlight(focused, RoundedCornerShape(16.dp), MusicPalette.surfaceRaised)
            .clickable(role = Role.Button, onClick = action)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MusicArtwork(
            url = artwork,
            name = title,
            modifier = Modifier.size(mobileDp(150.dp, 96.dp)),
            cornerRadius = 14.dp,
            iconSize = 48.dp,
            artworkPx = 600
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.music_search_top_result),
                color = MusicPalette.accent,
                fontSize = MusicType.Tiny,
                letterSpacing = MusicType.LabelSpacing,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = mobileSp(MusicType.Big, MusicType.Headline),
                lineHeight = MusicType.HeadingLine,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(12.dp))
            MusicButton(
                label = if (song != null) stringResource(R.string.music_play) else stringResource(R.string.music_p2_open),
                onClick = action
            )
        }
    }
}

@Composable
private fun SearchGroupHeader(
    title: String,
    onShowAll: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MusicPalette.text,
            fontFamily = MusicDisplay,
            fontSize = MusicType.Large,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.spokenHeading()
        )
        Spacer(Modifier.weight(1f))
        MusicButton(
            label = stringResource(R.string.music_search_show_all),
            onClick = onShowAll
        )
    }
}

@Composable
private fun TrackResult(
    song: Song,
    state: MusicSearchState,
    playingSongId: String?,
    playing: Boolean,
    onTrackClick: (Song) -> Unit
) {
    val index = state.songs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
    MusicTrackRow(
        song = song,
        index = index,
        isCurrent = playingSongId == song.videoId,
        isPlaying = playing && playingSongId == song.videoId,
        onClick = { onTrackClick(song) }
    )
}

private val SearchFilter.nameRes: Int
    get() = when (this) {
        SearchFilter.ALL -> R.string.music_lib_all
        SearchFilter.SONGS -> R.string.music_search_songs
        SearchFilter.VIDEOS -> R.string.music_search_videos
        SearchFilter.ALBUMS -> R.string.music_navidrome_albums
        SearchFilter.ARTISTS -> R.string.music_search_artists
        SearchFilter.PLAYLISTS -> R.string.music_navidrome_playlists
    }
