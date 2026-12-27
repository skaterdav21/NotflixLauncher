/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicNavidromeScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import com.nuvio.tv.ui.components.pageBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.core.util.withAppLocale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class NavidromeSection { ALBUMS, PLAYLISTS }

/**
 * Navidrome / Subsonic browser. Linking supports both a phone QR page and the TV's own
 * on-screen form, because remotes are a bad place to type a server URL.
 */
@Composable
internal fun MusicNavidromeScreen(
    onClose: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit
) {
    val context = LocalContext.current
    val config by MusicNavidrome.config.collectAsState()
    val setup by MusicNavidromeSetup.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val scope = rememberCoroutineScope()

    var showServerSetup by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf(NavidromeSection.ALBUMS) }
    var albums by remember { mutableStateOf<List<NavidromeAlbum>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<NavidromePlaylist>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playlistsError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var detailReload by remember { mutableIntStateOf(0) }
    var albumDetail by remember { mutableStateOf<NavidromeAlbumDetail?>(null) }
    var playlistDetail by remember { mutableStateOf<NavidromePlaylistDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var savedMessage by remember { mutableStateOf<String?>(null) }

    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        MusicNavidrome.init(context)
        if (!MusicNavidrome.config.value.configured) {
            MusicNavidromeSetup.start(context)
        }
        withFrameNanos { }
        closeFocus.tryRequestFocus()
    }

    LaunchedEffect(config.configured) {
        if (config.configured) {
            MusicNavidromeSetup.stop()
            showServerSetup = false
        } else {
            showServerSetup = true
            MusicNavidromeSetup.start(context)
        }
    }

    LaunchedEffect(config.configured, reload) {
        if (!config.configured) return@LaunchedEffect
        loading = true
        error = null
        playlistsError = null
        val albumsResult = withContext(Dispatchers.IO) { MusicNavidrome.albums() }
        val playlistsResult = withContext(Dispatchers.IO) { MusicNavidrome.playlists() }
        albumsResult.onSuccess { albums = it }
        playlistsResult.onSuccess { playlists = it }
        val connectFailed = context.withAppLocale().getString(R.string.music_navidrome_connect_failed)
        error = albumsResult.exceptionOrNull()?.let { plainError(context, it, connectFailed) }
        playlistsError = playlistsResult.exceptionOrNull()?.let { plainError(context, it, connectFailed) }
        loading = false
    }

    LaunchedEffect(albumDetail != null || playlistDetail != null) {
        // The row pressed is gone from the screen: hold the remote on Back while its songs load.
        if (albumDetail != null || playlistDetail != null) closeFocus.tryRequestFocus()
    }

    LaunchedEffect(albumDetail?.album?.id, detailReload) {
        val album = albumDetail?.album ?: return@LaunchedEffect
        if (albumDetail?.songs?.isNotEmpty() == true) return@LaunchedEffect
        detailLoading = true
        detailError = null
        withContext(Dispatchers.IO) { MusicNavidrome.album(album.id) }.fold(
            onSuccess = { albumDetail = it },
            onFailure = { detailError = plainError(context, it, context.withAppLocale().getString(R.string.music_navidrome_album_failed)) }
        )
        detailLoading = false
    }

    LaunchedEffect(playlistDetail?.playlist?.id, detailReload) {
        val playlist = playlistDetail?.playlist ?: return@LaunchedEffect
        if (playlistDetail?.songs?.isNotEmpty() == true) return@LaunchedEffect
        detailLoading = true
        detailError = null
        withContext(Dispatchers.IO) { MusicNavidrome.playlist(playlist.id) }.fold(
            onSuccess = { playlistDetail = it },
            onFailure = { detailError = plainError(context, it, context.withAppLocale().getString(R.string.music_navidrome_playlist_failed)) }
        )
        detailLoading = false
    }

    BackHandler {
        when {
            albumDetail != null -> albumDetail = null
            playlistDetail != null -> playlistDetail = null
            showServerSetup && config.configured -> showServerSetup = false
            else -> onClose()
        }
    }

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = mobileDp(40.dp, 20.dp), vertical = mobileDp(20.dp, 12.dp))) {
            MusicPageHeader(
                title = stringResource(R.string.music_integrations_navidrome),
                subtitle = if (config.configured) config.url else stringResource(R.string.music_navidrome_link_subsonic),
                onBack = {
                    if (albumDetail != null) albumDetail = null
                    else if (playlistDetail != null) playlistDetail = null
                    else if (showServerSetup && config.configured) showServerSetup = false
                    else onClose()
                },
                backFocus = closeFocus,
                actions = if (!config.configured || albumDetail != null || playlistDetail != null) null else ({
                    MusicButton(
                        icon = Icons.Default.Refresh,
                        label = stringResource(R.string.music_refresh),
                        onClick = { reload++ }
                    )
                    MusicButton(
                        icon = Icons.Default.Settings,
                        label = stringResource(R.string.music_server),
                        onClick = { showServerSetup = true }
                    )
                })
            )

            Spacer(Modifier.height(14.dp))

            when {
                showServerSetup || !config.configured -> NavidromeSetupContent(
                    setup = setup,
                    config = config,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onStartSetup = {
                        MusicNavidromeSetup.stop()
                        MusicNavidromeSetup.start(context)
                    },
                    onCancel = if (config.configured) {
                        { showServerSetup = false }
                    } else {
                        null
                    },
                    onConnect = { url, user, password, done, failed ->
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                MusicNavidrome.connect(context, url, user, password)
                            }
                            result.fold(
                                onSuccess = {
                                    MusicNavidromeSetup.stop()
                                    showServerSetup = false
                                    done()
                                },
                                onFailure = { failed(plainError(context, it, context.getString(R.string.music_navidrome_connect_failed))) }
                            )
                        }
                    }
                )

                albumDetail != null -> AlbumDetailContent(
                    detail = albumDetail!!,
                    loading = detailLoading,
                    error = detailError,
                    playback = playback,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRetry = { detailReload++ },
                    onPlay = onPlay
                )

                playlistDetail != null -> PlaylistDetailContent(
                    detail = playlistDetail!!,
                    loading = detailLoading,
                    error = detailError,
                    playback = playback,
                    savedMessage = savedMessage,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRetry = { detailReload++ },
                    onPlay = onPlay,
                    onSave = {
                        val detail = playlistDetail
                        if (detail != null && detail.songs.isNotEmpty()) {
                            MusicLibrary.importPlaylist(detail.playlist.name, detail.songs)
                            savedMessage = context.getString(R.string.music_navidrome_saved, detail.playlist.name)
                        }
                    }
                )

                else -> MusicLibraryContent(
                    section = section,
                    onSection = { section = it },
                    albums = albums,
                    playlists = playlists,
                    loading = loading,
                    error = if (section == NavidromeSection.ALBUMS) error else playlistsError,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRetry = { reload++ },
                    onAlbum = { albumDetail = NavidromeAlbumDetail(it, emptyList()) },
                    onPlaylist = { playlist ->
                        savedMessage = null
                        playlistDetail = NavidromePlaylistDetail(playlist, emptyList())
                    }
                )
            }
        }
    }
}

