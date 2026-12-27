package com.nuvio.tv.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.mobile.behindStatusBar
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.SynopsisDescription
import com.nuvio.tv.ui.components.SynopsisOverlay
import com.nuvio.tv.ui.util.spokenHeading
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/*
 * The pieces every page about one collection shares (an album, a playlist, an artist, Liked Songs, History): its
 * header, what is behind it, and its songs in columns.
 */

/** What the open page puts at the top of the screen: an artist's photo or the cover's colour behind it ([MusicPageBackdrop]), and an upright phone's Back in the top line. */
@Stable
internal class MusicPageArt {
    var photo by mutableStateOf<String?>(null)
    var tint by mutableStateOf<Color?>(null)
    /** Leaves the open page; null while none is open. */
    var back by mutableStateOf<(() -> Unit)?>(null)
    /** 1 at the page's top, 0 once its header has scrolled away. */
    var shown by mutableFloatStateOf(1f)
}

/** Puts this page's [photo] or [tint] behind it for as long as it is open, fading out as [list] scrolls, and [onBack] in a phone's top line. */
@Composable
internal fun MusicPageArt.Show(photo: String?, tint: Color?, list: LazyListState, onBack: () -> Unit) {
    val leave by rememberUpdatedState(onBack)
    LaunchedEffect(photo, tint) {
        this@Show.photo = photo
        this@Show.tint = tint
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val header = list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
            if (list.firstVisibleItemIndex > 0 || header == 0) 0f else 1f - list.firstVisibleItemScrollOffset / header.toFloat()
        }.collect { shown = it.coerceIn(0f, 1f) }
    }
    DisposableEffect(Unit) {
        val back = { leave() }
        this@Show.back = back
        onDispose {
            if (this@Show.back === back) this@Show.back = null
            this@Show.photo = null
            this@Show.tint = null
        }
    }
}

private val WASH_HEIGHT = 360.dp

/** How much of [tint] a page's top takes on: a near-white one (Liked Songs in the White theme) would wash its text out. */
private fun washOf(tint: Color): Float = if (tint.luminance() > 0.5f) 0.18f else 0.55f

/** The open page's [MusicPageArt], from the very top of the screen, behind the tabs. */
@Composable
internal fun MusicPageBackdrop(art: MusicPageArt) {
    val there by animateFloatAsState(if (art.photo != null || art.tint != null) 1f else 0f, tween(220))
    val page = MusicPalette.background
    val fading = Modifier.graphicsLayer { alpha = there * art.shown }
    if (art.photo != null) MusicPhotoBackdrop(art.photo, fading, whole = !rememberIsMobileView(), person = true)
    else Crossfade(art.tint, Modifier.fillMaxWidth().height(WASH_HEIGHT).behindStatusBar().then(fading), animationSpec = tween(300)) { tint ->
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(tint?.let { lerp(page, it, washOf(it)) } ?: page, page))
            )
        )
    }
}

/**
 * The top of a collection's page: its [cover] with a glow in its own colour, name, a line about it and its [actions].
 * Without a [cover] (an artist, whose photo is behind the page) the name stands alone, lower down.
 */
