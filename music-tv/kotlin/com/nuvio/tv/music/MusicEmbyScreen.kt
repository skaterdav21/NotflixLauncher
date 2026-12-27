package com.nuvio.tv.music

import com.nuvio.tv.ui.components.pageBackground
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Your Emby or Jellyfin server's albums, newest first, and an album's songs. */
@Composable
internal fun MusicEmbyScreen(onClose: () -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    val context = LocalContext.current
    val config by MusicEmby.config.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    var albums by remember { mutableStateOf<List<EmbyAlbum>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var openAlbum by remember { mutableStateOf<EmbyAlbum?>(null) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var songsLoading by remember { mutableStateOf(false) }
    var songsError by remember { mutableStateOf<String?>(null) }
    var songsReload by remember { mutableIntStateOf(0) }
    var showSetup by remember { mutableStateOf(false) }
    val backFocus = remember { FocusRequester() }
    val albumsError = stringResource(R.string.music_emby_albums_error)
    val albumError = stringResource(R.string.music_emby_album_error)

    LaunchedEffect(Unit) {
        MusicEmby.init(context)
        withFrameNanos { }
        backFocus.tryRequestFocus()
        if (!MusicEmby.config.value.configured) showSetup = true
    }

    LaunchedEffect(config, reload) {
        albums = emptyList()
        error = null
        if (!config.configured) return@LaunchedEffect
        loading = true
        withContext(Dispatchers.IO) { MusicEmby.albums() }.fold(
            onSuccess = { albums = it },
            onFailure = { error = plainError(context, it, albumsError) }
        )
        loading = false
    }

    LaunchedEffect(openAlbum?.id, songsReload) {
        val album = openAlbum ?: return@LaunchedEffect
        songsLoading = true
        songsError = null
        songs = emptyList()
        // The album pressed is gone from the screen: hold the remote on Back while its songs load.
        backFocus.tryRequestFocus()
        withContext(Dispatchers.IO) { MusicEmby.albumSongs(album.id) }.fold(
            onSuccess = { songs = it },
            onFailure = { songsError = plainError(context, it, albumError) }
        )
        songsLoading = false
    }

    fun back() {
        if (openAlbum != null) openAlbum = null else onClose()
    }
    BackHandler { back() }

    val album = openAlbum
    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = mobileDp(40.dp, 20.dp), vertical = mobileDp(20.dp, 12.dp))) {
            MusicPageHeader(
                title = album?.name ?: stringResource(R.string.music_emby_page_title),
                subtitle = when {
                    album != null -> album.artist
                    config.configured -> stringResource(R.string.music_mx_emby_connected, config.server, if (config.isJellyfin) "Jellyfin" else "Emby")
                    else -> stringResource(R.string.tracking_status_disconnected)
                },
                onBack = ::back,
                backFocus = backFocus,
                actions = {
                    when {
                        album != null -> if (songs.isNotEmpty()) {
                            MusicButton(stringResource(R.string.music_play_album), { onPlay(songs, 0) }, icon = Icons.Default.PlayArrow)
                        }
                        !config.configured -> MusicButton(stringResource(R.string.music_mx_connect), { showSetup = true }, icon = Icons.Default.Settings)
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                            MusicButton(stringResource(R.string.music_refresh), { reload++ }, icon = Icons.Default.Refresh)
                            MusicButton(stringResource(R.string.music_server), { showSetup = true }, icon = Icons.Default.Settings)
                        }
                    }
                }
            )
            Spacer(Modifier.height(14.dp))
            val albumList = rememberLazyListState()
            when {
                !config.configured -> NavidromeEmpty(stringResource(R.string.music_err_emby_off))
                album != null -> if (!songsLoading && songsError == null && songs.isEmpty()) {
                    NavidromeEmpty(stringResource(R.string.music_emby_no_tracks))
                } else {
                    NavidromeSongList(
                        songs = songs, loading = songsLoading, error = songsError, playback = playback,
                        modifier = Modifier.weight(1f).fillMaxWidth(), onRetry = { songsReload++ }, onPlay = onPlay
                    )
                }
                error != null -> MusicErrorState(error.orEmpty(), { reload++ }, Modifier.weight(1f))
                albums.isEmpty() && !loading -> NavidromeEmpty(stringResource(R.string.music_emby_no_albums))
                albums.isEmpty() -> MusicLoading(Modifier.weight(1f).fillMaxWidth())
                else -> LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).listTopFade(albumList),
                    state = albumList,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(albums, key = { it.id }) { item ->
                        NavidromeBrowseRow(
                            title = item.name,
                            subtitle = item.artist,
                            coverArt = MusicEmby.imageUrl(item),
                            trailing = if (item.songCount > 0) pluralStringResource(R.plurals.music_track_count, item.songCount, item.songCount) else "",
                            onClick = { openAlbum = item }
                        )
                    }
                }
            }
        }
    }
    if (showSetup) EmbySetupDialog(config, onDismiss = { showSetup = false })
}

/** Signs in to the server. The password is used once; only the token the server gives back is kept. */
@Composable
private fun EmbySetupDialog(initial: EmbyMusicConfig, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(initial.server) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var jellyfin by remember { mutableStateOf(initial.isJellyfin) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstFocus.tryRequestFocus()
    }

    fun connect() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { MusicEmby.connect(context, server, username, password, jellyfin) }
            busy = false
            result.onSuccess { onDismiss() }
                .onFailure { error = plainError(context, it, context.getString(R.string.music_mx_emby_couldnt_connect)) }
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.music_mx_emby_title),
        subtitle = stringResource(R.string.music_mx_emby_intro),
        width = 620.dp,
        suppressFirstKeyUp = false
    ) {
        // The brand names are the same in every language.
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            MusicSubTab("Emby", !jellyfin, { jellyfin = false }, Modifier.focusRequester(firstFocus))
            MusicSubTab("Jellyfin", jellyfin, { jellyfin = true })
        }
        MusicTextField(
            label = stringResource(R.string.music_mx_emby_server), value = server, placeholder = "192.168.1.20:8096",
            onValueChange = { server = it }, modifier = Modifier.fillMaxWidth()
        )
        MusicTextField(
            label = stringResource(R.string.music_mx_emby_username), value = username, placeholder = "",
            onValueChange = { username = it }, modifier = Modifier.fillMaxWidth()
        )
        MusicTextField(
            label = stringResource(R.string.music_mx_emby_password), value = password, placeholder = "",
            onValueChange = { password = it }, modifier = Modifier.fillMaxWidth(), password = true, onDone = ::connect
        )
        error?.let { Text(knownText(it), color = MusicPalette.error, fontSize = MusicType.Small) }
        MusicActions {
            MusicButton(stringResource(if (busy) R.string.music_mx_connecting else R.string.music_mx_connect), ::connect, enabled = !busy)
            MusicButton(stringResource(R.string.music_mx_cancel), onDismiss)
            if (initial.configured) MusicButton(stringResource(R.string.music_mx_disconnect), {
                MusicEmby.disconnect(context)
                onDismiss()
            })
        }
    }
}
