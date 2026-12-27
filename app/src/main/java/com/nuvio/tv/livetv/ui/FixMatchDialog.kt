package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.nuvioTileLook
import androidx.compose.foundation.background
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.data.TitleMatchFixes
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * "Fix match" (like Plex and Emby): search for the right show or movie and pick it. The search
 * starts with the title as it is; All / Shows / Movies and a year narrow it. An IMDb id or a TMDB
 * link typed in the box finds that exact title.
 *
 * [scopeNote]: what the pick applies to ("Every recording of Big Brother, and future ones").
 * [current]: the title picked now, as (name, year, is a show), marked "Current" in the results.
 */
@Composable
internal fun FixMatchDialog(
    title: String,
    initialQuery: String,
    initialSeries: Boolean?,
    initialYear: Int? = null,
    scopeNote: String,
    hasFix: Boolean,
    current: Triple<String, Int?, Boolean>? = null,
    search: suspend (text: String, series: Boolean?, year: Int?) -> List<TitleMatchFixes.Candidate>,
    onPick: (TitleMatchFixes.Candidate) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = NuvioTheme.colors
    var query by remember { mutableStateOf(initialQuery) }
    var yearText by remember { mutableStateOf(initialYear?.toString().orEmpty()) }
    var series by remember { mutableStateOf(initialSeries) }
    var searchTick by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<TitleMatchFixes.Candidate>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    // Why the last search failed, in the app's language. Null when it worked.
    var problem by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val unavailable = stringResource(R.string.account_error_service_unavailable)
    val fieldFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(searchTick, series) {
        val q = query.trim()
        if (q.isEmpty()) { results = emptyList(); searched = false; searching = false; problem = null; return@LaunchedEffect }
        searching = true
        val hadProblem = problem != null
        var why: String? = null
        val found = try {
            search(q, series, yearText.trim().toIntOrNull())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            why = plainError(context, e, unavailable)
            emptyList()
        }
        results = found
        problem = why
        searching = false
        searched = true
        // Only with results: scrolling waits for the row to be on screen.
        if (found.isNotEmpty()) { listState.scrollToItem(0); delay(60); runCatching { firstResult.requestFocus() } }
        else if (why != null) { delay(60); retryFocus.tryRequestFocus() }
        // Retry is gone now, and took the focus with it.
        else if (hadProblem) searchFocus.tryRequestFocus()
    }

    LiveDialog(onDismiss = onDismiss, width = 960.dp) {
        LiveText(stringResource(R.string.iptv_fix_match_fix_match), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(2.dp))
        LiveText(title + "  ·  " + scopeNote, size = LiveType.Body, color = colors.TextSecondary, maxLines = 2)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                LiveTextField(
                    value = query, onValueChange = { query = it },
                    hint = stringResource(R.string.iptv_fix_match_name_imdb_id_tt_or_tmdb_link),
                    focusRequester = fieldFocus,
                    onDone = { searchTick++ }
                )
            }
            Box(Modifier.width(110.dp)) {
                LiveTextField(value = yearText, onValueChange = { v -> yearText = v.filter { it.isDigit() }.take(4) }, hint = stringResource(R.string.iptv_fix_match_year), numeric = true, onDone = { searchTick++ })
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf<Pair<String, Boolean?>>(
                stringResource(R.string.iptv_cx_all) to null,
                stringResource(R.string.iptv_calendar_ui_shows) to true,
                stringResource(R.string.iptv_calendar_ui_movies) to false
            ).forEach { (label, value) ->
                LiveFocusRow(selected = series == value, onClick = { series = value }, verticalPadding = 8.dp) { f ->
                    LiveText((if (series == value) "✓ " else "") + label, color = if (series == value && !f) NuvioTheme.colors.OnSecondary else focusedTextColor(f), size = LiveType.Title)
                }
            }
            Spacer(Modifier.width(8.dp))
            LiveFocusRow(modifier = Modifier.focusRequester(searchFocus), onClick = { searchTick++ }, verticalPadding = 8.dp) { f ->
                LiveText(stringResource(R.string.iptv_guide_search), color = focusedTextColor(f), size = LiveType.Title, weight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(14.dp))
        val failed = problem
        when {
            // Stays up while it searches again, so Retry keeps the focus.
            failed != null -> Column(Modifier.height(250.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LiveText(
                    if (searching) stringResource(R.string.iptv_fix_match_searching)
                    else stringResource(R.string.search_error_failed) + " · " + failed,
                    color = colors.TextSecondary, maxLines = 3
                )
                LiveFocusRow(modifier = Modifier.focusRequester(retryFocus), onClick = { searchTick++ }) { f ->
                    LiveText(stringResource(R.string.action_retry), color = focusedTextColor(f))
                }
            }
            searching && results.isEmpty() -> LiveText(stringResource(R.string.iptv_fix_match_searching), color = colors.TextSecondary, modifier = Modifier.height(250.dp))
            results.isEmpty() && searched -> LiveText(
                stringResource(R.string.iptv_fix_match_nothing_found_try_a_shorter_name_change_all),
                color = colors.TextSecondary, maxLines = 3, modifier = Modifier.height(250.dp)
            )
            results.isEmpty() -> Spacer(Modifier.height(250.dp))
            else -> LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 4.dp, horizontal = 2.dp),
                modifier = Modifier.height(262.dp)
            ) {
                itemsIndexed(results, key = { _, c -> (if (c.series) "tv" else "mv") + c.tmdbId }) { i, c ->
                    MatchCard(
                        c = c,
                        current = current != null && current.first.equals(c.name, ignoreCase = true) && current.second == c.year && current.third == c.series,
                        modifier = if (i == 0) Modifier.focusRequester(firstResult) else Modifier,
                        onClick = { onPick(c) }
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasFix) LiveFocusRow(onClick = onReset) { f -> LiveText(stringResource(R.string.iptv_fix_match_back_to_automatic), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
    LaunchedEffect(Unit) {
        delay(80)
        if (query.isBlank()) runCatching { fieldFocus.requestFocus() }
    }
}

/** One result: poster, name, and "Show · 2000 · GB". */
@Composable
private fun MatchCard(c: TitleMatchFixes.Candidate, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .width(128.dp)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .nuvioTileLook(focused, shape, guideSurfaceVariant(), androidx.compose.foundation.BorderStroke(1.dp, GuideGlassEdge))
        ) {
            if (c.poster != null) AsyncImage(
                model = c.poster, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape)
            ) else LiveText(c.name, size = LiveType.Body, maxLines = 4, modifier = Modifier.padding(8.dp).align(Alignment.Center))
            if (current) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(5.dp))
                    .background(colors.Secondary).padding(horizontal = 6.dp, vertical = 1.dp)
            ) { LiveText(stringResource(R.string.iptv_fix_match_current), size = LiveType.Small, color = colors.OnSecondary, weight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(6.dp))
        LiveText(c.name, size = LiveType.Body, weight = FontWeight.SemiBold, maxLines = 2, color = if (focused) colors.TextPrimary else colors.TextPrimary.copy(alpha = 0.9f))
        LiveText(
            listOfNotNull(stringResource(if (c.series) R.string.iptv_gt_kind_show else R.string.iptv_calendar_ui_movie), c.year?.toString(), c.countries.take(2).joinToString("/").ifBlank { null }).joinToString(" · "),
            size = LiveType.Small, color = colors.TextSecondary
        )
    }
}
