/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicExploreScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.pageCardShape
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.util.tryRequestFocus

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.MoodGenre
import com.nuvio.tv.R
import androidx.compose.foundation.BorderStroke
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.music.bitchord.data.model.MoodGenreSection

/** Mood tiles fetch their cover two at a time; the repository caches the shelves. */
private val moodCoverGate = Semaphore(2)

private val MOOD_TILE_HEIGHT = 96.dp
private val HOME_MOOD_WIDTH = 220.dp
private const val HOME_MOODS = 8

/** Every mood and genre as tiles: the Search tab, until something is searched for. */
@Composable
internal fun MusicMoodBrowser(sections: List<MoodGenreSection>, onMoodClick: (MoodGenre) -> Unit, modifier: Modifier = Modifier) {
    val columns = if (rememberIsMobileView()) 2 else 4
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        sections.forEachIndexed { at, section ->
            item(key = "title#$at") { MusicSectionHeader(title = section.title, modifier = Modifier.padding(top = if (at == 0) 0.dp else 10.dp)) }
            // A line at a time, so only the tiles on screen look their covers up.
            itemsIndexed(section.items.chunked(columns), key = { line, _ -> "$at#$line" }) { _, row ->
                MusicTileGrid(row, columns) { _, mood, width -> MusicMoodTile(mood, width) { onMoodClick(mood) } }
            }
        }
    }
}

/** Home's Find Your Mood: the first moods in a row, then Show All, which opens the Search tab's full list. */
@Composable
internal fun MusicMoodRow(moods: List<MoodGenre>, onMoodClick: (MoodGenre) -> Unit, onShowAll: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        MusicSectionHeader(title = stringResource(R.string.music_home_find_mood))
        Spacer(Modifier.height(10.dp))
        MusicCardRow { first ->
            itemsIndexed(moods.take(HOME_MOODS), key = { index, mood -> "${mood.browseId}#$index" }) { index, mood ->
                MusicMoodTile(mood, Modifier.width(HOME_MOOD_WIDTH).then(if (index == 0) first else Modifier)) { onMoodClick(mood) }
            }
            item(key = "show-all") {
                var focused by remember { mutableStateOf(false) }
                Box(
                    Modifier
                        .widthIn(min = HOME_MOOD_WIDTH / 2)
                        .height(MOOD_TILE_HEIGHT)
                        .onFocusChanged { focused = it.isFocused }
                        .musicHighlight(focused, pageCardShape(15.dp), rest = MusicPalette.surfaceRaised)
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onShowAll)
                        .padding(horizontal = 15.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.music_search_show_all),
                        color = MusicPalette.text, fontSize = MusicType.Title, fontWeight = FontWeight.Bold, maxLines = 1
                    )
                }
            }
        }
    }
}

/** A mood or genre in YouTube's own colour for it, with its first cover at the right. */
@Composable
internal fun MusicMoodTile(
    mood: MoodGenre,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var coverUrl by remember(mood.browseId, mood.params) {
        mutableStateOf(
            mood.thumbnailUrl ?: MusicMoodCovers.get(context, mood.browseId, mood.params)
        )
    }
    LaunchedEffect(mood.browseId, mood.params) {
        if (coverUrl != null) return@LaunchedEffect
        val url = withContext(Dispatchers.IO) {
            moodCoverGate.withPermit {
                runCatching {
                    YtMusicRepository.moodGenreArtwork(mood.browseId, mood.params).getOrNull()
                }.getOrNull()
            }
        }
        if (url != null) {
            coverUrl = url
            MusicMoodCovers.put(context, mood.browseId, mood.params, url)
        }
    }
    val base = mood.stripeColor?.let { Color(it) } ?: MusicPalette.accent
    // YouTube's stripe colours range from near-black to pale yellow. Keep every tile
    // recognisably its own hue, but pull the whole set toward ink so the title can stay white.
    val light = lerp(base, MusicPalette.background, 0.46f)
    val dark = lerp(base, MusicPalette.background, 0.64f)
    val shape = pageCardShape(15.dp)
    // The tile is 96 dp tall with 15 dp padding, so the cover fills the inner height; a phone's tile is narrow.
    val coverSize = mobileDp(66.dp, 52.dp)
    val background = Brush.linearGradient(listOf(light, dark))
    Box(
        modifier
            .height(MOOD_TILE_HEIGHT)
            .nuvioTileLook(focused, shape, edge = BorderStroke(NuvioTheme.spacing.xxs, MusicLook.OnImage.copy(alpha = 0.12f)))
            .background(background)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(15.dp)
    ) {
        // YouTube's covers are square and often carry their own printed title, so show the
        // whole cover as a square on the right instead of stretching it across the tile.
        MusicArtwork(
            url = coverUrl,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(coverSize),
            cornerRadius = 10.dp,
            iconSize = 26.dp,
            artworkPx = 240
        )
        Text(
            text = mood.title,
            color = MusicLook.OnImage,
            fontSize = MusicType.Large,
            lineHeight = MusicType.TitleLine,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(end = coverSize + 12.dp)
        )
    }
}

/** One mood or genre: its shelves, under Back and its name. */
@Composable
internal fun MusicMoodScreen(
    state: MusicExploreState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val mood = state.selected ?: return
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(mood.browseId) {
        backFocus.tryRequestFocus()
    }
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "mood-header") {
            Row(
                Modifier.padding(horizontal = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                MusicBackButton(onBack, Modifier.focusRequester(backFocus))
                Text(
                    text = mood.title,
                    color = MusicPalette.text,
                    fontSize = MusicType.Big,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
        when {
            state.selectedLoading -> item(key = "mood-loading") {
                Box(Modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
                    MusicLoading(Modifier.fillMaxSize())
                }
            }
            state.selectedError != null -> item(key = "mood-error") {
                MusicErrorState(
                    message = state.selectedError,
                    onRetry = onRetry,
                    modifier = Modifier.height(260.dp)
                )
            }
            state.selectedShelves.isEmpty() -> item(key = "mood-empty") {
                MusicEmptyState(
                    title = stringResource(R.string.music_p2_nothing_to_play),
                    message = stringResource(R.string.music_p2_this_page_didn_t_list),
                    modifier = Modifier.height(300.dp),
                    onRetry = onRetry
                )
            }
            else -> itemsIndexed(
                items = state.selectedShelves,
                key = { index, shelf -> "${shelf.title}#$index" }
            ) { _, shelf ->
                MusicLayoutShelf(shelf) { index -> onShelfItemClick(shelf, index) }
            }
        }
    }
}
