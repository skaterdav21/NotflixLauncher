package com.nuvio.tv.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.YtMusicRepository
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.domain.model.SectionScale
import com.nuvio.tv.domain.model.SectionScales
import com.nuvio.tv.ui.scale.LocalSectionScales
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MusicVideoRequest(val video: Song, val startPositionMs: Long)

/** A queue item that can open the full-screen video player instead of audio-only. */
private fun Song.hasMusicVideo(): Boolean =
    localUri == null &&
        !videoId.startsWith("local:") &&
        !videoId.startsWith("webdav:") &&
        !videoId.startsWith("navidrome:")

/**
 * The Music section: YouTube Music browsing, search and an audio-first player, in BitChord's
 * Apple-Music-inspired layout.
 *
 * Ported from BitChord (GPL-3.0); see the Credits section of the README.
 */
@Composable
fun MusicScreen(
    viewModel: MusicViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val liked by MusicLibrary.liked.collectAsState()
    val recents by MusicLibrary.recents.collectAsState()
    val playlists by MusicLibrary.playlists.collectAsState()
    val homeRows by MusicHomeRows.config.collectAsState()
    val spotifySync by MusicSpotifyWebSync.state.collectAsState()
    val party by MusicPartyManager.state.collectAsState()
    val accountViewModel: YouTubeAccountViewModel = hiltViewModel()
    val geminiViewModel: MusicGeminiViewModel = hiltViewModel()
    val gemini by geminiViewModel.state.collectAsState()
    // Music keeps its own YouTube profile choice, separate from OneTube's.
    remember(accountViewModel) { accountViewModel.useScope(com.nuvio.tv.youtube.AccountScope.MUSIC) }
    val account by accountViewModel.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showNowPlaying by remember { mutableStateOf(MusicLaunchRequest.consumeNowPlaying()) }
    var musicVideo by remember { mutableStateOf<MusicVideoRequest?>(null) }
    var musicVideoMinimized by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showParty by remember { mutableStateOf(false) }
    var showWebDav by remember { mutableStateOf(false) }
    var showIntegrations by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var showNavidrome by remember { mutableStateOf(false) }
    var showEmby by remember { mutableStateOf(false) }
    var showAccount by remember { mutableStateOf(false) }
    var lastAccountKey by remember { mutableStateOf<String?>(null) }
    var openPlaylistId by remember { mutableStateOf<String?>(null) }
    val topNavFocus = remember { FocusRequester() }
    val miniPlayerFocus = remember { FocusRequester() }
    val openNuvioSidebar = LocalOpenSidebar.current
    val sidebarExpanded = LocalSidebarExpanded.current
    val openPlaylist = playlists.firstOrNull { it.id == openPlaylistId }
    val view = LocalView.current

    // A TV treats a paused video surface as idle and starts its screensaver. Keep the window
    // awake while music is actually playing (or between tracks), while a party is waiting for
    // guests, and let it sleep again when playback stops or the Music section is left.
    val keepAwake = playback.isPlaying || playback.isBuffering || party.running
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    // Leaving the Music section stops the audio unless "Keep music playing" is on.
    DisposableEffect(Unit) {
        onDispose { MusicPlayer.onLeaveMusicScreen() }
    }

    // Leaving Nuvio for the TV launcher (or another app) must not leave audio running.
    // Pause instead of stop so the queue and position survive for the next visit.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val current = MusicPlayer.state.value
                if (!MusicSettings.keepPlayingWhileBrowsing.value &&
                    (current.isPlaying || current.isBuffering)
                ) {
                    MusicPlayer.pause()
                }
                MusicPlayer.persistNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        MusicPlayer.init(context)
        MusicLibrary.init(context)
        MusicDownloads.init(context)
        accountViewModel.refresh()
    }

    LaunchedEffect(account.checked, account.signedIn, account.accountName, account.accounts) {
        if (!account.checked) return@LaunchedEffect
        val key = buildString {
            append(account.signedIn)
            append(':')
            append(account.accountName)
            account.accounts.firstOrNull { it.selected }?.let {
                append(':')
                append(it.id)
            }
        }
        if (key != lastAccountKey) {
            lastAccountKey = key
            viewModel.reloadForAccount()
        }
    }

    fun play(items: List<Song>, index: Int) {
        if (items.isEmpty()) return
        viewModel.play(items, index.coerceIn(0, items.lastIndex))
        showNowPlaying = true
    }

    fun openShelfItem(shelf: HomeShelf, index: Int) {
        val item = shelf.items.getOrNull(index) ?: return
        // Playlist/mix cards can carry a preview track. Open the playlist itself rather than
        // playing that one preview and leaving the rest of the mix behind.
        val playlistId = item.browseId?.takeIf {
            it.startsWith("account:playlist:") ||
                it.startsWith("VL") || it.startsWith("PL") || it.startsWith("OLAK5uy_") ||
                it.startsWith("RD") || it.startsWith("MPRE")
        }
        if (playlistId != null) {
            val isAlbum = playlistId.startsWith("MPRE")
            val detailId = if (playlistId.startsWith("account:") ||
                playlistId.startsWith("VL") || isAlbum
            ) {
                playlistId
            } else {
                "VL$playlistId"
            }
            viewModel.openDetail(
                browseId = detailId,
                title = item.title,
                subtitle = item.subtitle,
                thumbnailUrl = item.thumbnailUrl,
                type = if (isAlbum) BrowseType.ALBUM else BrowseType.PLAYLIST
            )
        } else if (item.videoId != null) {
            viewModel.playShelfItem(shelf, index)
            showNowPlaying = true
        } else {
            item.browseId?.let { id ->
                viewModel.openDetail(
                    browseId = id,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = item.thumbnailUrl,
                    type = browseTypeOf(id)
                )
            }
        }
    }

    fun showVideoFor(song: Song, startMs: Long, keepMini: Boolean = false) {
        // A local track has no YouTube video; leave the video screen and let its audio play.
        if (!song.hasMusicVideo()) {
            musicVideo = null
            musicVideoMinimized = false
            if (!keepMini) showNowPlaying = true
            return
        }
        scope.launch {
            val video = if (song.isVideo) song else withContext(Dispatchers.IO) {
                YtMusicRepository.resolveVideo(song) ?: song
            }
            musicVideoMinimized = keepMini
            musicVideo = MusicVideoRequest(video, startMs)
        }
    }

    fun skipVideo(direction: Int, auto: Boolean = false) {
        val s = MusicPlayer.state.value
        if (s.queue.isEmpty() || s.index !in s.queue.indices) return
        val target = when {
            direction > 0 && s.index < s.queue.lastIndex -> s.index + 1
            direction < 0 && s.index > 0 -> s.index - 1
            direction > 0 && s.repeatMode == RepeatMode.ALL -> 0
            direction < 0 && s.repeatMode == RepeatMode.ALL -> s.queue.lastIndex
            else -> null
        }
        if (target == null) {
            // End of the queue. Let the audio player do its usual autoplay/stop, then
            // hand back to Now Playing because there is no next video to show.
            if (auto && direction > 0) {
                MusicPlayer.next(auto = true)
                musicVideo = null
                if (!musicVideoMinimized) showNowPlaying = true
                musicVideoMinimized = false
            }
            return
        }
        val next = s.queue[target]
        // A local track has no video to open: start its audio and let showVideoFor
        // hand the screen back to Now Playing.
        MusicPlayer.jumpTo(target, play = !next.hasMusicVideo())
        MusicPlayer.state.value.song?.let { showVideoFor(it, 0L, keepMini = musicVideoMinimized) }
    }

    fun selectVideoQueue(index: Int) {
        if (index !in MusicPlayer.state.value.queue.indices) return
        MusicPlayer.jumpTo(index, play = false)
        MusicPlayer.state.value.song?.let { showVideoFor(it, 0L) }
    }

    fun closeVideo(videoPositionMs: Long) {
        val request = musicVideo ?: return
        val mapped = MusicPlayer.audioPositionForVideo(request.video.videoId, videoPositionMs)
        musicVideo = null
        musicVideoMinimized = false
        showNowPlaying = true
        MusicPlayer.jumpTo(MusicPlayer.state.value.index, mapped, play = true)
    }

    fun selectTab(tab: MusicTab) {
        openPlaylistId = null
        showIntegrations = false
        showWebDav = false
        showSources = false
        showNavidrome = false
        // Leave a mood/genre detail instead of keeping it as a hidden overlay that would
        // swallow the first Back press on the new tab.
        if (state.explore.selected != null) viewModel.closeMood()
        if (state.detail.open) viewModel.closeDetail()
        viewModel.selectTab(tab)
    }

    val musicOverlayOpen = showNowPlaying || state.detail.open ||
        state.explore.selected != null || openPlaylistId != null ||
        showSettings || showDownloads || showParty || showWebDav ||
        showIntegrations || showSources || showNavidrome || showEmby || showAccount ||
        (musicVideo != null && !musicVideoMinimized)

    // Re-anchor focus to the selected top tab whenever the tab changes or an overlay closes.
    // Without this, tapping a tab (which does not move focus) or closing Integrations leaves
    // the remote with no focused control, and the next D-pad press lands somewhere random.
    LaunchedEffect(state.tab, musicOverlayOpen, musicVideoMinimized) {
        if (!musicOverlayOpen && !musicVideoMinimized) {
            kotlinx.coroutines.delay(250)
            runCatching { topNavFocus.requestFocus() }
        }
    }

    BackHandler(
        enabled = showNowPlaying || state.detail.open ||
            state.explore.selected != null || openPlaylistId != null
    ) {
        when {
            showNowPlaying -> showNowPlaying = false
            state.detail.open -> viewModel.closeDetail()
            openPlaylistId != null -> openPlaylistId = null
            else -> viewModel.closeMood()
        }
    }

    // Music is a menu page like Live TV/Sports. At its root, Back opens Nuvio's side menu
    // instead of letting the navigation stack pop back to Home. Overlays and the open menu
    // keep their own Back handling.
    BackHandler(enabled = !musicOverlayOpen && !sidebarExpanded) {
        openNuvioSidebar()
    }

    MusicTextTheme {
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    // Menu (or Info) jumps to the corner video; Back from there returns to
                    // browsing. This makes the mini player reachable without hunting through
                    // the whole Home feed.
                    if (
                        musicVideoMinimized &&
                        event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Menu || event.key == Key.Info)
                    ) {
                        runCatching { miniPlayerFocus.requestFocus() }
                        true
                    } else {
                        false
                    }
                }
        ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MusicPalette.background)
        ) {
            MusicTopNavigation(
                selectedTab = state.tab,
                onTabSelected = ::selectTab,
                playback = playback,
                accountName = account.accountName,
                accountAvatar = account.accounts.firstOrNull { it.selected }?.avatar,
                partyRunning = party.running,
                onOpenNowPlaying = { showNowPlaying = true },
                onStopAndClear = { MusicPlaybackService.stopAndClear(context) },
                onOpenAccount = { showAccount = true },
                onOpenSettings = { showSettings = true },
                onOpenParty = { showParty = true },
                onOpenIntegrations = {
                    showIntegrations = true
                    showWebDav = false
                    showNavidrome = false
                },
                onOpenNuvioMenu = { openNuvioSidebar() },
                initialFocus = topNavFocus
            )
            if (playback.error != null && playback.song == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 26.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x33FF6B6B))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = playback.error.orEmpty(),
                        color = MusicPalette.error,
                        fontSize = 13.sp
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    showWebDav -> MusicWebDavScreen(
                        onClose = {
                            showWebDav = false
                            showIntegrations = true
                        },
                        onPlay = { songs, index ->
                            showWebDav = false
                            showIntegrations = false
                            MusicPlayer.playQueue(songs, index)
                            showNowPlaying = true
                        }
                    )
                    showNavidrome -> MusicNavidromeScreen(
                        onClose = {
                            showNavidrome = false
                            showIntegrations = true
                        },
                        onPlay = { songs, index ->
                            showNavidrome = false
                            showIntegrations = false
                            MusicPlayer.playQueue(songs, index)
                            showNowPlaying = true
                        }
                    )
                    showEmby -> MusicEmbyScreen(
                        onClose = {
                            showEmby = false
                            showIntegrations = true
                        },
                        onPlay = { songs, index ->
                            showEmby = false
                            showIntegrations = false
                            MusicPlayer.playQueue(songs, index)
                            showNowPlaying = true
                        }
                    )
                    showSources -> MusicSourcesScreen(
                        onClose = {
                            showSources = false
                            showIntegrations = true
                        }
                    )
                    showIntegrations -> MusicIntegrationsScreen(
                        onClose = { showIntegrations = false },
                        onOpenWebDav = {
                            showIntegrations = false
                            showWebDav = true
                        },
                        onOpenNavidrome = {
                            showIntegrations = false
                            showNavidrome = true
                        },
                        onOpenEmby = {
                            showIntegrations = false
                            showEmby = true
                        },
                        onOpenSources = {
                            showIntegrations = false
                            showSources = true
                        }
                    )
                    state.detail.open -> MusicDetailScreen(
                        state = state.detail,
                        onBack = viewModel::closeDetail,
                        onPlay = { index ->
                            viewModel.playDetail(index)
                            showNowPlaying = true
                        },
                        onRetry = {
                            val detail = state.detail
                            viewModel.openDetail(
                                browseId = detail.browseId,
                                title = detail.title,
                                subtitle = detail.subtitle,
                                thumbnailUrl = detail.thumbnailUrl,
                                type = detail.type
                            )
                        },
                        onShelfItemClick = ::openShelfItem,
                        onLoadMore = viewModel::loadMoreDetail
                    )
                    state.tab == MusicTab.HOME -> MusicHomeScreen(
                        state = state.home,
                        onShelfItemClick = ::openShelfItem,
                        onHeroDetails = { item ->
                            item.browseId?.let { id ->
                                viewModel.openDetail(
                                    browseId = id,
                                    title = item.title,
                                    subtitle = item.subtitle,
                                    thumbnailUrl = item.thumbnailUrl,
                                    type = browseTypeOf(id)
                                )
                            }
                        },
                        onLoadMore = viewModel::loadMoreHome,
                        onRetry = viewModel::loadHome,
                        recentSongs = recents.map { it.toSong() },
                        localPlaylists = playlists,
                        accountPlaylists = state.accountLibrary.playlists,
                        homeRows = homeRows,
                        gemini = gemini,
                        onPlayCurated = { songs, index -> play(songs, index) },
                        onPlayMix = { mix -> play(mix.tracks, 0) },
                        onOpenLocalPlaylist = { playlist ->
                            openPlaylistId = playlist.id
                            viewModel.selectTab(MusicTab.LIBRARY)
                        },
                        onOpenAccountPlaylist = { playlist ->
                            viewModel.openDetail(
                                browseId = "account:playlist:${playlist.id}",
                                title = playlist.title,
                                subtitle = context.getString(R.string.music_screen_playlist),
                                thumbnailUrl = playlist.thumbnailUrl,
                                type = BrowseType.PLAYLIST
                            )
                        }
                    )
                    state.tab == MusicTab.DISCOVER -> MusicDiscoverScreen(
                        curation = state.home.curation,
                        loading = state.home.curationLoading,
                        onPlaySongs = { songs, index -> play(songs, index) },
                        onOpenRelease = { release ->
                            viewModel.openDetail(
                                browseId = release.browseId,
                                title = release.title,
                                subtitle = release.artist,
                                thumbnailUrl = release.thumbnailUrl,
                                type = BrowseType.ALBUM
                            )
                        },
                        onOpenArtist = { artist ->
                            viewModel.openDetail(
                                browseId = artist.browseId,
                                title = artist.name,
                                subtitle = context.getString(R.string.music_p2_artist),
                                thumbnailUrl = artist.thumbnailUrl,
                                type = BrowseType.ARTIST
                            )
                        }
                    )
                    state.tab == MusicTab.EXPLORE -> MusicExploreScreen(
                        state = state.explore,
                        onMoodClick = viewModel::openMood,
                        onMoodBack = viewModel::closeMood,
                        onShelfItemClick = ::openShelfItem,
                        onPlayShelfItem = { shelf, index ->
                            viewModel.playShelfItem(shelf, index)
                            showNowPlaying = true
                        },
                        onRetry = viewModel::loadExplore
                    )
                    state.tab == MusicTab.LIBRARY && openPlaylist != null ->
                        MusicLocalPlaylistScreen(
                            playlist = openPlaylist,
                            onBack = { openPlaylistId = null },
                            onPlay = { index ->
                                play(openPlaylist.songs.map { it.toSong() }, index)
                            },
                            onDelete = {
                                MusicLibrary.deletePlaylist(openPlaylist.id)
                                openPlaylistId = null
                            }
                        )
                    state.tab == MusicTab.LIBRARY -> MusicLibraryScreen(
                        liked = liked.map { it.toSong() },
                        recents = recents.map { it.toSong() },
                        playlists = playlists,
                        accountName = account.accountName,
                        accountLiked = state.accountLibrary.liked,
                        accountPlaylists = state.accountLibrary.playlists,
                        accountArtists = state.accountLibrary.artists,
                        accountLoading = state.accountLibrary.loading,
                        onRefreshAccount = viewModel::refreshAccountLibrary,
                        onSignIn = {
                            showAccount = true
                            accountViewModel.startSignIn()
                        },
                        onManageAccount = { showAccount = true },
                        onPlayAccountLiked = { index ->
                            play(state.accountLibrary.liked, index)
                        },
                        onOpenAccountPlaylist = { playlist ->
                            viewModel.openDetail(
                                browseId = "account:playlist:${playlist.id}",
                                title = playlist.title,
                                subtitle = context.getString(R.string.music_screen_youtube_account),
                                thumbnailUrl = playlist.thumbnailUrl,
                                type = BrowseType.PLAYLIST
                            )
                        },
                        onOpenAccountArtist = { artist ->
                            viewModel.openDetail(
                                browseId = artist.browseId,
                                title = artist.name,
                                subtitle = context.getString(R.string.music_p2_artist),
                                thumbnailUrl = artist.thumbnailUrl,
                                type = BrowseType.ARTIST
                            )
                        },
                        onCreatePlaylist = {
                            val created = MusicLibrary.createPlaylist()
                            openPlaylistId = created.id
                        },
                        onPlayLiked = { index ->
                            play(liked.map { it.toSong() }, index)
                        },
                        onPlayRecents = { index ->
                            play(recents.map { it.toSong() }, index)
                        },
                        onOpenPlaylist = { playlist -> openPlaylistId = playlist.id },
                        onOpenDownloads = { showDownloads = true },
                        onPlayDownloaded = { songs, index -> play(songs, index) }
                    )
                    state.tab == MusicTab.LOCAL -> MusicLocalScreen(
                        onPlay = { songs, index -> play(songs, index) }
                    )
                    else -> MusicSearchScreen(
                        state = state.search,
                        onQueryChange = viewModel::onSearchQueryChanged,
                        onSubmit = { query ->
                            viewModel.submitSearch(query)
                        },
                        onFilterChange = viewModel::setSearchFilter,
                        onTrackClick = { song ->
                            val songs = state.search.songs
                            val index = songs.indexOfFirst { it.videoId == song.videoId }
                                .coerceAtLeast(0)
                            play(songs, index)
                        },
                        onBrowseClick = { item ->
                            viewModel.openDetail(
                                browseId = item.browseId,
                                title = item.title,
                                subtitle = item.subtitle,
                                thumbnailUrl = item.thumbnailUrl,
                                type = item.type
                            )
                        },
                        onLoadMore = viewModel::loadMoreSearch
                    )
                }
                if (spotifySync.busy) {
                    Row(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(24.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MusicPalette.surfaceRaised)
                            .border(1.dp, MusicPalette.accent, RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MusicPalette.accent
                        )
                        Text(
                            text = spotifySync.progress ?: stringResource(R.string.music_spotify_syncing),
                            color = MusicPalette.text,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 380.dp)
                        )
                    }
                }
            }
        }
        musicVideo?.let { request ->
            Box(
                Modifier.then(
                    if (musicVideoMinimized) {
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 28.dp, bottom = 24.dp)
                    } else {
                        Modifier.fillMaxSize()
                    }
                )
            ) {
                MusicVideoPlayerScreen(
                    video = request.video,
                    startPositionMs = request.startPositionMs,
                    minimized = musicVideoMinimized,
                    onMinimize = { musicVideoMinimized = true },
                    onExpand = { musicVideoMinimized = false },
                    onMiniFocusExit = { runCatching { topNavFocus.requestFocus() } },
                    miniFocusRequester = miniPlayerFocus,
                    onClose = ::closeVideo,
                    onSkip = { skipVideo(it) },
                    onSelectQueue = ::selectVideoQueue,
                    onEnded = { skipVideo(1, auto = true) },
                    modifier = if (musicVideoMinimized) {
                        Modifier
                            .width(360.dp)
                            .height(203.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                2.dp,
                                MusicPalette.accent.copy(alpha = 0.8f),
                                RoundedCornerShape(14.dp)
                            )
                    } else {
                        Modifier
                    }
                )
            }
        }
        }
    }

    if (showNowPlaying) {
        MusicOverlayDialog(onDismiss = { showNowPlaying = false }) {
            MusicNowPlayingScreen(
                onClose = { showNowPlaying = false },
                onOpenSettings = { showSettings = true },
                onOpenMusicVideo = { video, startPositionMs ->
                    MusicPlayer.pause()
                    musicVideoMinimized = false
                    musicVideo = MusicVideoRequest(video, startPositionMs)
                    showNowPlaying = false
                },
                onOpenArtist = { song ->
                    viewModel.openArtist(song) { showNowPlaying = false }
                },
                onOpenAlbum = { song ->
                    viewModel.openAlbum(song) { showNowPlaying = false }
                }
            )
        }
    }

    if (showSettings) {
        MusicOverlayDialog(onDismiss = { showSettings = false }) {
            MusicSettingsScreen(onClose = { showSettings = false })
        }
    }

    if (showDownloads) {
        MusicOverlayDialog(onDismiss = { showDownloads = false }) {
            MusicDownloadsScreen(
                onClose = { showDownloads = false },
                onPlay = { songs, index ->
                    showDownloads = false
                    MusicPlayer.playQueue(songs, index)
                    showNowPlaying = true
                }
            )
        }
    }

    if (showParty) {
        MusicOverlayDialog(onDismiss = { showParty = false }) {
            MusicPartyScreen(onClose = { showParty = false })
        }
    }

    if (showAccount) {
        MusicOverlayDialog(onDismiss = { showAccount = false }) {
            MusicAccountScreen(
                account = account,
                onClose = { showAccount = false },
                onSignIn = { accountViewModel.startSignIn() },
                onCancelSignIn = { accountViewModel.cancelSignIn() },
                onSelectAccount = { id ->
                    accountViewModel.selectAccount(id) { viewModel.reloadForAccount() }
                },
                onAddAccount = { accountViewModel.startSignIn() },
                onSignOut = {
                    accountViewModel.signOut { viewModel.reloadForAccount() }
                }
            )
        }
    }
}

