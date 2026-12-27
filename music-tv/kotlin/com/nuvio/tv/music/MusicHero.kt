package com.nuvio.tv.music

import com.nuvio.tv.mobile.behindStatusBar
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.artworkAt
import com.nuvio.tv.R
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.mobile.mobileHeroSwipe
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.HERO_ADVANCE_MS
import com.nuvio.tv.ui.components.HeroDots
import com.nuvio.tv.ui.components.resolveHeroActiveIndex
import com.nuvio.tv.ui.components.resolveHeroNextIndex
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay

/** One of the hero's picks: a card of a Home shelf. */
internal data class MusicHeroPick(val shelf: HomeShelf, val index: Int) {
    val item: ShelfItem get() = shelf.items[index]
}

private const val HERO_SHELVES = 3
private const val HERO_PER_SHELF = 2

/** The first cards of the first shelves, taken in turn, each song or album once. */
internal fun musicHeroPicks(shelves: List<HomeShelf>): List<MusicHeroPick> {
    val from = shelves.filter { it.items.isNotEmpty() }.take(HERO_SHELVES)
    return (0 until HERO_PER_SHELF)
        .flatMap { place -> from.filter { place in it.items.indices }.map { MusicHeroPick(it, place) } }
        .distinctBy { it.item.browseId ?: it.item.videoId ?: it.item.title }
}

/** The pick Home's hero is on, shared with [MusicHeroBackdrop], which is drawn behind the tabs as well. */
@Stable
internal class MusicHeroState {
    var pick by mutableStateOf<MusicHeroPick?>(null)
    /** Home is at its top, so the hero is in view. */
    var inView by mutableStateOf(true)
}

/** The least the hero takes, where the first row leaves it little room. */
internal val HERO_MIN_HEIGHT = 194.dp
/** On an upright phone an artist's photo goes from the top of the screen, behind the tabs, to just under the name. */
private val BACKDROP_HEIGHT = 420.dp

/** The hero's picture, behind the whole of Home's first screen as on Nuvio's Home. */
@Composable
internal fun MusicHeroBackdrop(state: MusicHeroState) {
    val alpha by animateFloatAsState(if (state.inView && state.pick != null) 1f else 0f, tween(220))
    MusicPhotoBackdrop(state.pick?.item?.thumbnailUrl, Modifier.graphicsLayer { this.alpha = alpha }, whole = true)
}

/**
 * A picture at the right, fading into the page on the left and below, as a nuTube channel's does. [whole]: down the whole
 * screen. [person]: a photo of someone, cut at the bottom rather than the top, where the face is.
 */
@Composable
internal fun MusicPhotoBackdrop(picture: String?, modifier: Modifier = Modifier, whole: Boolean = false, person: Boolean = false) {
    val page = NuvioTheme.colors.Background
    val upright = rememberIsMobileView()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The size first, then up behind the status bar, so [modifier] covers both.
    Box((if (whole) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(BACKDROP_HEIGHT)).behindStatusBar().then(modifier)) {
        Crossfade(picture, animationSpec = tween(300)) { url ->
            Box(Modifier.fillMaxSize()) {
                if (!person) MusicWholePicture(url, upright, Modifier.align(Alignment.TopEnd))
                else AsyncImage(
                    model = url?.artworkAt(1080),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(if (upright) 1f else if (whole) 0.76f else 0.68f).fillMaxHeight()
                )
            }
        }
        val across = if (upright) listOf(0f to page.copy(alpha = 0.6f), 1f to page.copy(alpha = 0.3f))
        else if (whole) listOf(0f to page, 0.24f to page, 0.5f to page.copy(alpha = 0.55f), 0.85f to Color.Transparent, 1f to Color.Transparent)
        else listOf(0f to page, 0.32f to page, 0.55f to page.copy(alpha = 0.55f), 1f to Color.Transparent)
        val stops = if (rtl) across.map { (at, colour) -> 1f - at to colour }.reversed() else across
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(*stops.toTypedArray())))
        // Dark enough at the top for the tabs and the clock, whatever the cover.
        val down = if (whole) listOf(0f to page.copy(alpha = 0.7f), 0.2f to Color.Transparent, 0.4f to Color.Transparent, 0.72f to page.copy(alpha = 0.85f), 1f to page)
        else listOf(0f to page.copy(alpha = 0.7f), 0.3f to Color.Transparent, 0.5f to Color.Transparent, 1f to page)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(*down.toTypedArray())))
    }
}

/**
 * A cover or a video's picture, which often has words in it, so it keeps its shape instead of filling the page: across
 * an upright phone, under the tabs when it is a wide one, or at the top right on a TV. Its foot fades into the page.
 */
@Composable
private fun MusicWholePicture(url: String?, upright: Boolean, modifier: Modifier) {
    var wide by remember(url) { mutableStateOf<Boolean?>(null) }
    val shape = wide
    val fades = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = if (shape == null) 0f else 1f }.drawWithContent {
        drawContent()
        val top = if (upright && shape == true) 0.14f else 0f
        drawRect(Brush.verticalGradient(0f to if (top > 0f) Color.Transparent else Color.Black, top to Color.Black, 0.78f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn) // theme-check: ok: a mask, not a colour that shows
    }
    AsyncImage(
        model = url?.artworkAt(1080),
        contentDescription = null,
        contentScale = ContentScale.Crop, // Only the black bars some video pictures come with
        onSuccess = { wide = it.result.image.run { width > height * WIDE_PICTURE } },
        modifier = modifier
            .then(if (upright && shape == true) Modifier.underTabs() else Modifier)
            .fillMaxWidth(if (upright) 1f else 0.76f)
            .then(if (shape == false && !upright) Modifier.fillMaxHeight() else Modifier.aspectRatio(if (shape == false) 1f else 16f / 9f))
            .then(fades)
    )
}

