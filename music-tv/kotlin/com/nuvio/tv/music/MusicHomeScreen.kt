/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicHomeScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.MoodGenre
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.radio.RadioLibrary
import com.nuvio.tv.radio.RadioMusicHomeRow
import com.nuvio.tv.music.spotifyweb.SpotifyPlaylist
import com.nuvio.tv.radio.prepareRadio
import com.nuvio.tv.ui.components.listTopFade
import kotlinx.coroutines.launch

@Composable
internal fun MusicHomeScreen(
    state: MusicHomeState,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onHeroDetails: (ShelfItem) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    hero: MusicHeroState = remember { MusicHeroState() },
    moods: List<MoodGenre> = emptyList(),
    onMoodClick: (MoodGenre) -> Unit = {},
    onShowAllMoods: () -> Unit = {},
    recentSongs: List<Song> = emptyList(),
    localPlaylists: List<StoredPlaylist> = emptyList(),
    accountPlaylists: List<MusicAccountPlaylist> = emptyList(),
    spotifyPlaylists: List<SpotifyPlaylist> = emptyList(),
    onOpenSpotifyPlaylist: (SpotifyPlaylist) -> Unit = {},
    geminiPicks: GeminiMusicPicks = GeminiMusicPicks(),
    geminiGenerating: Boolean = false,
    homeRows: MusicHomeRowConfig = MusicHomeRowConfig(),
    onPlayCurated: (List<Song>, Int) -> Unit = { _, _ -> },
    onOpenMix: (MusicCuratedMix) -> Unit = {},
    onOpenLocalPlaylist: (StoredPlaylist) -> Unit = {},
    onOpenAccountPlaylist: (MusicAccountPlaylist) -> Unit = {},
    /** How many songs are liked, on this TV and in the account. */
    likedCount: Int = 0,
    onOpenLiked: () -> Unit = {},
    likedFocus: FocusRequester = remember { FocusRequester() },
    onOpenPin: (MusicHomePin) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val hasPersonal = !state.curation.isEmpty || recentSongs.isNotEmpty() ||
        localPlaylists.isNotEmpty() || accountPlaylists.isNotEmpty() || spotifyPlaylists.isNotEmpty() || likedCount > 0 || !geminiPicks.isEmpty
    when {
        state.loading && state.shelves.isEmpty() && !hasPersonal ->
            MusicLoading(modifier.fillMaxSize())
        state.error != null && state.shelves.isEmpty() && !hasPersonal ->
            MusicErrorState(state.error, onRetry, modifier)
        state.shelves.isEmpty() && !hasPersonal -> MusicEmptyState(
            title = stringResource(R.string.music_p2_no_music_yet),
            message = stringResource(R.string.music_p2_the_music_service_didn_t),
            modifier = modifier,
            onRetry = onRetry
        )
        else -> MusicHomeFeed(
            state = state,
            onShelfItemClick = onShelfItemClick,
            onHeroDetails = onHeroDetails,
            onLoadMore = onLoadMore,
            hero = hero,
            moods = moods,
            onMoodClick = onMoodClick,
            onShowAllMoods = onShowAllMoods,
            recentSongs = recentSongs,
            localPlaylists = localPlaylists,
            accountPlaylists = accountPlaylists,
            spotifyPlaylists = spotifyPlaylists,
            onOpenSpotifyPlaylist = onOpenSpotifyPlaylist,
            geminiPicks = geminiPicks,
            geminiGenerating = geminiGenerating,
            homeRows = homeRows,
            onPlayCurated = onPlayCurated,
            onOpenMix = onOpenMix,
            onOpenLocalPlaylist = onOpenLocalPlaylist,
            onOpenAccountPlaylist = onOpenAccountPlaylist,
            likedCount = likedCount,
            onOpenLiked = onOpenLiked,
            likedFocus = likedFocus,
            onOpenPin = onOpenPin,
            modifier = modifier
        )
    }
}

/** Scrolled this far, the hero's picture has faded away. */
private const val HERO_LEAVES_AT_PX = 80

private val FEED_TOP = 6.dp
private val FEED_BOTTOM = 18.dp