@Composable
private fun NavidromeSetupContent(
    setup: NavidromeSetupState,
    config: NavidromeConfig,
    modifier: Modifier = Modifier,
    onStartSetup: () -> Unit,
    onCancel: (() -> Unit)?,
    onConnect: (String, String, String, () -> Unit, (String) -> Unit) -> Unit
) {
    // Typing is the easy way on a phone; the code is for whoever holds another one.
    val phone = rememberIsPhoneDevice()
    val code: @Composable (Modifier) -> Unit = { NavidromePhoneCard(setup, it, onStartSetup) }
    val form: @Composable (Modifier) -> Unit = { NavidromeManualCard(config, it, onCancel, onConnect) }
    Box(if (phone) modifier.verticalScroll(rememberScrollState()) else modifier) {
        MusicPair(gap = 20.dp, first = if (phone) form else code, second = if (phone) code else form)
    }
}

@Composable
private fun NavidromePhoneCard(
    setup: NavidromeSetupState,
    modifier: Modifier = Modifier,
    onStartSetup: () -> Unit
) {
    val bitmap = rememberMusicQr(setup.url)
    Column(
        modifier
            .fillMaxSize()
            .musicPanel()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.QrCode2,
                contentDescription = null,
                tint = MusicPalette.accent,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = stringResource(R.string.music_link_with_phone),
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.spokenHeading()
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.music_navidrome_scan_help),
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Small,
            lineHeight = MusicType.SmallLine,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .size(230.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MusicLook.QrPaper)
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.music_navidrome_qr),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Default.QrCode2,
                    contentDescription = null,
                    tint = MusicPalette.background,
                    modifier = Modifier.size(86.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = setup.url ?: setup.error?.let { knownText(it) } ?: stringResource(R.string.music_phone_starting),
            color = if (setup.error != null) MusicPalette.error else MusicPalette.textMuted,
            fontSize = MusicType.Tiny,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        setup.message?.let {
            Spacer(Modifier.height(6.dp))
            Text(text = it, color = MusicPalette.accent, fontSize = MusicType.Small)
        }
        Spacer(Modifier.weight(1f))
        if (setup.error != null || setup.url == null || setup.connected) {
            MusicButton(
                icon = Icons.Default.CloudDone,
                label = if (setup.connected) stringResource(R.string.tracking_status_connected)
                else stringResource(R.string.music_show_new_qr),
                onClick = onStartSetup
            )
        } else {
            Text(
                text = stringResource(R.string.music_waiting_for_phone),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Small
            )
        }
    }
}