/** Room for the clock and Music's tabs above a wide picture on an upright phone. */
private fun Modifier.underTabs() = padding(top = 84.dp)
/** A picture this much wider than it is tall is a video's. */
private const val WIDE_PICTURE = 1.2f

/**
 * The top of Music's Home: a few picks from the shelves, one at a time over their own picture ([MusicHeroBackdrop]).
 * They change by themselves while the hero isn't highlighted; Left from the first button and Right from the last go
 * through them. [heightPx]: what the first row leaves it, so that row is all that shows under it. [onFocused]: the
 * highlight came to its buttons.
 */
@Composable
internal fun MusicHero(
    picks: List<MusicHeroPick>,
    state: MusicHeroState,
    heightPx: Int,
    onFocused: () -> Unit,
    onPlay: (MusicHeroPick) -> Unit,
    onDetails: (MusicHeroPick) -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    val at = resolveHeroActiveIndex(index, picks.size)
    val pick = picks.getOrNull(at) ?: return
    val playFocus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(pick) { state.pick = pick }
    LaunchedEffect(at, picks.size, focused) {
        if (picks.size <= 1 || focused) return@LaunchedEffect
        delay(HERO_ADVANCE_MS)
        index = (at + 1) % picks.size
    }
    /** Left or Right past the buttons: the pick before or after, with Play highlighted. */
    fun flip(key: Key, onFirst: Boolean, onLast: Boolean): Boolean {
        val forward = key == if (rtl) Key.DirectionLeft else Key.DirectionRight
        val back = key == if (rtl) Key.DirectionRight else Key.DirectionLeft
        val step = if (forward && onLast) 1 else if (back && onFirst) -1 else return false
        index = resolveHeroNextIndex(at, picks.size, step) ?: return false
        playFocus.tryRequestFocus()
        return true
    }
    fun Modifier.flips(first: Boolean, last: Boolean) =
        onPreviewKeyEvent { it.type == KeyEventType.KeyDown && flip(it.key, first, last) }

    // A bigger Interface size never makes the hero bigger, so it can't push the first row off the screen.
    val outer = LocalDensity.current
    val grow = ModernPrefs.sizeFactor.coerceAtLeast(1f)
    CompositionLocalProvider(LocalDensity provides Density(outer.density / grow, outer.fontScale)) {
        val item = pick.item
        val from = pick.shelf.title.withoutMusicServiceBrand().ifBlank { stringResource(R.string.music_p2_featured) }
        val upright = rememberIsMobileView()
        Column(
            Modifier
                .fillMaxWidth()
                .height(with(LocalDensity.current) { heightPx.toDp() })
                .mobileHeroSwipe { forward -> index = Math.floorMod(at + if (forward) 1 else -1, picks.size) }
                .padding(horizontal = 26.dp)
                .onFocusChanged {
                    if (it.hasFocus && !focused) onFocused()
                    focused = it.hasFocus
                },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.Bottom)
        ) {
            Column(
                Modifier.fillMaxWidth(if (upright) 1f else 0.52f),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
            ) {
                if (upright) MusicTag(from, color = MusicPalette.accent)
                Text(
                    text = item.title,
                    color = MusicPalette.text,
                    fontSize = if (upright) MusicType.Big else MusicType.Display,
                    lineHeight = MusicType.HeadingLine,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.spokenHeading()
                )
                val subtitle = item.subtitle.withoutMusicServiceBrand()
                if (subtitle.isNotBlank()) Text(
                    text = subtitle,
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(Modifier.fillMaxWidth().padding(top = NuvioTheme.spacing.xs), contentAlignment = Alignment.CenterStart) {
                // Without a song of its own the first button opens the album or playlist already.
                val details = item.browseId != null && item.videoId != null
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    MusicButton(
                        icon = if (item.videoId != null) Icons.Default.PlayArrow else Icons.Default.ChevronRight,
                        label = stringResource(if (item.videoId != null) R.string.music_action_play else R.string.music_p2_open),
                        onClick = { onPlay(pick) },
                        modifier = Modifier.focusRequester(playFocus).flips(first = true, last = !details)
                    )
                    if (details) MusicButton(
                        icon = Icons.Default.ChevronRight,
                        label = stringResource(R.string.music_p2_details),
                        onClick = { onDetails(pick) },
                        modifier = Modifier.flips(first = false, last = true)
                    )
                    // Beside the buttons, as on Nuvio's Home: the row this pick is from, over the dots.
                    if (!upright) Column(Modifier.padding(start = NuvioTheme.spacing.md), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                        Text(
                            text = from.uppercase(),
                            color = MusicPalette.accent,
                            fontSize = MusicType.Small,
                            letterSpacing = MusicType.LabelSpacing,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (picks.size > 1) HeroDots(picks.size, at)
                    }
                }
                if (upright && picks.size > 1) HeroDots(picks.size, at, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}