@Composable
private fun MusicTextTheme(
    scale: SectionScale? = null,
    content: @Composable () -> Unit
) {
    val base = LocalTextStyle.current
    val density = LocalDensity.current
    // Music is a dense, editorial section. The main screen is scaled by the Music section
    // setting above the NavHost; dialogs open in their own window and lose that density, so
    // MusicOverlayDialog passes the same section scale in here.
    val scaledDensity = if (scale == null || (scale.textPercent == 100 && scale.uiPercent == 100)) {
        density
    } else {
        remember(density, scale) {
            Density(
                density = density.density * scale.uiFactor,
                fontScale = density.fontScale * scale.textFactor
            )
        }
    }
    CompositionLocalProvider(
        LocalTextStyle provides base.copy(fontFamily = MusicSans),
        LocalDensity provides scaledDensity
    ) {
        content()
    }
}

@Composable
private fun MusicOverlayDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    // Captured before the dialog opens: the dialog's own window does not inherit the
    // section's density, so the dialog has to apply it itself.
    val musicScale = LocalSectionScales.current[SectionScales.MUSIC]
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        MusicTextTheme(musicScale) {
            Box(Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}

@Composable
private fun MusicTopNavigation(
    selectedTab: MusicTab,
    onTabSelected: (MusicTab) -> Unit,
    playback: MusicPlayer.State,
    accountName: String?,
    accountAvatar: String?,
    partyRunning: Boolean,
    onOpenNowPlaying: () -> Unit,
    onStopAndClear: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenParty: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onOpenNuvioMenu: () -> Unit,
    initialFocus: FocusRequester
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MusicPalette.backgroundTop,
                        MusicPalette.backgroundTop.copy(alpha = 0.82f),
                        MusicPalette.background.copy(alpha = 0f)
                    )
                )
            )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .padding(horizontal = 24.dp)
        ) {
            MusicNavigationPill(
                selectedTab = selectedTab,
                onTabSelected = onTabSelected,
                partyRunning = partyRunning,
                onOpenParty = onOpenParty,
                onOpenIntegrations = onOpenIntegrations,
                onOpenNuvioMenu = onOpenNuvioMenu,
                initialFocus = initialFocus,
                // Nudge left so the right-hand controls and Now Playing pill fit without overlap.
                modifier = if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.align(Alignment.CenterStart).padding(end = 104.dp) else Modifier.align(Alignment.Center).offset(x = (-12).dp) // Fork: the tabs scroll beside the buttons on a phone
            )
            Column(
                modifier = Modifier.align(Alignment.CenterEnd),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    MusicAccountButton(
                        name = accountName,
                        avatar = accountAvatar,
                        onClick = onOpenAccount
                    )
                    MusicSettingsButton(onClick = onOpenSettings)
                }
                if (playback.song != null) {
                    NowPlayingChip(
                        playback = playback,
                        onClick = onOpenNowPlaying,
                        onLongClick = onStopAndClear
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicNavigationPill(
    selectedTab: MusicTab,
    onTabSelected: (MusicTab) -> Unit,
    partyRunning: Boolean,
    onOpenParty: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onOpenNuvioMenu: () -> Unit,
    initialFocus: FocusRequester,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(40.dp)
            .clip(shape)
            .background(MusicPalette.surface.copy(alpha = 0.96f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .then(if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.horizontalScroll(rememberScrollState()) else Modifier) // Fork
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_home),
            selected = selectedTab == MusicTab.HOME,
            modifier = if (selectedTab == MusicTab.HOME) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onLeftEdge = onOpenNuvioMenu,
            onClick = { onTabSelected(MusicTab.HOME) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_discover),
            selected = selectedTab == MusicTab.DISCOVER,
            modifier = if (selectedTab == MusicTab.DISCOVER) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onClick = { onTabSelected(MusicTab.DISCOVER) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_explore),
            selected = selectedTab == MusicTab.EXPLORE,
            modifier = if (selectedTab == MusicTab.EXPLORE) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onClick = { onTabSelected(MusicTab.EXPLORE) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_library),
            selected = selectedTab == MusicTab.LIBRARY,
            modifier = if (selectedTab == MusicTab.LIBRARY) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onClick = { onTabSelected(MusicTab.LIBRARY) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_local),
            selected = selectedTab == MusicTab.LOCAL,
            modifier = if (selectedTab == MusicTab.LOCAL) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onClick = { onTabSelected(MusicTab.LOCAL) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_tab_search),
            selected = selectedTab == MusicTab.SEARCH,
            modifier = if (selectedTab == MusicTab.SEARCH) {
                Modifier.focusRequester(initialFocus)
            } else {
                Modifier
            },
            onClick = { onTabSelected(MusicTab.SEARCH) }
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_sidebar_party),
            selected = false,
            live = partyRunning,
            onClick = onOpenParty
        )
        MusicTopNavItem(
            label = stringResource(R.string.music_sidebar_integrations),
            selected = false,
            onClick = onOpenIntegrations
        )
    }
}

@Composable
private fun MusicBrand(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.nuvio_one_icon),
            contentDescription = null,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = "Nuvio One Music",
            color = MusicPalette.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MusicTopNavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    onLeftEdge: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val leftEdgeModifier = if (onLeftEdge == null) {
        Modifier
    } else {
        Modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                onLeftEdge()
                true
            } else {
                false
            }
        }
    }
    Row(
        modifier
            .height(32.dp)
            .then(leftEdgeModifier)
            .clip(shape)
            .background(
                when {
                    selected -> Color.White
                    focused -> MusicPalette.surfaceFocused
                    else -> Color.Transparent
                }
            )
            .border(
                width = 2.dp,
                color = when {
                    focused && selected -> MusicPalette.accent
                    focused -> Color.White
                    else -> Color.Transparent
                },
                shape = shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (live) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MusicPalette.accentTeal)
            )
        }
        Text(
            text = label,
            color = when {
                selected -> MusicPalette.background
                focused -> MusicPalette.text
                else -> MusicPalette.textSecondary
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun NowPlayingChip(
    playback: MusicPlayer.State,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    var remoteOkPressed by remember { mutableStateOf(false) }
    var remoteLongClickFired by remember { mutableStateOf(false) }
    val longClickLabel = stringResource(R.string.music_stop_and_clear)
    Row(
        modifier
            .width(185.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(50))
            .background(if (focused) MusicPalette.surfaceFocused else MusicPalette.surface)
            .border(
                2.dp,
                if (focused) Color.White else MusicPalette.border,
                RoundedCornerShape(50)
            )
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) {
                    remoteOkPressed = false
                    remoteLongClickFired = false
                }
            }
            // Handle TV remotes that send repeated OK key-down events instead of pointer input.
            .onPreviewKeyEvent { event ->
                val isOk = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter || event.key == Key.NumPadEnter
                if (!isOk) return@onPreviewKeyEvent false
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            remoteOkPressed = true
                            remoteLongClickFired = false
                        } else if (remoteOkPressed && !remoteLongClickFired) {
                            remoteLongClickFired = true
                            onLongClick()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (remoteOkPressed && !remoteLongClickFired) onClick()
                        remoteOkPressed = false
                        remoteLongClickFired = false
                        true
                    }
                    else -> false
                }
            }
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick
            )
            .padding(start = 5.dp, end = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MusicArtwork(
            url = playback.song?.thumbnailUrl,
            modifier = Modifier.size(23.dp),
            cornerRadius = 12.dp,
            iconSize = 10.dp,
            artworkPx = 180
        )
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playback.song?.title.orEmpty(),
                color = MusicPalette.text,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = playback.song?.artist.orEmpty(),
                color = MusicPalette.textSecondary,
                fontSize = 7.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        MusicPlayingIndicator(
            playing = playback.isPlaying,
            modifier = Modifier.width(13.dp)
        )
    }
}