/** The feed's lines of text, which aren't rows. */
private val LABEL_KEYS = setOf("gemini-building", "curated-building", "yt-header")

@Composable
private fun MusicHomeFeed(
    state: MusicHomeState,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onHeroDetails: (ShelfItem) -> Unit,
    onLoadMore: () -> Unit,
    hero: MusicHeroState,
    moods: List<MoodGenre>,
    onMoodClick: (MoodGenre) -> Unit,
    onShowAllMoods: () -> Unit,
    recentSongs: List<Song>,
    localPlaylists: List<StoredPlaylist>,
    accountPlaylists: List<MusicAccountPlaylist>,
    spotifyPlaylists: List<SpotifyPlaylist>,
    onOpenSpotifyPlaylist: (SpotifyPlaylist) -> Unit,
    geminiPicks: GeminiMusicPicks,
    geminiGenerating: Boolean,
    homeRows: MusicHomeRowConfig,
    onPlayCurated: (List<Song>, Int) -> Unit,
    onOpenMix: (MusicCuratedMix) -> Unit,
    onOpenLocalPlaylist: (StoredPlaylist) -> Unit,
    onOpenAccountPlaylist: (MusicAccountPlaylist) -> Unit,
    likedCount: Int,
    onOpenLiked: () -> Unit,
    likedFocus: FocusRequester,
    onOpenPin: (MusicHomePin) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.shelves.size) {
        if (nearEnd) onLoadMore()
    }

    val heroPicks = remember(state.shelves) { musicHeroPicks(state.shelves) }
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < HERO_LEAVES_AT_PX } }
    LaunchedEffect(atTop) { hero.inView = atTop }
    DisposableEffect(hero) { onDispose { hero.pick = null } }
    val curatedIds = remember(state.curation) {
        buildSet {
            addAll(state.curation.quickPicks.map { it.videoId })
            state.curation.dailyMixes.forEach { addAll(it.tracks.map { track -> track.videoId }) }
            addAll(state.curation.onRepeat.map { it.videoId })
            state.curation.because.forEach { addAll(it.tracks.map { track -> track.videoId }) }
            addAll(state.curation.forgotten.map { it.videoId })
        }
    }
    val context = LocalContext.current
    remember(context) { MusicHomePins.init(context); prepareRadio(context) }
    val pins by MusicHomePins.pins.collectAsState()
    val stationFavorites by RadioLibrary.favorites.collectAsState()
    val stationRecents by RadioLibrary.recents.collectAsState()
    val hasStations = stationFavorites.isNotEmpty() || stationRecents.isNotEmpty()
    val hasPlaylists = likedCount > 0 || localPlaylists.isNotEmpty() || accountPlaylists.isNotEmpty() || spotifyPlaylists.isNotEmpty()
    val jumpBackSongs = recentSongs.filterNot { it.videoId in curatedIds }

    // The feed fills in over a few moments: Jump back in can arrive before the hero, Quick picks and the daily
    // mixes. The list keeps its place on whatever was first, so it opened scrolled down past them. Until you press
    // a key in the feed, go back to the top whenever something new lands above.
    var feedUsed by remember { mutableStateOf(false) }
    val rows = homeRows.visibleRows()
    val topSections = listOf(heroPicks.isNotEmpty()) + rows.map { row ->
        when (row) {
            MusicHomeRow.PINS -> pins.isNotEmpty()
            MusicHomeRow.QUICK_PICKS -> state.curation.quickPicks.isNotEmpty()
            MusicHomeRow.DAILY_MIXES -> state.curation.dailyMixes.isNotEmpty()
            MusicHomeRow.JUMP_BACK -> jumpBackSongs.isNotEmpty()
            MusicHomeRow.PLAYLISTS -> hasPlaylists
            else -> false
        }
    }
    LaunchedEffect(topSections) {
        if (!feedUsed && listState.firstVisibleItemIndex + listState.firstVisibleItemScrollOffset > 0) listState.scrollToItem(0)
    }

    // The hero takes what the first row leaves of the screen, so that row is all that shows under it, as on Nuvio's Home.
    val scope = rememberCoroutineScope()
    val cover = rememberMusicCoverSize()
    val density = LocalDensity.current
    var firstRowPx by remember { mutableIntStateOf(with(density) { (cover + 104.dp).roundToPx() }) }
    LaunchedEffect(listState) {
        snapshotFlow {
            val shown = listState.layoutInfo.visibleItemsInfo
            val top = shown.firstOrNull { it.key == "hero" } ?: return@snapshotFlow null
            shown.firstOrNull { it.index > 0 && it.key !in LABEL_KEYS }?.let { it.offset + it.size - top.offset - top.size }
        }.collect { if (it != null) firstRowPx = it }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val heroPx = with(density) { maxOf(constraints.maxHeight - firstRowPx - FEED_TOP.roundToPx() - FEED_BOTTOM.roundToPx(), HERO_MIN_HEIGHT.roundToPx()) }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().listTopFade(listState).onPreviewKeyEvent { feedUsed = true; false },
            contentPadding = PaddingValues(top = FEED_TOP, bottom = FEED_BOTTOM),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (heroPicks.isNotEmpty()) {
                item(key = "hero") {
                    MusicHero(
                        picks = heroPicks,
                        state = hero,
                        heightPx = heroPx,
                        onFocused = { scope.launch { listState.animateScrollToItem(0) } },
                        // A card that carries a playlist/mix id opens as that full queue;
                        // [onShelfItemClick] also plays a plain track card directly.
                        onPlay = { onShelfItemClick(it.shelf, it.index) },
                        onDetails = { onHeroDetails(it.item) }
                    )
                }
            }
            val curation = state.curation
            rows.forEach { row ->
                when (row) {
                    MusicHomeRow.PINS -> if (pins.isNotEmpty()) {
                        item(key = "your-music") { MusicPinsRow(pins, onOpenPin) }
                    }
                    MusicHomeRow.RADIO -> if (hasStations) {
                        item(key = "radio-stations") { RadioMusicHomeRow(onPlayed = {}) }
                    }
                    MusicHomeRow.MOODS -> if (moods.isNotEmpty()) {
                        item(key = "moods") { MusicMoodRow(moods, onMoodClick, onShowAllMoods) }
                    }
                    MusicHomeRow.QUICK_PICKS -> if (curation.quickPicks.isNotEmpty()) {
                        item(key = "curated-quick") {
                            MusicTallCardRow(
                                title = stringResource(R.string.music_home_quick_picks),
                                subtitle = stringResource(R.string.music_home_quick_picks_sub),
                                items = curation.quickPicks.map { it.toCuratedShelfItem() },
                                onClick = { onPlayCurated(curation.quickPicks, it) }
                            )
                        }
                    }
                    MusicHomeRow.DAILY_MIXES -> if (curation.dailyMixes.isNotEmpty()) {
                        item(key = "curated-mixes") {
                            MusicCuratedMixesRow(
                                title = stringResource(R.string.music_home_daily_mixes),
                                subtitle = stringResource(R.string.music_home_daily_mixes_sub),
                                mixes = curation.dailyMixes, onOpen = onOpenMix
                            )
                        }
                    }
                    MusicHomeRow.JUMP_BACK -> if (jumpBackSongs.isNotEmpty()) {
                        item(key = "curated-recents") {
                            MusicCompactGrid(
                                title = stringResource(R.string.music_home_jump_back),
                                subtitle = null,
                                items = jumpBackSongs.map { it.toCuratedShelfItem() },
                                onClick = { onPlayCurated(jumpBackSongs, it) }
                            )
                        }
                    }
                    MusicHomeRow.ON_REPEAT -> if (curation.onRepeat.isNotEmpty()) {
                        item(key = "curated-repeat") {
                            MusicCuratedSongsRow(
                                title = stringResource(R.string.music_home_on_repeat),
                                subtitle = stringResource(R.string.music_home_on_repeat_sub),
                                songs = curation.onRepeat,
                                onPlay = onPlayCurated
                            )
                        }
                    }
                    MusicHomeRow.BECAUSE -> curation.because.forEachIndexed { index, feed ->
                        item(key = "curated-because-$index") {
                            MusicCuratedSongsRow(
                                title = knownText(feed.title),
                                songs = feed.tracks,
                                onPlay = onPlayCurated
                            )
                        }
                    }
                    MusicHomeRow.FORGOTTEN -> if (curation.forgotten.isNotEmpty()) {
                        item(key = "curated-forgotten") {
                            MusicCuratedSongsRow(
                                title = stringResource(R.string.music_home_forgotten),
                                subtitle = stringResource(R.string.music_home_forgotten_sub),
                                songs = curation.forgotten,
                                onPlay = onPlayCurated
                            )
                        }
                    }
                    MusicHomeRow.GEMINI_TRACKS -> if (geminiPicks.tracks.isNotEmpty()) {
                        item(key = "gemini-tracks") {
                            MusicCuratedSongsRow(
                                title = stringResource(R.string.music_gemini_picks_title),
                                subtitle = stringResource(R.string.music_gemini_picks_subtitle),
                                songs = geminiPicks.tracks,
                                onPlay = onPlayCurated
                            )
                        }
                    }
                    MusicHomeRow.GEMINI_ALBUMS -> if (geminiPicks.albums.isNotEmpty()) {
                        item(key = "gemini-albums") {
                            MusicCuratedMixesRow(
                                title = stringResource(R.string.music_gemini_albums_title), subtitle = null,
                                mixes = geminiPicks.albums, onOpen = onOpenMix
                            )
                        }
                    }
                    MusicHomeRow.PLAYLISTS -> if (hasPlaylists) {
                        item(key = "curated-playlists") {
                            MusicPlaylistsRow(likedCount, onOpenLiked, likedFocus, localPlaylists, onOpenLocalPlaylist, accountPlaylists, onOpenAccountPlaylist, spotifyPlaylists, onOpenSpotifyPlaylist)
                        }
                    }
                }
            }
            if (geminiGenerating) {
                item(key = "gemini-building") {
                    Text(
                        text = stringResource(R.string.music_gemini_generating),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Tiny,
                        modifier = Modifier.padding(horizontal = 26.dp)
                    )
                }
            }
            if (state.curationLoading) {
                item(key = "curated-building") {
                    Text(
                        text = stringResource(R.string.music_home_building),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Tiny,
                        modifier = Modifier.padding(horizontal = 26.dp)
                    )
                }
            }
            if (state.shelves.isNotEmpty()) {
                item(key = "yt-header") {
                    Text(
                        text = stringResource(R.string.music_home_from_youtube),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = MusicType.LabelSpacing,
                        modifier = Modifier.padding(horizontal = 26.dp, vertical = 2.dp)
                    )
                }
            }
            itemsIndexed(
                items = state.shelves,
                key = { index, shelf -> "${shelf.title}#$index" }
            ) { _, shelf ->
                MusicLayoutShelf(shelf) { index -> onShelfItemClick(shelf, index) }
            }
            if (state.loadingMore) {
                item(key = "loading-more") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = MusicPalette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Your Music: what you pinned, newest first. OK plays a song or station and opens anything with a page; hold OK opens its menu. */
@Composable
private fun MusicPinsRow(pins: List<MusicHomePin>, onOpenPin: (MusicHomePin) -> Unit) {
    val context = LocalContext.current
    MusicShelfRow(
        shelf = HomeShelf(
            title = stringResource(R.string.home_rows_music_pins_title),
            items = pins.map { ShelfItem(title = it.title, subtitle = it.subtitle, thumbnailUrl = it.imageUrl, videoId = it.key, browseId = null) }
        ),
        onItemClick = { _, index -> pins.getOrNull(index)?.let { if (it.hasPage) onOpenPin(it) else MusicHomePins.play(context, it) } },
        onItemHold = { _, index ->
            pins.getOrNull(index)?.let { pin -> MusicItemMenu.openPin(pin, fromHome = false) { MusicHomePins.play(context, pin) } }
        }
    )
}

@Composable
internal fun MusicCuratedSongsRow(
    title: String,
    subtitle: String? = null,
    songs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit
) {
    if (songs.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = title, subtitle = subtitle)
        Spacer(Modifier.height(10.dp))
        MusicCardRow(resetKey = songs, square = songs.any { !it.isVideo }) { first ->
            itemsIndexed(songs) { index, song ->
                MusicCard(
                    modifier = if (index == 0) first else Modifier,
                    item = song.toCuratedShelfItem(),
                    onClick = { onPlay(songs, index) }
                )
            }
        }
    }
}

@Composable
private fun MusicCuratedMixesRow(
    title: String,
    subtitle: String?,
    mixes: List<MusicCuratedMix>,
    onOpen: (MusicCuratedMix) -> Unit
) {
    if (mixes.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = title, subtitle = subtitle)
        Spacer(Modifier.height(10.dp))
        MusicCardRow(resetKey = mixes) { first ->
            itemsIndexed(mixes, key = { _, mix -> mix.id }) { cardIndex, mix ->
                val cover = mix.tracks.firstOrNull()
                MusicCard(
                    modifier = if (cardIndex == 0) first else Modifier,
                    item = ShelfItem(
                        title = knownText(mix.name),
                        subtitle = mix.artists.joinToString(" · "),
                        thumbnailUrl = cover?.thumbnailUrl,
                        videoId = cover?.videoId,
                        browseId = mix.id,
                        isVideo = false
                    ),
                    onClick = { onOpen(mix) }
                )
            }
        }
    }
}

