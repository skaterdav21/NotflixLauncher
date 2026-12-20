package com.nuvio.tv.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song

private enum class LibraryFilter(@androidx.annotation.StringRes val labelRes: Int) {
    RECENTS(R.string.music_section_recently_played),
    LIKED(R.string.music_p2_liked_songs),
    PLAYLISTS(R.string.music_section_playlists),
    ARTISTS(R.string.music_library_followed_artists),
    DOWNLOADS(R.string.music_downloads_title)
}

@Composable
internal fun MusicLibraryScreen(
    liked: List<Song>,
    recents: List<Song>,
    playlists: List<StoredPlaylist>,
    accountName: String?,
    accountLiked: List<Song>,
    accountPlaylists: List<MusicAccountPlaylist>,
    accountArtists: List<MusicAccountArtist>,
    accountLoading: Boolean,
    onRefreshAccount: () -> Unit,
    onSignIn: () -> Unit,
    onManageAccount: () -> Unit,
    onPlayAccountLiked: (Int) -> Unit,
    onOpenAccountPlaylist: (MusicAccountPlaylist) -> Unit,
    onOpenAccountArtist: (MusicAccountArtist) -> Unit,
    onCreatePlaylist: () -> Unit,
    onPlayLiked: (Int) -> Unit,
    onPlayRecents: (Int) -> Unit,
    onOpenPlaylist: (StoredPlaylist) -> Unit,
    onOpenDownloads: () -> Unit,
    onPlayDownloaded: (List<Song>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val playback by MusicPlayer.state.collectAsState()
    val downloads by MusicDownloads.state.collectAsState()
    var filter by remember { mutableStateOf(LibraryFilter.RECENTS) }
    val firstFilterFocus = remember { FocusRequester() }
    val contentState = rememberLazyListState()

    val downloadedSongs = remember(downloads.completed) { downloads.completed.map { it.song } }
    val likedCount = liked.size + accountLiked.size
    val playlistCount = playlists.size + accountPlaylists.size

    LaunchedEffect(filter) {
        runCatching { contentState.animateScrollToItem(0) }
    }

    Row(
        modifier
            .fillMaxSize()
            .padding(horizontal = 26.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        Column(Modifier.width(330.dp).fillMaxHeight()) {
            Text(
                text = stringResource(R.string.music_tab_library),
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = 40.sp,
                lineHeight = 43.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.music_p2_your_likes_playlists_and_listening),
                color = MusicPalette.textSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(14.dp))

            LibraryRailAccount(
                accountName = accountName,
                onSignIn = onSignIn,
                onManage = onManageAccount
            )
            if (accountName != null) {
                Spacer(Modifier.height(8.dp))
                LibraryActionButton(
                    icon = Icons.Default.Refresh,
                    label = if (accountLoading) stringResource(R.string.music_p2_refreshing) else stringResource(R.string.music_p2_refresh_youtube_music),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRefreshAccount
                )
            }
            Spacer(Modifier.height(14.dp))

            LibraryFilterRow(
                icon = Icons.Default.Schedule,
                label = stringResource(LibraryFilter.RECENTS.labelRes),
                count = recents.size,
                selected = filter == LibraryFilter.RECENTS,
                modifier = Modifier.focusRequester(firstFilterFocus),
                onSelect = { filter = LibraryFilter.RECENTS }
            )
            Spacer(Modifier.height(6.dp))
            LibraryFilterRow(
                icon = Icons.Default.Favorite,
                label = stringResource(LibraryFilter.LIKED.labelRes),
                count = likedCount,
                selected = filter == LibraryFilter.LIKED,
                onSelect = { filter = LibraryFilter.LIKED }
            )
            Spacer(Modifier.height(6.dp))
            LibraryFilterRow(
                icon = Icons.Default.PlaylistPlay,
                label = stringResource(LibraryFilter.PLAYLISTS.labelRes),
                count = playlistCount,
                selected = filter == LibraryFilter.PLAYLISTS,
                onSelect = { filter = LibraryFilter.PLAYLISTS }
            )
            Spacer(Modifier.height(6.dp))
            LibraryFilterRow(
                icon = Icons.Default.Person,
                label = stringResource(LibraryFilter.ARTISTS.labelRes),
                count = accountArtists.size,
                selected = filter == LibraryFilter.ARTISTS,
                onSelect = { filter = LibraryFilter.ARTISTS }
            )
            Spacer(Modifier.height(6.dp))
            LibraryFilterRow(
                icon = Icons.Default.Download,
                label = stringResource(LibraryFilter.DOWNLOADS.labelRes),
                count = downloads.completed.size,
                selected = filter == LibraryFilter.DOWNLOADS,
                onSelect = { filter = LibraryFilter.DOWNLOADS }
            )

            Spacer(Modifier.weight(1f))

            RailNewPlaylistButton(onClick = onCreatePlaylist)
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (downloads.totalBytes > 0L) {
                    "${formatDownloadBytes(downloads.totalBytes)} on this device"
                } else {
                    stringResource(R.string.music_p2_nothing_downloaded_yet)
                },
                color = MusicPalette.textMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        LazyColumn(
            state = contentState,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "library-hero") {
                val hero = when (filter) {
                    LibraryFilter.RECENTS -> {
                        val canPlay = recents.isNotEmpty()
                        LibraryHeroModel(
                            badge = stringResource(R.string.music_p2_your_history),
                            title = stringResource(R.string.music_section_jump_back_in),
                            subtitle = if (canPlay) {
                                "${recents.size} tracks · pick up where you left off"
                            } else {
                                stringResource(R.string.music_p2_tracks_you_play_will_appear)
                            },
                            artworkUrl = recents.firstOrNull()?.thumbnailUrl,
                            primaryLabel = stringResource(R.string.music_action_play),
                            onPrimary = if (canPlay) ({ onPlayRecents(0) }) else null,
                            secondaryLabel = if (recents.size > 1) stringResource(R.string.music_p2_shuffle) else null,
                            onSecondary = if (recents.size > 1) {
                                ({ onPlayRecents(recents.indices.random()) })
                            } else {
                                null
                            }
                        )
                    }
                    LibraryFilter.LIKED -> {
                        val firstPlay: (() -> Unit)? = when {
                            accountLiked.isNotEmpty() -> ({ onPlayAccountLiked(0) })
                            liked.isNotEmpty() -> ({ onPlayLiked(0) })
                            else -> null
                        }
                        LibraryHeroModel(
                            badge = stringResource(R.string.music_p2_liked_songs),
                            title = stringResource(R.string.music_section_songs_you_love),
                            subtitle = if (likedCount > 0) {
                                "$likedCount tracks · the ones you keep coming back to"
                            } else {
                                stringResource(R.string.music_p2_songs_you_like_will_appear)
                            },
                            artworkUrl = (accountLiked.firstOrNull() ?: liked.firstOrNull())?.thumbnailUrl,
                            primaryLabel = stringResource(R.string.music_action_play),
                            onPrimary = firstPlay
                        )
                    }
                    LibraryFilter.PLAYLISTS -> {
                        val firstLocal = playlists.firstOrNull()
                        LibraryHeroModel(
                            badge = stringResource(R.string.music_p2_collection),
                            title = stringResource(R.string.music_section_your_collection),
                            subtitle = if (playlistCount > 0) {
                                "$playlistCount playlists · on this device and YouTube Music"
                            } else {
                                stringResource(R.string.music_p2_create_a_playlist_then_add)
                            },
                            artworkUrl = accountPlaylists.firstOrNull()?.thumbnailUrl
                                ?: playlists.firstOrNull()?.songs?.firstOrNull()?.thumbnailUrl,
                            primaryLabel = stringResource(R.string.music_action_new_playlist),
                            onPrimary = onCreatePlaylist,
                            secondaryLabel = if (firstLocal != null) stringResource(R.string.music_p2_open_first) else null,
                            onSecondary = if (firstLocal != null) {
                                ({ onOpenPlaylist(firstLocal) })
                            } else {
                                null
                            }
                        )
                    }
                    LibraryFilter.ARTISTS -> {
                        val firstArtist = accountArtists.firstOrNull()
                        LibraryHeroModel(
                            badge = stringResource(R.string.music_p2_collection),
                            title = stringResource(R.string.music_library_followed_artists),
                            subtitle = when {
                                accountName == null -> stringResource(R.string.music_p2_sign_in_to_youtube_music)
                                accountArtists.isNotEmpty() -> "${accountArtists.size} artists · the ones you follow on YouTube Music"
                                else -> stringResource(R.string.music_library_followed_artists_empty)
                            },
                            artworkUrl = firstArtist?.thumbnailUrl,
                            primaryLabel = stringResource(R.string.music_action_play),
                            onPrimary = null
                        )
                    }
                    LibraryFilter.DOWNLOADS -> {
                        LibraryHeroModel(
                            badge = stringResource(R.string.music_p2_offline),
                            title = stringResource(R.string.music_section_offline_library),
                            subtitle = if (downloadedSongs.isEmpty()) {
                                stringResource(R.string.music_p2_save_albums_and_playlists_for)
                            } else {
                                "${downloadedSongs.size} tracks · " +
                                    "${formatDownloadBytes(downloads.totalBytes)} · plays offline"
                            },
                            artworkUrl = downloadedSongs.firstOrNull()?.thumbnailUrl,
                            primaryLabel = stringResource(R.string.music_action_open_downloads),
                            onPrimary = onOpenDownloads,
                            secondaryLabel = if (downloadedSongs.isNotEmpty()) stringResource(R.string.music_action_play_all) else null,
                            onSecondary = if (downloadedSongs.isNotEmpty()) {
                                ({ onPlayDownloaded(downloadedSongs, 0) })
                            } else {
                                null
                            }
                        )
                    }
                }
                LibraryHero(hero)
            }

            when (filter) {
                LibraryFilter.RECENTS -> {
                    item(key = "recents-header") {
                        LibrarySectionHeader(
                            icon = Icons.Default.Schedule,
                            title = stringResource(R.string.music_section_recently_played),
                            count = recents.size,
                            horizontalPadding = 0.dp,
                            onPlayAll = if (recents.isNotEmpty()) {
                                { onPlayRecents(0) }
                            } else {
                                null
                            }
                        )
                    }
                    if (recents.isEmpty()) {
                        item(key = "recents-empty") {
                            LibraryHint(
                                icon = Icons.Default.Schedule,
                                text = stringResource(R.string.music_p2_tracks_you_play_will_appear),
                                horizontalPadding = 0.dp
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = recents,
                            key = { index, song -> "recent:${song.videoId}#$index" }
                        ) { index, song ->
                            MusicTrackRow(
                                song = song,
                                index = index,
                                isCurrent = playback.song?.videoId == song.videoId,
                                isPlaying = playback.isPlaying &&
                                    playback.song?.videoId == song.videoId,
                                onClick = { onPlayRecents(index) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                LibraryFilter.LIKED -> {
                    if (accountName != null) {
                        item(key = "account-liked-header") {
                            LibrarySectionHeader(
                                icon = Icons.Default.Favorite,
                                title = stringResource(R.string.music_section_liked_youtube),
                                count = accountLiked.size,
                                horizontalPadding = 0.dp,
                                onPlayAll = if (accountLiked.isNotEmpty()) {
                                    { onPlayAccountLiked(0) }
                                } else {
                                    null
                                }
                            )
                        }
                        if (accountLoading && accountLiked.isEmpty()) {
                            item(key = "account-liked-loading") {
                                LibraryHint(
                                    icon = Icons.Default.AccountCircle,
                                    text = stringResource(R.string.music_p2_loading_your_youtube_music_likes),
                                    horizontalPadding = 0.dp
                                )
                            }
                        } else if (accountLiked.isEmpty()) {
                            item(key = "account-liked-empty") {
                                LibraryHint(
                                    icon = Icons.Default.Favorite,
                                    text = stringResource(R.string.music_p2_songs_you_like_on_youtube),
                                    horizontalPadding = 0.dp
                                )
                            }
                        } else {
                            itemsIndexed(
                                items = accountLiked,
                                key = { index, song -> "account-liked:${song.videoId}#$index" }
                            ) { index, song ->
                                MusicTrackRow(
                                    song = song,
                                    index = index,
                                    isCurrent = playback.song?.videoId == song.videoId,
                                    isPlaying = playback.isPlaying && playback.song?.videoId == song.videoId,
                                    onClick = { onPlayAccountLiked(index) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    item(key = "local-liked-header") {
                        LibrarySectionHeader(
                            icon = Icons.Default.Favorite,
                            title = if (accountName != null) stringResource(R.string.music_p2_liked_on_this_device) else stringResource(R.string.music_p2_liked_songs),
                            count = liked.size,
                            horizontalPadding = 0.dp,
                            onPlayAll = if (liked.isNotEmpty()) {
                                { onPlayLiked(0) }
                            } else {
                                null
                            }
                        )
                    }
                    if (liked.isEmpty()) {
                        item(key = "local-liked-empty") {
                            LibraryHint(
                                icon = Icons.Default.Favorite,
                                text = stringResource(R.string.music_p2_songs_you_like_heart),
                                horizontalPadding = 0.dp
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = liked,
                            key = { index, song -> "liked:${song.videoId}#$index" }
                        ) { index, song ->
                            MusicTrackRow(
                                song = song,
                                index = index,
                                isCurrent = playback.song?.videoId == song.videoId,
                                isPlaying = playback.isPlaying && playback.song?.videoId == song.videoId,
                                onClick = { onPlayLiked(index) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                LibraryFilter.PLAYLISTS -> {
                    if (accountName != null) {
                        item(key = "account-playlists-header") {
                            LibrarySectionHeader(
                                icon = Icons.Default.PlaylistPlay,
                                title = stringResource(R.string.music_section_from_youtube),
                                count = accountPlaylists.size,
                                horizontalPadding = 0.dp
                            )
                        }
                        if (accountPlaylists.isEmpty()) {
                            item(key = "account-playlists-empty") {
                                LibraryHint(
                                    icon = Icons.Default.PlaylistPlay,
                                    text = stringResource(R.string.music_p2_playlists_from_your_youtube_music),
                                    horizontalPadding = 0.dp
                                )
                            }
                        } else {
                            item(key = "account-playlists-grid") {
                                LibraryTileGrid(
                                    items = accountPlaylists.map { playlist ->
                                        LibraryTile(
                                            artworkUrl = playlist.thumbnailUrl,
                                            title = playlist.title,
                                            subtitle = playlist.count?.let {
                                                "$it track" + if (it == 1) "" else "s"
                                            } ?: "YouTube Music",
                                            onClick = { onOpenAccountPlaylist(playlist) }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    item(key = "local-playlists-header") {
                        LibrarySectionHeader(
                            icon = Icons.Default.PlaylistPlay,
                            title = stringResource(if (accountName != null) R.string.music_section_on_this_device else R.string.music_section_playlists),
                            count = playlists.size,
                            horizontalPadding = 0.dp
                        )
                    }
                    item(key = "local-playlists-grid") {
                        LibraryTileGrid(
                            items = playlists.map { playlist ->
                                LibraryTile(
                                    artworkUrl = playlist.songs.firstOrNull()?.thumbnailUrl,
                                    title = playlist.name,
                                    subtitle = pluralStringResource(R.plurals.music_track_count, playlist.songs.size, playlist.songs.size),
                                    onClick = { onOpenPlaylist(playlist) }
                                )
                            } + LibraryTile(
                                artworkUrl = null,
                                title = stringResource(R.string.music_action_new_playlist),
                                subtitle = stringResource(R.string.music_p2_create_a_playlist),
                                isNew = true,
                                onClick = onCreatePlaylist
                            )
                        )
                    }
                }

                LibraryFilter.ARTISTS -> {
                    item(key = "artists-header") {
                        LibrarySectionHeader(
                            icon = Icons.Default.Person,
                            title = stringResource(R.string.music_library_followed_artists),
                            count = accountArtists.size,
                            horizontalPadding = 0.dp
                        )
                    }
                    when {
                        accountName == null -> item(key = "artists-signin") {
                            LibraryHint(
                                icon = Icons.Default.AccountCircle,
                                text = stringResource(R.string.music_p2_sign_in_to_youtube_music),
                                horizontalPadding = 0.dp
                            )
                        }
                        accountArtists.isEmpty() -> item(key = "artists-empty") {
                            LibraryHint(
                                icon = Icons.Default.Person,
                                text = stringResource(R.string.music_library_followed_artists_empty),
                                horizontalPadding = 0.dp
                            )
                        }
                        else -> item(key = "artists-grid") {
                            LibraryTileGrid(
                                items = accountArtists.map { artist ->
                                    LibraryTile(
                                        artworkUrl = artist.thumbnailUrl,
                                        title = artist.name,
                                        subtitle = stringResource(R.string.music_p2_artist),
                                        onClick = { onOpenAccountArtist(artist) }
                                    )
                                }
                            )
                        }
                    }
                }

                LibraryFilter.DOWNLOADS -> {
                    item(key = "downloads-card") {
                        DownloadsLibraryRow(
                            count = downloads.completed.size,
                            bytes = downloads.totalBytes,
                            active = downloads.active.size + downloads.starting.size,
                            onClick = onOpenDownloads,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item(key = "downloads-hint") {
                        LibraryHint(
                            icon = Icons.Default.Download,
                            text = stringResource(R.string.music_p2_manage_downloads_retry_failures_and),
                            horizontalPadding = 0.dp
                        )
                    }
                    if (downloadedSongs.isNotEmpty()) {
                        item(key = "downloaded-tracks-header") {
                            LibrarySectionHeader(
                                icon = Icons.Default.Download,
                                title = stringResource(R.string.music_section_downloaded_tracks),
                                count = downloadedSongs.size,
                                horizontalPadding = 0.dp,
                                onPlayAll = { onPlayDownloaded(downloadedSongs, 0) }
                            )
                        }
                        item(key = "downloaded-tracks-grid") {
                            LibraryTileGrid(
                                items = downloadedSongs.take(12).mapIndexed { index, song ->
                                    LibraryTile(
                                        artworkUrl = song.thumbnailUrl,
                                        title = song.title,
                                        subtitle = song.artist,
                                        onClick = { onPlayDownloaded(downloadedSongs, index) }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