@Composable
private fun NavidromeManualCard(
    config: NavidromeConfig,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)?,
    onConnect: (String, String, String, () -> Unit, (String) -> Unit) -> Unit
) {
    var url by remember(config.url) { mutableStateOf(config.url) }
    var username by remember(config.username) { mutableStateOf(config.username) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier
            .fillMaxSize()
            .musicPanel()
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Cloud,
                contentDescription = null,
                tint = MusicPalette.accent,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = stringResource(R.string.music_or_type_here),
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.spokenHeading()
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.music_navidrome_remote_help),
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Small,
            lineHeight = MusicType.SmallLine
        )
        Spacer(Modifier.height(14.dp))
        NavidromeField(
            label = stringResource(R.string.music_server_url),
            value = url,
            placeholder = stringResource(R.string.music_example_navidrome),
            onValueChange = { url = it }
        )
        Spacer(Modifier.height(10.dp))
        NavidromeField(
            label = stringResource(R.string.music_integrations_username),
            value = username,
            placeholder = stringResource(R.string.music_navidrome_user_placeholder),
            onValueChange = { username = it }
        )
        Spacer(Modifier.height(10.dp))
        NavidromeField(
            label = stringResource(R.string.music_integrations_password),
            value = password,
            placeholder = stringResource(R.string.music_navidrome_password_placeholder),
            onValueChange = { password = it },
            password = true
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(text = knownText(it), color = MusicPalette.error, fontSize = MusicType.Small)
        }
        Spacer(Modifier.height(NuvioTheme.spacing.md))
        Spacer(Modifier.weight(1f))
        MusicActions {
            MusicButton(
                icon = Icons.Default.CloudDone,
                label = if (busy) stringResource(R.string.music_connecting) else stringResource(R.string.music_webdav_connect_button),
                enabled = !busy,
                onClick = {
                    busy = true
                    error = null
                    onConnect(url, username, password, {
                        busy = false
                    }, {
                        busy = false
                        error = it
                    })
                }
            )
            if (onCancel != null) {
                MusicButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = stringResource(R.string.action_cancel),
                    onClick = onCancel
                )
            }
        }
    }
}

