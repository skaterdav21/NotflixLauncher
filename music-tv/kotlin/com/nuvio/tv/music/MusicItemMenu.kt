package com.nuvio.tv.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiMenu
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.radio.RadioStationMenu
import com.nuvio.tv.youtube.NuTubeSheetRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hold OK on a song, station, album, artist or playlist outside Music's own pages (Home's rows, the radio lists): the
 * same menu those have in Music. [MusicItemMenuHost] draws it once for the whole app.
 */
internal object MusicItemMenu {
    internal sealed interface Target {
        class ForSong(val song: Song, val play: () -> Unit) : Target
        class ForStation(val station: RadioStation, val play: () -> Unit) : Target
        class ForPin(val pin: MusicHomePin, val play: () -> Unit) : Target
    }

    internal val target = MutableStateFlow<Target?>(null)
    /** Opened on Home, so the menu also offers the page the thing is on. */
    internal var fromHome = false
        private set

    fun openSong(song: Song, fromHome: Boolean, play: () -> Unit) = show(Target.ForSong(song, play), fromHome)

    fun openStation(station: RadioStation, fromHome: Boolean = false, play: () -> Unit) = show(Target.ForStation(station, play), fromHome)

    fun openPin(pin: MusicHomePin, fromHome: Boolean, play: () -> Unit) {
        val station = pin.station
        val song = pin.song?.toSong()
        when {
            station != null -> openStation(station, fromHome, play)
            song != null -> openSong(song, fromHome, play)
            else -> show(Target.ForPin(pin, play), fromHome)
        }
    }

    private fun show(menu: Target, home: Boolean) {
        fromHome = home
        target.value = menu
    }

    fun close() { target.value = null }

    /** Open in Music on a Home song: [play]s its row from there unless it's already playing, and opens Music's Now Playing. */
    internal fun openInMusic(song: Song, play: () -> Unit) {
        if (InAppMusic.state.value.song?.videoId != song.videoId) play()
        NowPlaying.openMusic()
        scope.launch {
            // Music may still have to open before it plays: Now Playing has nothing to show until then.
            withTimeoutOrNull(PLAY_WAIT_MS) { InAppMusic.state.first { it.song?.videoId == song.videoId } } ?: return@launch
            MusicLaunch.openNowPlaying()
        }
    }

    private const val PLAY_WAIT_MS = 10_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

/** Draws [MusicItemMenu] when it's open; put once at the app's root. */
@Composable
internal fun MusicItemMenuHost() {
    val current = MusicItemMenu.target.collectAsState().value ?: return
    val context = LocalContext.current
    // The menus read Music's library and downloads: open it first (it is closed until it's used).
    LaunchedEffect(current) {
        runCatching {
            InAppMusic.open(context).apply { musicLibrary.init(context); musicDownloads.init(context) }
        }.onFailure { MusicItemMenu.close() }
    }
    if (MusicRuntime.open.collectAsState().value == null) return
    val fromHome = MusicItemMenu.fromHome
    val openMusic: (() -> Unit)? = if (fromHome) ({ NowPlaying.openMusic() }) else null
    when (current) {
        is MusicItemMenu.Target.ForSong -> MusicSongMenu(current.song, current.play, MusicItemMenu::close, onOpenMusic = if (fromHome) ({ MusicItemMenu.openInMusic(current.song, current.play) }) else null)
        is MusicItemMenu.Target.ForStation -> RadioStationMenu(current.station, current.play, MusicItemMenu::close, fromHome)
        is MusicItemMenu.Target.ForPin -> MusicCollectionMenu(
            title = current.pin.title,
            subtitle = current.pin.subtitle.ifBlank { null },
            onOpen = openMusic,
            onPlay = { current.play() },
            loadSongs = null,
            onClose = MusicItemMenu::close,
            pin = current.pin
        )
    }
}

/** Pin to Your Music, or take it off, in any of the menus. */
@Composable
internal fun MusicPinRow(pin: MusicHomePin, onClose: () -> Unit) {
    val context = LocalContext.current
    remember(context) { MusicHomePins.init(context) }
    val pinned = MusicHomePins.pins.collectAsState().value.any { it.key == pin.key }
    NuTubeSheetRow(
        stringResource(if (pinned) R.string.music_menu_unpin else R.string.music_pin_to_home),
        onClick = { onClose(); MusicHomePins.toggle(context, pin) }
    )
}

/** Your playlists (and a new one) to add something to; [onPick] gets the playlist's id. */
@Composable
internal fun MusicPlaylistPicker(onPick: (String) -> Unit, onClose: () -> Unit) {
    val playlists by MusicLibrary.playlists.collectAsState()
    MuiMenu(
        title = stringResource(R.string.music_p2_add_to_playlist),
        items = listOf(MuiItem(stringResource(R.string.music_action_new_playlist)) { onPick(MusicLibrary.createPlaylist().id) }) +
            playlists.map { playlist -> MuiItem(playlist.name) { onPick(playlist.id) } },
        onClose = onClose
    )
}
