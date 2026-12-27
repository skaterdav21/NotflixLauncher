package com.nuvio.tv.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.mobile.MobileSheet
import com.nuvio.tv.mobile.MobileSheetRow
import com.nuvio.tv.ui.components.LocalGlassButtons
import com.nuvio.tv.ui.components.MenuButton
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/** Shorter than this (a split screen), the page scrolls and the artwork has a size of its own. */
private val SHORT = 520.dp
private val SHORT_ART = 200.dp

/** On a tablet held upright the player stays this narrow, in the middle. */
private val WIDEST = 620.dp

/**
 * Now Playing on an upright phone (John, Dec 25, after Eclipse's): the artwork large in the middle, then the song, the line
 * being sung, and the player's buttons at the bottom, in reach of a thumb. Lyrics, Up Next and Info take the artwork's place.
 */
@Composable
internal fun NowPlayingUpright(
    state: MusicPlayerStore.State,
    lyrics: MusicLyricsViewModel.State,
    panels: NowPlayingPanels,
    station: Song?,
    album: String?,
    liked: Boolean,
    download: SongDownload?,
    playFocus: FocusRequester,
    onArt: ((Color) -> Unit)?,
    onLike: () -> Unit,
    onClose: () -> Unit,
    onOpenVideo: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    /** The More button and its place on the screen, which quick settings close round. */
    onSettingsAt: (@Composable () -> Unit, Rect) -> Unit,
    onOpenArtist: (() -> Unit)?,
    onOpenAlbum: (() -> Unit)?,
    info: @Composable () -> Unit,
) {
    val song = state.song
    // A station has no lyrics and nothing after it.
    val shown = panels.inPlaceOfArt?.takeIf { station == null || it == NowPlayingTab.INFO }
    fun toggle(tab: NowPlayingTab) { panels.inPlaceOfArt = if (shown == tab) null else tab }
    var more by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val short = maxHeight < SHORT
        Column(Modifier.widthIn(max = WIDEST).fillMaxSize().then(if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 26.dp)) {
            TopLine(
                state, album.takeIf { station == null }, onOpenAlbum,
                onClose = { if (panels.lyricsExpanded) panels.lyricsExpanded = false else onClose() },
                onMore = { more = true }, onMoreAt = onSettingsAt
            )
            val middle = if (short) Modifier.fillMaxWidth().height(SHORT_ART) else Modifier.fillMaxWidth().weight(1f)
            if (panels.lyricsExpanded) LyricsPanel(lyrics, state.positionMs, LyricsSize.FULL, middle.padding(bottom = 16.dp))
            else {
                BoxWithConstraints(middle, contentAlignment = Alignment.Center) {
                    when (shown) {
                        NowPlayingTab.LYRICS -> LyricsPanel(lyrics, state.positionMs, LyricsSize.SIDE, Modifier.fillMaxSize())
                        NowPlayingTab.QUEUE -> QueuePanel(state, playFocus)
                        NowPlayingTab.INFO -> info()
                        null -> MusicArtwork(
                            url = song?.thumbnailUrl, name = song?.title, modifier = Modifier.size(minOf(maxWidth, maxHeight)),
                            cornerRadius = NuvioTheme.radii.xl, iconSize = 72.dp, artworkPx = 1200, onArtColor = onArt
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                SongLine(state, liked, onLike, onOpenArtist)
                Spacer(Modifier.height(4.dp))
                if (state.error != null) Text(knownText(state.error), color = MusicPalette.error, fontSize = MusicType.Small, lineHeight = MusicType.HeadingLine, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                else if (station == null) SungNow(lyrics.takeIf { shown != NowPlayingTab.LYRICS }, state.positionMs) { toggle(NowPlayingTab.LYRICS) }
                Spacer(Modifier.height(4.dp))
                NowPlayingProgress(state, live = station != null)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (station == null) ShuffleButton(state, quiet = true) else Spacer(Modifier.size(NuvioTheme.spacing.xxxl))
                    MusicPlayerButton(Icons.Default.SkipPrevious, stringResource(R.string.music_p2_previous), onClick = { MusicPlayer.previous() })
                    MusicPlayerButton(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(if (state.isPlaying) R.string.music_p2_pause else R.string.music_action_play),
                        onClick = { MusicPlayer.toggle() }, focusRequester = playFocus, main = true
                    )
                    MusicPlayerButton(Icons.Default.SkipNext, stringResource(R.string.music_p2_next), onClick = { MusicPlayer.next() })
                    if (station == null) RepeatButton(state, quiet = true) else Spacer(Modifier.size(NuvioTheme.spacing.xxxl))
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    if (station == null) MusicPlayerButton(Icons.Default.FormatQuote, stringResource(R.string.music_p2_lyrics), { toggle(NowPlayingTab.LYRICS) }, active = shown == NowPlayingTab.LYRICS, quiet = true)
                    MenuButton({ if (song != null) panels.showPlaylistPicker = true }) { place, open ->
                        Box(place) { MusicPlayerButton(Icons.Default.PlaylistAdd, stringResource(R.string.music_p2_add_to_playlist), open, quiet = true) }
                    }
                    onOpenVideo?.let { MusicPlayerButton(Icons.Outlined.Videocam, stringResource(R.string.music_p2_music_video), it, quiet = true) }
                    if (station != null) MusicPlayerButton(Icons.Outlined.Info, stringResource(R.string.music_p2_info), { toggle(NowPlayingTab.INFO) }, active = shown == NowPlayingTab.INFO, quiet = true)
                    else MusicPlayerButton(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.music_p2_up_next), { toggle(NowPlayingTab.QUEUE) }, active = shown == NowPlayingTab.QUEUE, quiet = true)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (more) MusicNuvioSize {
        MobileSheet(onDismiss = { more = false }) { close ->
            onOpenArtist?.let { SheetRow(Icons.Default.Person, stringResource(R.string.music_p2_open_artist)) { close(it) } }
            onOpenAlbum?.let { SheetRow(Icons.Default.Album, stringResource(R.string.music_p2_open_album)) { close(it) } }
            download?.let { SheetRow(it.icon, it.label, it.active) { close(it.onClick) } }
            // These stay open: a pin shows that it is on, and Collections opens over it.
            song?.let { MusicNowPlayingPins(it) { icon, label, on, onClick -> SheetRow(icon, label, on, onClick) } }
            if (song != null && song.localUri == null && station == null) SheetRow(Icons.Outlined.Radio, stringResource(R.string.music_p2_radio)) { close { MusicPlayer.startRadio(song) } }
            if (station == null) {
                SheetRow(Icons.Default.Fullscreen, stringResource(R.string.music_p2_canvas_lyrics)) { close { panels.lyricsExpanded = true } }
                SheetRow(Icons.Outlined.Info, stringResource(R.string.music_p2_info)) { close { panels.lyricsExpanded = false; panels.inPlaceOfArt = NowPlayingTab.INFO } }
            }
            SheetRow(Icons.Default.Settings, stringResource(R.string.music_settings_screen_title)) { close(onOpenSettings) }
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, on: Boolean = false, onClick: () -> Unit) = MobileSheetRow(label, on, onClick = onClick) {
    Icon(icon, contentDescription = null, tint = if (on) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextPrimary, modifier = Modifier.size(NuvioTheme.spacing.xl))
}

/** Close, where the song comes from with its album under it, and More. */
@Composable
private fun TopLine(
    state: MusicPlayerStore.State, album: String?, onOpenAlbum: (() -> Unit)?,
    onClose: () -> Unit, onMore: () -> Unit, onMoreAt: (@Composable () -> Unit, Rect) -> Unit
) = Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    CompositionLocalProvider(LocalGlassButtons provides true) {
        MusicRoundButton(Icons.Default.KeyboardArrowDown, stringResource(R.string.music_p2_close), onClose)
    }
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            playingFrom(state), color = MusicLook.OnImage.copy(alpha = 0.62f), fontSize = MusicType.Tiny, letterSpacing = MusicType.LabelSpacing,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (!album.isNullOrBlank()) Text(
            album, color = MusicLook.OnImage, fontSize = MusicType.Body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = if (onOpenAlbum == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.music_p2_open_album), onClick = onOpenAlbum).padding(vertical = 7.dp)
        )
    }
    val button: @Composable () -> Unit = {
        CompositionLocalProvider(LocalGlassButtons provides true) { MusicRoundButton(Icons.Default.MoreVert, stringResource(R.string.mobile_more), onMore) }
    }
    Box(Modifier.onGloballyPositioned { onMoreAt(button, Rect(it.positionOnScreen(), it.size.toSize())) }) { button() }
}

/** The song's name over its artist, with Like at the end. */
@Composable
private fun SongLine(state: MusicPlayerStore.State, liked: Boolean, onLike: () -> Unit, onOpenArtist: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                state.song?.title ?: stringResource(R.string.music_p2_nothing_playing), color = MusicPalette.text, fontSize = MusicType.Headline,
                lineHeight = MusicType.HeadingLine, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.spokenHeading()
            )
            NowPlayingLink(
                state.song?.artist.orEmpty(), stringResource(R.string.music_p2_open_artist),
                if (onOpenArtist != null) Modifier.offset(x = -LINK_ROOM) else Modifier.padding(vertical = LINK_ROOM), onOpenArtist, room = 8.dp
            )
        }
        MusicPlayerButton(
            if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, stringResource(if (liked) R.string.music_p2_liked else R.string.music_p2_like),
            onLike, active = liked
        )
    }

/** The line of the lyrics being sung, on one row; a tap opens them all. Its room stays when there is none, so nothing jumps. */
@Composable
private fun SungNow(lyrics: MusicLyricsViewModel.State?, positionMs: Long, onClick: () -> Unit) {
    val lines = (lyrics as? MusicLyricsViewModel.State.Ready)?.lyrics?.takeIf { it.hasTiming }?.lines
    val line = remember(lines) { lines?.let(::readLines) }?.getOrNull(lyricInFocus(lines.orEmpty(), positionMs))
    Box(
        Modifier.fillMaxWidth().height(32.dp).then(if (line == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.music_p2_lyrics), onClick = onClick)),
        contentAlignment = Alignment.CenterStart
    ) {
        if (line != null) Text(line.text, color = MusicLook.OnImage.copy(alpha = 0.9f), fontSize = MusicType.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What is playing, along the bottom of Music's pages on an upright phone. A tap opens Now Playing; holding it stops the music and clears the queue. */
@Composable
internal fun MusicMiniPlayer(playback: MusicPlayerStore.State, onOpen: () -> Unit, onStopAndClear: () -> Unit) {
    val song = playback.song ?: return
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().musicPanel()
            .combinedClickable(role = Role.Button, onClickLabel = stringResource(R.string.music_p2_open), onLongClick = onStopAndClear, onClick = onOpen)
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically
    ) {
        MusicArtwork(url = song.thumbnailUrl, name = song.title, modifier = Modifier.size(46.dp), cornerRadius = 8.dp, iconSize = 18.dp, artworkPx = 180)
        Column(Modifier.weight(1f)) {
            Text(song.title, color = MusicPalette.text, fontSize = MusicType.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = MusicPalette.textSecondary, fontSize = MusicType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MusicPlayerButton(
            if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            stringResource(if (playback.isPlaying) R.string.music_p2_pause else R.string.music_action_play), onClick = { MusicPlayer.toggle() }
        )
    }
}
