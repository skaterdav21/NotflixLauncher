/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicLibraryScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.youtube.focusSoon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.listTopFade

/** A playlist kept on this TV. */
@Composable
internal fun MusicLocalPlaylistScreen(
    playlist: StoredPlaylist,
    onBack: () -> Unit,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    pageArt: MusicPageArt = remember { MusicPageArt() }
) {
    val playing by rememberPlayingSong()
    val songs = remember(playlist.songs) { playlist.songs.map { it.toSong() } }
    val columns = rememberTrackColumns(songs)
    val playFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    val (tint, onArt) = rememberArtTint(songs.firstNotNullOfOrNull { it.thumbnailUrl })
    val listState = rememberLazyListState()
    pageArt.Show(photo = null, tint = tint, list = listState, onBack = onBack)

    LaunchedEffect(playlist.id) {
        focusSoon(if (songs.isEmpty()) backFocus else playFocus)
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(key = "local-playlist-header") {
            MusicCollectionHeader(
                kind = stringResource(R.string.music_screen_playlist),
                title = playlist.name,
                line = pluralStringResource(R.plurals.music_track_count, songs.size, songs.size),
                description = "",
                glow = tint,
                onBack = onBack,
                backFocus = backFocus,
                cover = { size -> MusicCollectionCover(size, playlist.name, url = null, mixed = songs, onArtColor = onArt) }
            ) {
                if (songs.isNotEmpty()) {
                    MusicPlayButtons(playFocus, onPlay = { onPlay(0) }, onShuffle = onShuffle)
                    MusicDownloadAllButton(songs)
                }
                MusicRoundButton(Icons.Default.Delete, stringResource(R.string.music_p2_delete_playlist), named = true, onClick = onDelete)
            }
        }
        if (songs.isEmpty()) {
            item(key = "local-playlist-empty") {
                MusicEmptyState(
                    title = stringResource(R.string.music_p2_no_songs_yet),
                    message = stringResource(R.string.music_p2_add_songs_from_now_playing),
                    modifier = Modifier.fillMaxWidth().height(280.dp)
                )
            }
        } else {
            if (columns != null) item(key = "local-playlist-columns") { MusicTrackColumnNames(columns, Modifier.padding(horizontal = 26.dp)) }
            itemsIndexed(
                items = songs,
                key = { index, song -> "${song.videoId}#$index" }
            ) { index, song ->
                MusicTrackRow(
                    song = song,
                    index = index,
                    isCurrent = playing.videoId == song.videoId,
                    isPlaying = playing.running && playing.videoId == song.videoId,
                    onClick = { onPlay(index) },
                    columns = columns,
                    modifier = Modifier.padding(horizontal = 26.dp)
                )
            }
        }
    }
}