@Composable
private fun MusicLibraryContent(
    section: NavidromeSection,
    onSection: (NavidromeSection) -> Unit,
    albums: List<NavidromeAlbum>,
    playlists: List<NavidromePlaylist>,
    loading: Boolean,
    error: String?,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
    onAlbum: (NavidromeAlbum) -> Unit,
    onPlaylist: (NavidromePlaylist) -> Unit
) {
    Column(modifier) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        MusicSubTab(
            label = "${stringResource(R.string.music_navidrome_albums)} ${albums.size}",
            selected = section == NavidromeSection.ALBUMS,
            onClick = { onSection(NavidromeSection.ALBUMS) }
        )
        MusicSubTab(
            label = "${stringResource(R.string.music_navidrome_playlists)} ${playlists.size}",
            selected = section == NavidromeSection.PLAYLISTS,
            onClick = { onSection(NavidromeSection.PLAYLISTS) }
        )
    }
    Spacer(Modifier.height(12.dp))
    val albumList = rememberLazyListState()
    val playlistList = rememberLazyListState()
    when {
        loading -> MusicLoading(Modifier.fillMaxWidth().height(240.dp))
        error != null -> MusicErrorState(
            message = error,
            onRetry = onRetry,
            modifier = Modifier.fillMaxWidth().height(260.dp)
        )
        section == NavidromeSection.ALBUMS && albums.isEmpty() -> NavidromeEmpty(
            stringResource(R.string.music_navidrome_no_albums)
        )
        section == NavidromeSection.PLAYLISTS && playlists.isEmpty() -> NavidromeEmpty(
            stringResource(R.string.music_navidrome_no_playlists)
        )
        section == NavidromeSection.ALBUMS -> LazyColumn(
            Modifier.fillMaxWidth().weight(1f).listTopFade(albumList),
            state = albumList,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(albums, key = { _, album -> album.id }) { _, album ->
                NavidromeBrowseRow(
                    title = album.name,
                    subtitle = album.artist,
                    coverArt = MusicNavidrome.coverUrl(
                        MusicNavidrome.config.value,
                        album.coverArt
                    ),
                    trailing = pluralStringResource(R.plurals.music_track_count, album.songCount, album.songCount),
                    onClick = { onAlbum(album) }
                )
            }
        }
        else -> LazyColumn(
            Modifier.fillMaxWidth().weight(1f).listTopFade(playlistList),
            state = playlistList,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(playlists, key = { _, playlist -> playlist.id }) { _, playlist ->
                NavidromeBrowseRow(
                    title = playlist.name,
                    subtitle = playlist.owner ?: stringResource(R.string.music_navidrome_playlist),
                    coverArt = MusicNavidrome.coverUrl(
                        MusicNavidrome.config.value,
                        playlist.coverArt
                    ),
                    trailing = pluralStringResource(R.plurals.music_track_count, playlist.songCount, playlist.songCount),
                    onClick = { onPlaylist(playlist) }
                )
            }
        }
    }
    }
}

@Composable
private fun AlbumDetailContent(
    detail: NavidromeAlbumDetail,
    loading: Boolean,
    error: String?,
    playback: MusicPlayerStore.State,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit
) {
    Column(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        MusicArtwork(
            url = detail.album.coverArt?.let { MusicNavidrome.coverUrl(MusicNavidrome.config.value, it) },
            modifier = Modifier.size(84.dp),
            cornerRadius = 12.dp,
            iconSize = 28.dp,
            artworkPx = 480
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = detail.album.name,
                color = MusicPalette.text,
                fontSize = MusicType.Headline,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
            Text(
                text = detail.album.artist,
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pluralStringResource(R.plurals.music_track_count, detail.songs.size, detail.songs.size),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Tiny
            )
        }
        MusicButton(
            icon = Icons.Default.PlayArrow,
            label = stringResource(R.string.music_play_album),
            onClick = { if (detail.songs.isNotEmpty()) onPlay(detail.songs, 0) }
        )
    }
    Spacer(Modifier.height(10.dp))
    NavidromeSongList(
        songs = detail.songs,
        loading = loading,
        error = error,
        playback = playback,
        modifier = Modifier.weight(1f),
        onRetry = onRetry,
        onPlay = onPlay
    )
    }
}

