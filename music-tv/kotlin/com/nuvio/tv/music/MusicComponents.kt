/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicComponents.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import com.nuvio.tv.ui.components.knownToMenu
import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.NuvioSectionHeading
import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.tv.ui.components.NuvioMessage
import com.nuvio.tv.ui.components.nuvioFieldLook
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.muiBackRow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileHold
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.livetv.ui.spokenPlaying
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.textBoxKeys
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlin.math.max
import kotlinx.coroutines.launch

/**
 * A row of cards that scrolls like the rows on Home: the highlighted card stays at the left edge and the row slides
 * under it, and coming into the row from above or below lands on the card you were last on (the first time: the first
 * card), never on whichever card happens to be under the highlight. Give the first card [first] as its modifier.
 * Don't give a refreshed list's cards their song as key: the highlighted card would go with its song, and the highlight
 * with it to the top of the page.
 */
@Composable
internal fun MusicCardRow(
    /** Changes when the row's cards are replaced (a refreshed list): the row goes back to its start unless you're in it. */
    resetKey: Any? = null,
    /** A row with only wide video pictures doesn't need the height of a square cover (see [LocalMusicEvenRow]). */
    square: Boolean = true,
    content: androidx.compose.foundation.lazy.LazyListScope.(first: Modifier) -> Unit,
) {
    val first = remember { FocusRequester() }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    var focused by remember { mutableStateOf(false) }
    // Set once you press a key in the row. Until then a highlight the page put here by itself while loading
    // doesn't leave the row scrolled along when it moves on.
    var used by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(resetKey) {
        if (!focused && rowState.firstVisibleItemIndex + rowState.firstVisibleItemScrollOffset > 0) rowState.scrollToItem(0)
    }
    com.nuvio.tv.livetv.mui.MuiRowScroll(27.dp) {
      androidx.compose.runtime.CompositionLocalProvider(LocalMusicEvenRow provides square) {
        LazyRow(
            state = rowState,
            modifier = Modifier
                .rowEdgeFade(rowState, 27.dp)
                .onFocusChanged {
                    // On the next layout: scrolling at once crashes when the row has just left the page.
                    if (focused && !it.hasFocus && !used) rowState.requestScrollToItem(0)
                    focused = it.hasFocus
                }
                .onPreviewKeyEvent { used = true; false }
                .muiRememberFocus(first)
                .muiBackRow(),
            contentPadding = PaddingValues(horizontal = 27.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) { content(Modifier.focusRequester(first)) }
      }
    }
}

/**
 * True inside a [MusicCardRow] with square covers: every card there takes the height of a square card, with a video's wider picture
 * sitting at the bottom of that space. A row of mixed square and video cards otherwise changed height as you moved
 * along it, and the whole page jumped up and down.
 */
internal val LocalMusicEvenRow = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Music's text uses the app's own font (Settings > Appearance > Fonts), like every other page. */
internal object MusicFonts {
    var family: FontFamily = FontFamily.Default
}
internal val MusicSans: FontFamily get() = MusicFonts.family

/** The display face is the same family, so headings and lyrics share one voice. */
internal val MusicDisplay: FontFamily get() = MusicFonts.family

/** The spinning record that peeks out from behind the artwork. */
@Composable
internal fun MusicVinyl(
    colors: Pair<Color, Color>,
    modifier: Modifier = Modifier,
    spinning: Boolean = true
) {
    val transition = rememberInfiniteTransition(label = "musicVinyl")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "musicVinylAngle"
    )
    Canvas(
        modifier.graphicsLayer {
            rotationZ = if (spinning) angle else 0f
        }
    ) {
        val radius = size.minDimension / 2f
        drawCircle(MusicLook.Vinyl, radius)
        for (ring in 1..18) {
            drawCircle(
                color = MusicLook.OnImage.copy(alpha = 0.025f + (ring % 3) * 0.012f),
                radius = radius * (ring / 20f),
                style = Stroke(width = 1.1f)
            )
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.first, colors.second),
                center = center,
                radius = radius * 0.36f
            ),
            radius = radius * 0.36f
        )
        drawCircle(MusicLook.Vinyl, radius = radius * 0.075f)
    }
}


/**
 * Service metadata often arrives as "Playlist • YouTube Music". The app is called Nuvio,
 * so strip the provider name from descriptive lines without changing song or album titles.
 */