@Composable
internal fun MusicCollectionHeader(
    kind: String,
    title: String,
    line: String,
    description: String,
    glow: Color?,
    onBack: () -> Unit,
    backFocus: FocusRequester,
    modifier: Modifier = Modifier,
    cover: (@Composable (Dp) -> Unit)? = null,
    actions: @Composable () -> Unit
) {
    val upright = rememberIsMobileView()
    val art = if (rememberIsCompact()) 150.dp else 220.dp
    var reading by remember(title) { mutableStateOf(false) }
    if (reading) MusicNuvioSize { SynopsisOverlay(title, description, onDismiss = { reading = false }) }
    val picture: @Composable () -> Unit = {
        if (cover != null) Box(
            Modifier.size(art).drawBehind {
                if (glow != null) drawCircle(
                    Brush.radialGradient(listOf(glow.copy(alpha = washOf(glow)), Color.Transparent), radius = size.width * 0.85f),
                    radius = size.width * 0.85f
                )
            }
        ) { cover(art) }
    }
    val words: @Composable (Modifier) -> Unit = { width ->
        Column(width) {
            Text(
                text = kind.uppercase(),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                fontWeight = FontWeight.Bold,
                letterSpacing = MusicType.LabelSpacing
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = if (cover == null && !upright) MusicType.Hero else MusicType.Display,
                lineHeight = MusicType.HeadingLine,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
            if (line.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(text = line, color = MusicPalette.textSecondary, fontSize = MusicType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                MusicNuvioSize {
                    SynopsisDescription(description, onShowFullDescription = { reading = true }, maxLines = 2, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(18.dp))
            MusicActions(actions)
        }
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
        if (!upright) MusicBackButton(onBack, Modifier.focusRequester(backFocus)) // Upright it is in the top line ([MusicPageArt.back]).
        // An artist's name stands under the face, a fifth of the way down the page.
        Spacer(Modifier.height(if (cover == null) (LocalConfiguration.current.screenHeightDp * 0.2f).dp else 14.dp))
        if (upright || cover == null) Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            picture()
            words(Modifier.fillMaxWidth(if (upright) 1f else 0.52f))
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            picture()
            words(Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** A collection's cover: its own picture, or for a mixed one the covers of its first four albums. [icon] on [tint] stands in for a list the app makes (Liked Songs). */
@Composable
internal fun MusicCollectionCover(
    size: Dp,
    name: String,
    url: String?,
    modifier: Modifier = Modifier,
    mixed: List<Song> = emptyList(),
    icon: ImageVector? = null,
    tint: Color = MusicPalette.accent,
    onArtColor: ((Color) -> Unit)? = null
) {
    val corner = 16.dp
    val covers = remember(mixed) { mixed.mapNotNull { it.thumbnailUrl }.distinct().take(4) }
    when {
        icon != null -> Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(tint), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = musicInkOn(tint), modifier = Modifier.size(size * 0.4f))
        }
        covers.size == 4 -> Column(modifier.size(size).clip(RoundedCornerShape(corner))) {
            covers.chunked(2).forEachIndexed { line, pair ->
                Row(Modifier.weight(1f)) {
                    pair.forEachIndexed { column, cover ->
                        MusicArtwork(
                            url = cover, name = name, cornerRadius = 0.dp, artworkPx = 480,
                            onArtColor = onArtColor.takeIf { line == 0 && column == 0 },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                }
            }
        }
        else -> MusicArtwork(
            url = url ?: covers.firstOrNull(), name = name, cornerRadius = corner, iconSize = 54.dp, artworkPx = 1080,
            onArtColor = onArtColor, modifier = modifier.size(size)
        )
    }
}

/** Play and Shuffle, the first buttons of a collection's page. */
@Composable
internal fun MusicPlayButtons(playFocus: FocusRequester, modifier: Modifier = Modifier, onPlay: () -> Unit, onShuffle: () -> Unit) {
    MusicButton(
        icon = Icons.Default.PlayArrow,
        label = stringResource(R.string.music_action_play),
        modifier = Modifier.focusRequester(playFocus).then(modifier),
        onClick = onPlay
    )
    MusicRoundButton(Icons.Default.Shuffle, stringResource(R.string.music_p2_shuffle), named = true, modifier = modifier, onClick = onShuffle)
}

/** Downloads all of [songs] that aren't yet, with a ring for how far it is. Nothing when none can be. */
@Composable
internal fun MusicDownloadAllButton(songs: List<Song>, modifier: Modifier = Modifier) {
    val downloads by MusicDownloads.state.collectAsState()
    val wanted = remember(songs) { songs.filter { it.videoId.isNotBlank() && it.localUri.isNullOrBlank() } }
    if (wanted.isEmpty()) return
    val entries = wanted.map { downloads.entry(it.videoId) }
    val done = entries.count { it?.status == MusicDownloadStatus.COMPLETE }
    val all = done == wanted.size
    val active = wanted.any { downloads.starting.containsKey(it.videoId) } || entries.any {
        it?.status == MusicDownloadStatus.DOWNLOADING || it?.status == MusicDownloadStatus.QUEUED || it?.status == MusicDownloadStatus.PAUSED
    }
    val progress = entries.sumOf { entry ->
        when (entry?.status) {
            MusicDownloadStatus.COMPLETE -> 1.0
            MusicDownloadStatus.DOWNLOADING, MusicDownloadStatus.PAUSED -> entry.progress.toDouble()
            else -> 0.0
        }
    }.div(wanted.size).toFloat().coerceIn(0f, 1f)
    val shownProgress by animateFloatAsState(progress, tween(360))
    val percent = (progress * 100).roundToInt()
    MusicRoundButton(
        icon = if (all) Icons.Default.DownloadDone else Icons.Default.Download,
        label = when {
            all -> stringResource(R.string.music_p2_downloaded)
            active && percent > 0 -> stringResource(R.string.music_dl_downloading_pct, percent)
            active -> stringResource(R.string.music_p2_preparing)
            done > 0 -> stringResource(R.string.music_p2_download_rest)
            else -> stringResource(R.string.music_p2_download_all)
        },
        named = true,
        modifier = modifier,
        active = all,
        progress = if (active) shownProgress else null,
        onClick = { if (!all) MusicDownloads.downloadAll(wanted.filterIndexed { i, _ -> entries[i]?.status != MusicDownloadStatus.COMPLETE }) }
    )
}

/** The song a list marks as playing. */
internal data class PlayingSong(val videoId: String?, val running: Boolean)

/** Which song is playing, for a list's rows: unlike the player's own state it doesn't change with every second played. */
@Composable
internal fun rememberPlayingSong(): State<PlayingSong> {
    val songs = remember { MusicPlayer.state.map { PlayingSong(it.song?.videoId, it.isPlaying) }.distinctUntilChanged() }
    return songs.collectAsState(remember { MusicPlayer.state.value.let { PlayingSong(it.song?.videoId, it.isPlaying) } })
}

/** Which of a song list's columns there are, beside the song and its length. */
internal data class MusicTrackColumns(val artist: Boolean, val album: Boolean)

/** The columns [songs] fill, or null where there's no room for them (a phone) or nothing to put in them. */
@Composable
internal fun rememberTrackColumns(songs: List<Song>): MusicTrackColumns? {
    if (rememberIsCompact()) return null
    return remember(songs) {
        MusicTrackColumns(
            artist = songs.any { it.artist.isNotBlank() },
            album = songs.mapNotNullTo(HashSet()) { it.albumName?.takeIf(String::isNotBlank) }.size > 1
        ).takeIf { it.artist || it.album }
    }
}

/** The names over a song list's columns, in line with [MusicTrackRow]'s. */
@Composable
internal fun MusicTrackColumnNames(columns: MusicTrackColumns, modifier: Modifier = Modifier) {
    val name: @Composable (Int, Modifier) -> Unit = { label, width ->
        Text(
            text = stringResource(label), color = MusicPalette.textMuted, fontSize = MusicType.Small,
            fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = width
        )
    }
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.width(26.dp))
        Spacer(Modifier.width(44.dp))
        name(R.string.music_column_song, Modifier.weight(TRACK_TITLE_WEIGHT))
        if (columns.artist) name(R.string.music_p2_artist, Modifier.weight(1f))
        if (columns.album) name(R.string.music_p2_album, Modifier.weight(1f))
        Box(Modifier.width(TRACK_END_WIDTH), contentAlignment = Alignment.CenterEnd) { name(R.string.music_column_time, Modifier) }
    }
}

/** How much wider a song's name is than its artist and album. */
internal const val TRACK_TITLE_WEIGHT = 1.5f

/** Room for a song's marks and length at the end of its row. */
internal val TRACK_END_WIDTH = 110.dp
