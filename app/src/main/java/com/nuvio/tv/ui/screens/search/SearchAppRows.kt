package com.nuvio.tv.ui.screens.search

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.tv.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Text
import com.music.bitchord.data.model.BrowseItem
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.nuvio.tv.NUTUBE_LABEL
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.SearchResultCard
import com.nuvio.tv.livetv.ui.SearchResultsRow
import com.nuvio.tv.music.MusicSearchState
import com.nuvio.tv.music.searchMusic
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtItem
import com.nuvio.tv.youtube.YtKind
import com.nuvio.tv.youtube.YtRow
import com.nuvio.tv.youtube.searchRows
import com.nuvio.tv.youtube.start
import kotlinx.coroutines.delay

/** nuTube's and Music's part of a search. */
internal class AppSearchResults<T>(val rows: List<T> = emptyList(), val searching: Boolean = false)

/** One of Music's rows: its heading, then its songs or its albums, artists and playlists. */
internal class MusicSearchRow(@param:StringRes val title: Int, val results: List<SearchResult>)

/** Typing pauses this long before nuTube and Music are asked: both go to YouTube for every search. */
private const val PAUSE_MS = 600L
private const val MIXED_ROW_LIMIT = 20

/** nuTube's matches for [query]: a row of videos, or a row for every kind when [everyKind]. */
@Composable
internal fun rememberNuTubeSearch(query: String, enabled: Boolean, everyKind: Boolean): AppSearchResults<YtRow> {
    if (!enabled) return remember { AppSearchResults() }
    val viewModel: YouTubeViewModel = hiltViewModel()
    return rememberAppSearch(query, everyKind) { viewModel.searchRows(query, everyKind) }
}

/** Music's matches for [query]: one mixed row, or a row for every kind when [everyKind]. */
@Composable
internal fun rememberMusicSearch(query: String, enabled: Boolean, everyKind: Boolean): AppSearchResults<MusicSearchRow> {
    if (!enabled) return remember { AppSearchResults() }
    val context: Context = LocalContext.current.applicationContext
    return rememberAppSearch(query, everyKind) {
        val found = searchMusic(context, query)
        if (everyKind) musicRows(found)
        else listOf(MusicSearchRow(R.string.music_nav_label, found.take(MIXED_ROW_LIMIT)))
    }
}

/** What [find] gives for [query]; the last search's rows stay until then. */
@Composable
private fun <T> rememberAppSearch(query: String, everyKind: Boolean, find: suspend () -> List<T>): AppSearchResults<T> {
    val wanted = query to everyKind
    val found by produceState<Pair<Pair<String, Boolean>, List<T>>>(("" to everyKind) to emptyList(), wanted) {
        if (query.length < MIN_SEARCH_QUERY_LENGTH) {
            value = wanted to emptyList()
            return@produceState
        }
        delay(PAUSE_MS)
        value = wanted to find()
    }
    return AppSearchResults(found.second, searching = query.length >= MIN_SEARCH_QUERY_LENGTH && found.first != wanted)
}

/** [found] sorted into rows by kind, as the Music page's own search shows it. */
internal fun musicRows(found: List<SearchResult>): List<MusicSearchRow> {
    val page = MusicSearchState(rows = found)
    val songs = listOfNotNull(page.topResult?.takeUnless { it is SearchResult.Browse }) + page.songResults
    val artists = listOfNotNull(page.topResult as? SearchResult.Browse) + page.artistResults
    return listOf(
        MusicSearchRow(R.string.music_search_songs, songs),
        MusicSearchRow(R.string.music_search_artists, artists),
        MusicSearchRow(R.string.music_navidrome_albums, page.albumResults),
        MusicSearchRow(R.string.music_section_playlists, page.playlistResults),
        MusicSearchRow(R.string.music_search_videos, page.videoResults)
    ).filter { it.results.isNotEmpty() }
}

