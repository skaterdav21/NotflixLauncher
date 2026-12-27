package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.screens.account.InputField
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.first

internal data class SettingsSearchDestination(
    val category: SettingsCategory,
    val section: String? = null,
    val livePage: LiveTvPage? = null,
)

internal data class SettingsSearchResult(
    val category: SettingsCategory,
    val title: String,
    val breadcrumb: String,
    val description: String = "",
    val destination: SettingsSearchDestination? = null,
)

internal class SettingsSearchJump(val destination: SettingsSearchDestination, val title: String) {
    var placed by mutableStateOf(false)
    var landed by mutableStateOf(false)
}

internal val LocalSettingsSearchJump = staticCompositionLocalOf<SettingsSearchJump?> { null }

/** Some settings screens compose options by card. Visit each card at most once, stopping at the row. */
@Composable
internal fun rememberSettingsSearchListState(initialIndex: Int = 0): LazyListState {
    val state = rememberLazyListState(initialIndex)
    val jump = LocalSettingsSearchJump.current
    if (jump != null) {
        LaunchedEffect(jump, state) {
            val count = snapshotFlow { state.layoutInfo.totalItemsCount }.first { it > 0 }
            val originalIndex = state.firstVisibleItemIndex
            val originalOffset = state.firstVisibleItemScrollOffset
            if (originalIndex != 0 && !jump.placed) state.scrollToItem(0)
            var next = 0
            while (!jump.placed && next < count) {
                withFrameNanos { }
                if (jump.placed) break
                val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: next
                next = maxOf(next, last) + 1
                if (next < count) state.scrollToItem(next)
            }
            if (!jump.placed) state.scrollToItem(originalIndex, originalOffset)
        }
    }
    return state
}

@Composable
internal fun Modifier.settingsSearchTarget(title: String, enabled: Boolean): Modifier {
    val jump = LocalSettingsSearchJump.current
    if (jump == null || jump.title != title) return this
    val focus = remember { FocusRequester() }
    val scroll = remember { BringIntoViewRequester() }
    var placed by remember(jump) { mutableStateOf(false) }
    LaunchedEffect(jump, placed) {
        if (placed && !jump.landed) {
            scroll.bringIntoView()
            if (enabled) focus.requestFocusAfterFrames()
            jump.landed = true
        }
    }
    return this.focusRequester(focus).bringIntoViewRequester(scroll).onGloballyPositioned {
        placed = true
        jump.placed = true
    }
}

/**
 * The settings found for what is typed in the rail's [SettingsSearchField]. A phone has no rail, so there the box is on
 * the page. [focusIndex]: the result [initialFocusRequester] goes to, the one last opened when coming back from it.
 */
@Composable
internal fun MainSettingsSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<SettingsSearchResult>,
    focusIndex: Int,
    initialFocusRequester: FocusRequester,
    onResult: (Int) -> Unit,
) {
    val list = rememberLazyListState(focusIndex)
    val title = stringResource(R.string.main_settings_search_title)
    val phone = rememberIsMobileView()
    LaunchedEffect(query) { list.scrollToItem(focusIndex) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = title, subtitle = stringResource(R.string.main_settings_search_hint))
        if (phone) InputField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = title,
            imeAction = ImeAction.Done,
            modifier = Modifier.fillMaxWidth().focusRequester(initialFocusRequester)
        )
        if (query.isNotBlank() && results.isEmpty()) SettingsNote(stringResource(R.string.main_settings_search_empty))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            itemsIndexed(results) { index, result ->
                SettingsActionRow(
                    title = result.title,
                    subtitle = result.breadcrumb.ifBlank { result.description },
                    onClick = { onResult(index) },
                    modifier = if (index == focusIndex && !phone) Modifier.focusRequester(initialFocusRequester) else Modifier
                )
            }
        }
    }
}

internal fun findSettings(catalogue: List<SettingsSearchResult>, query: String): List<SettingsSearchResult> {
    val normalizedQuery = query.trim().lowercase()
    if (normalizedQuery.isEmpty()) return emptyList()
    val words = normalizedQuery.split(Regex("\\s+"))
    return catalogue.mapNotNull { entry ->
        val title = entry.title.lowercase()
        val context = "${entry.breadcrumb} ${entry.description}".lowercase()
        val rank = when {
            title == normalizedQuery -> 0
            title.startsWith(normalizedQuery) -> 1
            words.all(title::contains) -> 2
            words.all { it in title || it in context } -> 3
            else -> return@mapNotNull null
        }
        entry to rank
    }.sortedWith(compareBy({ it.second }, { it.first.title }, { it.first.breadcrumb }))
        .map { it.first }
}