@Composable
private fun MusicSettingsButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (focused) MusicPalette.surfaceFocused else MusicPalette.surface)
            .border(
                2.dp,
                if (focused) MusicPalette.text else MusicPalette.border,
                CircleShape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Default.Settings,
            contentDescription = stringResource(R.string.music_settings_content_description),
            tint = if (focused) MusicPalette.text else MusicPalette.textSecondary,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun MusicAccountButton(name: String?, avatar: String?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (focused) MusicPalette.surfaceFocused else MusicPalette.surface)
            .border(
                2.dp,
                if (focused) MusicPalette.text else MusicPalette.border,
                CircleShape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (avatar != null) {
            AsyncImage(
                model = avatar,
                contentDescription = name ?: stringResource(R.string.music_p2_youtube_music_account),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        } else {
            Icon(
                Icons.Default.AccountCircle,
                contentDescription = if (name == null) stringResource(R.string.music_p2_sign_in_to_youtube_music) else name,
                tint = if (focused) MusicPalette.text else MusicPalette.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** The browse id prefixes YouTube Music uses, for cards that don't carry a type. */
private fun browseTypeOf(browseId: String): BrowseType = when {
    browseId.startsWith("MPREb") -> BrowseType.ALBUM
    browseId.startsWith("UC") -> BrowseType.ARTIST
    browseId.startsWith("VL") || browseId.startsWith("PL") ||
        browseId.startsWith("OLAK5uy_") -> BrowseType.PLAYLIST
    else -> BrowseType.OTHER
}