/** nuTube's rows. OK plays a video ([onPlay] opens the player); [onOpen] opens a channel's or playlist's page. */
@Composable
internal fun NuTubeSearchRows(
    rows: List<YtRow>,
    entryFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    posterCardStyle: PosterCardStyle,
    onPlay: (YtItem) -> Unit,
    onOpen: (YtItem) -> Unit
) {
    val viewModel: YouTubeViewModel = hiltViewModel()
    val style = posterCardStyle.copy(width = 224.dp, height = 126.dp)
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
        rows.forEachIndexed { rowIndex, row ->
            SearchResultsRow(title = if (rows.size == 1) NUTUBE_LABEL else "$NUTUBE_LABEL · ${row.title}") {
                itemsIndexed(row.items) { index, item ->
                    SearchResultCard(
                        title = item.title,
                        lines = listOfNotNull(item.author, item.meta),
                        poster = item.thumbnail,
                        logo = null,
                        posterCardStyle = style,
                        modifier = Modifier.searchRowFocus(rowIndex, index, entryFocusRequester, upFocusRequester),
                        badge = item.badge?.let { badge ->
                            { CardBadge(badge, Modifier.align(Alignment.BottomEnd)) }
                        },
                        onClick = { if (item.kind == YtKind.VIDEO) viewModel.start(item, row.items, onPlay) else onOpen(item) }
                    )
                }
            }
        }
    }
}

/** Music's rows. OK plays a song and the ones after it ([onPlay]), or opens an album, artist or playlist ([onOpen]). */
@Composable
internal fun MusicSearchRows(
    rows: List<MusicSearchRow>,
    entryFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    posterCardStyle: PosterCardStyle,
    onPlay: (List<Song>, Int) -> Unit,
    onOpen: (BrowseItem) -> Unit
) {
    val style = posterCardStyle.copy(width = 140.dp, height = 140.dp)
    val music = stringResource(R.string.music_nav_label)
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
        rows.forEachIndexed { rowIndex, row ->
            val songs = remember(row) { row.results.mapNotNull { it.song() } }
            val title = stringResource(row.title)
            SearchResultsRow(title = if (row.title == R.string.music_nav_label) music else "$music · $title") {
                itemsIndexed(row.results) { index, result ->
                    val song = result.song()
                    val page = (result as? SearchResult.Browse)?.item
                    SearchResultCard(
                        title = song?.title ?: page?.title.orEmpty(),
                        lines = listOfNotNull((song?.artist ?: page?.subtitle)?.takeIf { it.isNotBlank() }),
                        poster = song?.thumbnailUrl ?: page?.thumbnailUrl,
                        logo = null,
                        posterCardStyle = style,
                        modifier = Modifier.searchRowFocus(rowIndex, index, entryFocusRequester, upFocusRequester),
                        onClick = {
                            if (song != null) onPlay(songs, songs.indexOf(song).coerceAtLeast(0)) else page?.let(onOpen)
                        }
                    )
                }
            }
        }
    }
}

private fun SearchResult.song(): Song? = when (this) {
    is SearchResult.TopTrack -> song
    is SearchResult.Track -> song
    is SearchResult.Browse -> null
}

/** The section's first card is where Down from the search box lands; Up from its first row goes to [up]. */
private fun Modifier.searchRowFocus(row: Int, index: Int, entry: FocusRequester, up: FocusRequester?): Modifier = this
    .then(if (row == 0 && index == 0) Modifier.focusRequester(entry) else Modifier)
    .then(if (row == 0 && up != null) Modifier.focusProperties { this.up = up } else Modifier)

/** A video's length or LIVE, over its picture. */
@Composable
private fun CardBadge(text: String, modifier: Modifier) {
    Box(modifier.padding(6.dp).clip(RoundedCornerShape(NuvioTheme.radii.xs)).background(NuvioTheme.colors.Background.copy(alpha = 0.8f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextPrimary)
    }
}