/** Your Playlists: Liked Songs in the look of its own page, then the playlists on this TV, the account's and Spotify's. */
@Composable
internal fun MusicPlaylistsRow(
    likedCount: Int,
    onOpenLiked: () -> Unit,
    likedFocus: FocusRequester,
    playlists: List<StoredPlaylist>,
    onOpen: (StoredPlaylist) -> Unit,
    accountPlaylists: List<MusicAccountPlaylist>,
    onOpenAccount: (MusicAccountPlaylist) -> Unit,
    spotifyPlaylists: List<SpotifyPlaylist>,
    onOpenSpotify: (SpotifyPlaylist) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = stringResource(R.string.music_home_your_playlists))
        Spacer(Modifier.height(10.dp))
        MusicCardRow { first ->
            item(key = "liked") {
                val name = stringResource(R.string.music_p2_liked_songs)
                MusicCard(
                    modifier = first.focusRequester(likedFocus),
                    item = ShelfItem(name, pluralStringResource(R.plurals.music_song_count, likedCount, likedCount), null, videoId = null, browseId = null),
                    picture = { size -> MusicCollectionCover(size, name, url = null, icon = Icons.Default.Favorite) },
                    onHold = onOpenLiked,
                    onClick = onOpenLiked
                )
            }
            items(playlists, key = { "tv:${it.id}" }) { playlist ->
                MusicCard(
                    item = ShelfItem(
                        title = playlist.name,
                        subtitle = pluralStringResource(R.plurals.music_song_count, playlist.songs.size, playlist.songs.size),
                        thumbnailUrl = playlist.songs.firstOrNull()?.thumbnailUrl,
                        videoId = null,
                        browseId = playlist.id
                    ),
                    onClick = { onOpen(playlist) }
                )
            }
            items(accountPlaylists, key = { "account:${it.id}" }) { playlist ->
                MusicCard(
                    item = ShelfItem(
                        title = playlist.title,
                        subtitle = playlist.count?.let { pluralStringResource(R.plurals.music_song_count, it, it) } ?: stringResource(R.string.music_screen_playlist),
                        thumbnailUrl = playlist.thumbnailUrl,
                        videoId = null,
                        browseId = "account:playlist:${playlist.id}"
                    ),
                    onClick = { onOpenAccount(playlist) }
                )
            }
            items(spotifyPlaylists, key = { "spotify:${it.id}" }) { playlist ->
                MusicCard(
                    item = ShelfItem(playlist.name, playlist.line, playlist.imageUrl, videoId = null, browseId = SPOTIFY_PAGE_PREFIX + playlist.id),
                    onClick = { onOpenSpotify(playlist) }
                )
            }
        }
    }
}

private fun Song.toCuratedShelfItem(): ShelfItem = ShelfItem(
    title = title,
    subtitle = artist,
    thumbnailUrl = thumbnailUrl,
    videoId = videoId,
    browseId = null,
    isVideo = isVideo
)