@Composable
private fun PlaylistDetailContent(
    detail: NavidromePlaylistDetail,
    loading: Boolean,
    error: String?,
    playback: MusicPlayerStore.State,
    savedMessage: String?,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    onSave: () -> Unit
) {
    val upright = rememberIsMobileView()
    val buttons: @Composable () -> Unit = {
        MusicButton(
            icon = Icons.Default.PlayArrow,
            label = stringResource(R.string.music_play),
            onClick = { if (detail.songs.isNotEmpty()) onPlay(detail.songs, 0) }
        )
        MusicButton(
            icon = Icons.Default.Save,
            label = stringResource(R.string.music_save_to_library),
            onClick = onSave
        )
    }
    Column(modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        MusicArtwork(
            url = detail.playlist.coverArt?.let {
                MusicNavidrome.coverUrl(MusicNavidrome.config.value, it)
            },
            modifier = Modifier.size(84.dp),
            cornerRadius = 12.dp,
            iconSize = 28.dp,
            artworkPx = 480
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = detail.playlist.name,
                color = MusicPalette.text,
                fontSize = MusicType.Headline,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
            Text(
                text = detail.playlist.owner ?: stringResource(R.string.music_navidrome_playlist),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pluralStringResource(R.plurals.music_track_count, detail.songs.size, detail.songs.size),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Tiny
            )
            savedMessage?.let {
                Text(text = it, color = MusicPalette.accent, fontSize = MusicType.Tiny)
            }
        }
        if (!upright) buttons()
    }
    if (upright) {
        Spacer(Modifier.height(10.dp))
        MusicActions(buttons)
    }
    Spacer(Modifier.height(10.dp))
    NavidromeSongList(
        songs = detail.songs,
        loading = loading,
        error = error,
        playback = playback,
        modifier = Modifier.weight(1f),
        onRetry = onRetry,
        onPlay = onPlay
    )
    }
}

@Composable
internal fun NavidromeSongList(
    songs: List<Song>,
    loading: Boolean,
    error: String?,
    playback: MusicPlayerStore.State,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit
) {
    val listState = rememberLazyListState()
    when {
        loading -> MusicLoading(modifier)
        error != null -> MusicErrorState(
            message = error,
            onRetry = onRetry,
            modifier = modifier
        )
        songs.isEmpty() -> Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.music_collection_empty),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Body
            )
        }
        else -> LazyColumn(
            modifier.listTopFade(listState),
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(songs, key = { index, song -> "${song.videoId}#$index" }) { index, song ->
                MusicTrackRow(
                    song = song,
                    index = index,
                    isCurrent = playback.song?.videoId == song.videoId,
                    isPlaying = playback.isPlaying && playback.song?.videoId == song.videoId,
                    onClick = { onPlay(songs, index) },
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }
    }
}

@Composable
internal fun NavidromeBrowseRow(
    title: String,
    subtitle: String,
    coverArt: String?,
    trailing: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(66.dp)
            .musicHighlight(focused, RoundedCornerShape(11.dp), MusicPalette.surface)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicArtwork(
            url = coverArt,
            modifier = Modifier.size(48.dp),
            cornerRadius = 8.dp,
            iconSize = 20.dp,
            artworkPx = 480
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = MusicType.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(text = trailing, color = MusicPalette.textMuted, fontSize = MusicType.Tiny)
    }
}


@Composable
private fun NavidromeField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    password: Boolean = false
) {
    MusicTextField(
        label = label,
        value = value,
        placeholder = placeholder,
        onValueChange = onValueChange,
        password = password,
        fontSize = MusicType.Body
    )
}


@Composable
internal fun NavidromeEmpty(text: String) = MusicNuvioSize { com.nuvio.tv.ui.components.NuvioMessage(null, text, Modifier.fillMaxWidth().height(220.dp)) }