internal fun String.withoutMusicServiceBrand(): String = replace(
    Regex("""(?i)\s*[•·|]\s*YouTube Music"""),
    ""
)
    .replace("YouTube Music", "Music", ignoreCase = true)
    .replace("YouTube", "Music", ignoreCase = true)
    .trim()
    .trim('•', '·', '|', '-')
    .trim()

@Composable
internal fun MusicTag(text: String, color: Color = MusicPalette.textSecondary) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MusicPalette.surfaceRaised.copy(alpha = 0.8f))
            .border(1.dp, MusicPalette.border, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text.uppercase(),
            color = color,
            fontSize = MusicType.Tiny,
            fontWeight = FontWeight.Bold,
            letterSpacing = MusicType.LabelSpacing,
            maxLines = 1
        )
    }
}

/**
 * The shared frame measurements come straight from the 1280x720 design canvas.
 * The whole section runs at [MusicScreen]'s density scale, so these keep the
 * mockup's 1.5x television proportions rather than its CSS pixel values.
 */
internal val MusicScreenPadding = PaddingValues(horizontal = 26.dp)

@Composable
internal fun MusicArtwork(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    iconSize: Dp = 30.dp,
    artworkPx: Int = 480,
    /** What the picture is of: without one, or if it doesn't load, a music note in this name's colour stands in. */
    name: String? = null,
    /** Gets the picture's own colour once it has loaded ([rememberArtTint]). */
    onArtColor: ((Color) -> Unit)? = null
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val shape = RoundedCornerShape(cornerRadius)
    val (first, second) = musicAuroraColors()
    // YouTube serves every size from the same image URL. Ask for a sharp source instead of
    // the 60-120px shelf hint, otherwise the hero and Now Playing upscale a thumbnail.
    val imageUrl = url?.artworkAt(artworkPx)
    Box(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        first.copy(alpha = 0.62f),
                        second.copy(alpha = 0.40f),
                        MusicPalette.background
                    )
                )
            )
            .border(1.dp, MusicLook.OnImage.copy(alpha = 0.07f), shape),
        contentAlignment = Alignment.Center
    ) {
        val note = name?.let { androidx.compose.ui.res.painterResource(MusicNoteTile.drawable(it)) }
        if (imageUrl.isNullOrBlank() && note != null) {
            androidx.compose.foundation.Image(note, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (imageUrl.isNullOrBlank()) {
            Icon(
                Icons.Default.MusicNote,
                contentDescription = null,
                tint = MusicPalette.text.copy(alpha = 0.75f),
                modifier = Modifier.size(iconSize)
            )
        } else {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                error = note,
                contentScale = ContentScale.Crop,
                onSuccess = { loaded ->
                    if (onArtColor != null) scope.launch { MusicArtColors.sample(url, loaded.result.image)?.let(onArtColor) }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
internal fun MusicCard(
    item: ShelfItem,
    modifier: Modifier = Modifier,
    /** Hold OK, for a card with a menu of its own (a radio station); null: the song, album or playlist's. */
    onHold: (() -> Unit)? = null,
    /** Drawn at the card's size in place of a cover (Liked Songs). */
    picture: (@Composable (Dp) -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu, or an album/playlist's (Open, Download all).
    val holdKeys = if (onHold != null) rememberHoldKeys(onHold) else rememberShelfItemHold(item.title, item.subtitle, item.thumbnailUrl, item.videoId, item.browseId, item.isVideo, onClick)
    val artShape = com.nuvio.tv.ui.components.pageCardShape(12.dp)
    val cover = rememberMusicCoverSize()
    Column(
        modifier
            .width(if (item.isVideo) rememberMusicVideoWidth() else cover)
            .knownToMenu()
            .onFocusChanged { focused = it.isFocused }
            .then(holdKeys)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
    ) {
        val evenRow = LocalMusicEvenRow.current
        Box(
            if (evenRow) Modifier.fillMaxWidth().height(cover) else Modifier,
            contentAlignment = Alignment.BottomCenter,
        ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (item.isVideo) 16f / 9f else 1f)
                // Only the picture lifts: a card that grew made the taller square cards in a mixed row count as
                // "below" it, so Down jumped along the row instead of to the next row.
                .nuvioTileLook(focused, artShape)
        ) {
            if (picture != null) Box(Modifier.clip(artShape)) { picture(cover) } else MusicArtwork(
                url = item.thumbnailUrl,
                name = item.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = com.nuvio.tv.ui.components.pageCorner(12.dp)
            )
            // The mockup only reveals the play affordance on the focused card.
            if (item.videoId != null && focused) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(29.dp)
                        .clip(CircleShape)
                        .background(MusicPalette.background.copy(alpha = 0.8f))
                        .border(1.dp, MusicLook.OnImage.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MusicLook.OnImage,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            color = MusicPalette.text,
            fontSize = MusicType.Body,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = item.subtitle.withoutMusicServiceBrand()
        // In a row, a card without a second line keeps its room, so every card is the same height.
        if (subtitle.isNotBlank() || evenRow) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle.ifBlank { " " },
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Tiny,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MusicShelfRow(
    shelf: HomeShelf,
    onItemClick: (ShelfItem, Int) -> Unit,
    modifier: Modifier = Modifier,
    onItemHold: ((ShelfItem, Int) -> Unit)? = null
) {
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 26.dp)) {
            Text(
                text = shelf.title,
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = MusicType.Large,
                lineHeight = MusicType.TitleLine,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.spokenHeading()
            )
            val shelfSubtitle = shelf.subtitle.withoutMusicServiceBrand()
            if (shelfSubtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = shelfSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Tiny,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        MusicCardRow(square = shelf.items.any { !it.isVideo }) { first ->
            itemsIndexed(shelf.items) { index, item ->
                MusicCard(
                    item = item,
                    modifier = if (index == 0) first else Modifier,
                    onHold = onItemHold?.let { hold -> { hold(item, index) } },
                    onClick = { onItemClick(item, index) }
                )
            }
        }
    }
}

@Composable
internal fun MusicTrackRow(
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArtwork: Boolean = true,
    /** Small marks before the length (Library's song list: downloaded tick, YT/TV badge). */
    trailing: (@Composable RowScope.() -> Unit)? = null,
    /** Artist and album in columns of their own instead of under the song's name ([MusicTrackColumnNames]). */
    columns: MusicTrackColumns? = null,
    /** False: no place number, so the cover comes first; a larger [cover] suits that. */
    numbered: Boolean = true,
    cover: Dp = 44.dp
) {
    var focused by remember { mutableStateOf(false) }
    // Hold OK: the song's menu (Play, Download, Save songs to).
    var menu by remember { mutableStateOf(false) }
    val openMenu = { if (!song.isUnmatchedSpotify) menu = true }
    val holdScope = androidx.compose.runtime.rememberCoroutineScope()
    val hold = remember { MusicHold() }
    Row(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .onFocusChanged { focused = it.isFocused }
            .spokenPlaying(isCurrent)
            .onPreviewKeyEvent { e -> hold.onKey(e, holdScope, openMenu) }
            .mobileHold(openMenu)
            .clickable(role = Role.Button, onClick = onClick)
            .musicHighlight(focused, RoundedCornerShape(10.dp), if (isCurrent) MusicPalette.accentSoft else Color.Transparent)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (numbered) Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MusicPalette.accent,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = (index + 1).toString(),
                    color = if (focused) MusicPalette.textSecondary else MusicPalette.textMuted,
                    fontSize = MusicType.Body
                )
            }
        }
        if (showArtwork) {
            MusicArtwork(
                url = song.thumbnailUrl,
                name = song.title,
                modifier = Modifier.size(cover),
                cornerRadius = 7.dp,
                iconSize = 18.dp
            )
        }
        Column(Modifier.weight(if (columns != null) TRACK_TITLE_WEIGHT else 1f)) {
            Text(
                text = song.title,
                color = if (isCurrent) MusicPalette.accent else MusicPalette.text,
                fontSize = MusicType.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (columns == null) Spacer(Modifier.height(2.dp))
            if (columns == null) Text(
                text = buildString {
                    append(song.artist)
                    if (!song.albumName.isNullOrBlank() && song.albumName != song.title) {
                        if (isNotEmpty()) append(" · ")
                        append(song.albumName)
                    }
                },
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (columns?.artist == true) MusicTrackCell(song.artist, Modifier.weight(1f))
        if (columns?.album == true) MusicTrackCell(song.albumName.orEmpty(), Modifier.weight(1f))
        val end: @Composable RowScope.() -> Unit = {
            trailing?.invoke(this)
            song.durationText?.takeIf { it.isNotBlank() }?.let { duration ->
                Text(
                    text = duration,
                    color = MusicPalette.textMuted,
                    fontSize = MusicType.Small
                )
            }
        }
        // As wide in every row, so the columns stay in line whatever the length and marks are.
        if (columns == null) end()
        else Row(Modifier.width(TRACK_END_WIDTH), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically, end)
    }
    if (menu) MusicSongMenu(song, onPlay = onClick, onClose = { menu = false })
}

@Composable
private fun MusicTrackCell(text: String, modifier: Modifier) =
    Text(text = text, color = MusicPalette.textSecondary, fontSize = MusicType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)

/** Tells a held OK from a press: [onKey] fires [onHold] after a moment and swallows that OK's release. */
internal class MusicHold {
    private var job: kotlinx.coroutines.Job? = null
    private var fired = false

    fun onKey(e: androidx.compose.ui.input.key.KeyEvent, scope: kotlinx.coroutines.CoroutineScope, onHold: () -> Unit): Boolean {
        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
        if (!ok) return false
        return when (e.type) {
            KeyEventType.KeyDown -> {
                if (e.nativeKeyEvent.repeatCount == 0) {
                    fired = false
                    job?.cancel()
                    job = scope.launch {
                        kotlinx.coroutines.delay(HOLD_MS)
                        fired = true
                        onHold()
                    }
                }
                fired
            }
            KeyEventType.KeyUp -> {
                job?.cancel()
                val was = fired
                fired = false
                was
            }
            else -> false
        }
    }

    private companion object { const val HOLD_MS = 550L }
}

@Composable
internal fun MusicBrowseRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    type: BrowseType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** An album or playlist's page: hold OK opens its menu (Open, Download all). */
    browseId: String? = null,
    /** Hold OK, for a row with a menu of its own (a radio station). */
    onHold: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val holdKeys = if (onHold != null) rememberHoldKeys(onHold) else rememberShelfItemHold(title, subtitle, thumbnailUrl, null, browseId, false, onClick)
    Row(
        modifier
            .fillMaxWidth()
            .height(68.dp)
            .onFocusChanged { focused = it.isFocused }
            .then(holdKeys)
            .clickable(role = Role.Button, onClick = onClick)
            .musicHighlight(focused, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MusicArtwork(
            url = thumbnailUrl,
            name = title,
            modifier = Modifier
                .size(48.dp)
                .clip(if (type == BrowseType.ARTIST) CircleShape else RoundedCornerShape(8.dp)),
            cornerRadius = if (type == BrowseType.ARTIST) 24.dp else 8.dp,
            iconSize = 18.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = MusicType.Title,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val cleanSubtitle = subtitle.withoutMusicServiceBrand()
            if (cleanSubtitle.isNotBlank()) {
                Text(
                    text = cleanSubtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = when (type) {
                BrowseType.ALBUM -> stringResource(R.string.music_p2_album)
                BrowseType.ARTIST -> stringResource(R.string.music_p2_artist)
                BrowseType.PLAYLIST -> stringResource(R.string.music_screen_playlist)
                BrowseType.OTHER -> ""
            },
            color = MusicPalette.textMuted,
            fontSize = MusicType.Small
        )
    }
}


@Composable
internal fun MusicSectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) =
    // The margin is Music's, outside the heading: inside it is laid out at Nuvio's size, a little wider than the rows'.
    Box(modifier.fillMaxWidth().padding(horizontal = 26.dp)) { NuvioSectionHeading(title, subtitle = subtitle) }

@Composable
internal fun MusicLoading(modifier: Modifier = Modifier) = com.nuvio.tv.ui.components.LoadingIndicator(modifier)

@Composable
internal fun MusicErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) =
    MusicEmptyState(stringResource(R.string.music_error_something), knownText(message), modifier, onRetry, icon = null)

/** When Try again was last pressed: the button goes away while it loads, and takes the focus back if it fails again. */
private var retriedAtMs = 0L

@Composable
private fun MusicRetryButton(onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val again = retriedAtMs > 0L && android.os.SystemClock.elapsedRealtime() - retriedAtMs < 30_000L
        retriedAtMs = 0L
        if (again) focus.tryRequestFocus()
    }
    MusicButton(
        label = stringResource(R.string.music_error_try_again),
        icon = Icons.Default.Refresh,
        modifier = Modifier.focusRequester(focus),
        onClick = {
            retriedAtMs = android.os.SystemClock.elapsedRealtime()
            onRetry()
        }
    )
}

@Composable
internal fun MusicEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    icon: ImageVector? = Icons.Default.MusicNote
) = MusicNuvioSize {
    NuvioMessage(
        title, message, modifier.fillMaxSize().padding(NuvioTheme.spacing.xxl), icon,
        button = if (onRetry != null) ({ MusicRetryButton(onRetry) }) else null
    )
}

/** "3:07" / "1:02:44"; negative or unknown lengths become "0:00". */
internal fun formatMusicTime(milliseconds: Long): String {
    val totalSeconds = max(0L, milliseconds / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** The three dancing bars in the now-playing chip. Static when playback is paused. */
@Composable
internal fun MusicPlayingIndicator(playing: Boolean, modifier: Modifier = Modifier, color: Color = MusicPalette.accent) {
    val transition = rememberInfiniteTransition(label = "nowPlayingIndicator")
    val fast by transition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorFast"
    )
    val medium by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(360, delayMillis = 70, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorMedium"
    )
    val slow by transition.animateFloat(
        initialValue = 0.38f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520, delayMillis = 140, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "indicatorSlow"
    )
    val bars = if (playing) listOf(fast, medium, slow) else listOf(0.42f, 0.72f, 0.52f)
    Row(
        modifier = modifier.height(14.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        bars.forEach { fraction ->
            Box(
                Modifier
                    .width(2.5.dp)
                    .fillMaxHeight(fraction.coerceIn(0.2f, 1f))
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

/**
 * A TV text field that does not open the keyboard just because it received focus. The remote
 * lands on the field first, and Center starts editing; on a phone a tap does.
 */
@Composable
internal fun MusicTextField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    fontSize: TextUnit = MusicType.Body,
    onDone: () -> Unit = {},
    /** Where D-pad Down goes when the field is focused but not editing. */
    downFocus: FocusRequester? = null
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val phone = rememberIsPhoneDevice()
    LaunchedEffect(editing) { if (editing && phone) keyboard?.show() }

    Column(modifier) {
        Text(
            text = label,
            color = MusicPalette.textMuted,
            fontSize = MusicType.Tiny,
            letterSpacing = MusicType.LabelSpacing,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .nuvioFieldLook(focused)
                .padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                readOnly = !editing,
                textStyle = TextStyle(
                    color = MusicPalette.text,
                    fontSize = fontSize,
                    fontFamily = MusicSans
                ),
                cursorBrush = SolidColor(MusicPalette.accent),
                visualTransformation = if (password) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    editing = false
                    onDone()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        focused = it.isFocused
                        if (!it.isFocused) {
                            editing = false
                            keyboard?.hide()
                        } else if (phone) editing = true
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) {
                            return@onPreviewKeyEvent false
                        }
                        when {
                            !editing && (event.key == Key.DirectionCenter || event.key == Key.Enter) -> {
                                editing = true
                                keyboard?.show()
                                true
                            }
                            // A read-only text field still consumes D-pad directions. Intercept
                            // them until editing starts so Down reaches the next control instead
                            // of trapping focus on the field.
                            !editing && event.key == Key.DirectionUp -> {
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            !editing && event.key == Key.DirectionDown -> {
                                val moved = downFocus != null &&
                                    downFocus.tryRequestFocus()
                                if (!moved) {
                                    focusManager.moveFocus(FocusDirection.Down)
                                }
                                true
                            }
                            !editing && event.key == Key.DirectionLeft -> {
                                focusManager.moveFocus(FocusDirection.Left)
                                true
                            }
                            !editing && event.key == Key.DirectionRight -> {
                                focusManager.moveFocus(FocusDirection.Right)
                                true
                            }
                            editing && event.key == Key.Back -> {
                                editing = false
                                keyboard?.hide()
                                true
                            }
                            else -> false
                        }
                    }
                    .textBoxKeys(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            color = MusicPalette.textMuted,
                            fontSize = MusicType.Small
                        )
                    }
                    inner()
                }
            )
        }
    }
}
