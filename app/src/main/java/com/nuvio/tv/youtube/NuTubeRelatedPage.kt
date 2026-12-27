package com.nuvio.tv.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/*
 * TV: the page of related videos, over the video that plays on. Down from the row under the player's buttons
 * (NuTubePlayerRow.kt) opens it, Up from its first row or Back closes it. A row for each list YouTube sent.
 */
@Composable
internal fun NuTubeRelatedPage(source: NuTubePlayerRowSource, keepControls: () -> Unit, onClose: () -> Unit) {
    val density = LocalDensity.current
    val keep by rememberUpdatedState(keepControls)
    // The page belongs to the controls, so they may not hide under it.
    LaunchedEffect(Unit) { while (true) { keep(); delay(KEEP_EVERY_MS) } }
    var menuFor by remember { mutableStateOf<YtItem?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides density) {
            menuFor?.let { NuTubeQueueMenu(it) { menuFor = null } }
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                repeat(20) {
                    if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                    delay(30)
                }
            }
            LazyColumn(
                Modifier.fillMaxSize().background(NuvioTheme.colors.Background.copy(alpha = 0.86f)),
                contentPadding = PaddingValues(top = NuvioTheme.spacing.xxl, bottom = NuvioTheme.spacing.xxxl),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                itemsIndexed(source.rows) { index, row ->
                    val rowStart = remember { FocusRequester() }
                    Column(if (index == 0) Modifier.onUpKey(onClose) else Modifier) {
                        // YouTube names few of its rows: the ones after an unnamed row go on under its heading.
                        if (row.title.isNotBlank() || source.rows.getOrNull(index - 1)?.title?.isBlank() != true) Text(
                            nuTubeTitleCase(row.title.ifBlank { stringResource(R.string.nutube_related_videos) }),
                            style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = SIDE)
                        )
                        LazyRow(
                            Modifier.fillMaxWidth().focusRestorer(if (index == 0) first else rowStart),
                            contentPadding = PaddingValues(horizontal = SIDE, vertical = NuvioTheme.spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
                        ) {
                            itemsIndexed(row.items, key = { _, it -> it.uniqueKey() }) { i, item ->
                                Box(Modifier.onFocusChanged { if (it.hasFocus && i >= row.items.size - 4) source.onLoadMore(row) }) {
                                    RecommendationCard(
                                        title = item.title,
                                        detail = cardInfoLines(item).toList().filterNot { it.isNullOrBlank() }.joinToString("  ·  "),
                                        thumbnail = item.thumbnail, badge = item.badge,
                                        onHold = { menuFor = item }.takeIf { NuTubeQueue.canHold(item) },
                                        focusRequester = if (i != 0) null else if (index == 0) first else rowStart,
                                        width = CARD_WIDTH,
                                        onClick = { onClose(); source.onPlay(item) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The page's rows: videos only, each once, and no empty rows. */
internal fun relatedPageRows(groups: List<YtRow>): List<YtRow> {
    val seen = HashSet<String>()
    return groups.map { row -> row.copy(items = playerRowVideos(row.items).filter { seen.add(it.uniqueKey()) }) }.filter { it.items.isNotEmpty() }
}

/** These rows with [more] on the end of the one [group] belongs to; [next] is where that one goes on from. */
internal fun List<YtRow>.withMore(group: MediaGroup, more: List<YtItem>, next: MediaGroup?): List<YtRow> {
    val shown = flatMapTo(HashSet()) { row -> row.items.map { it.uniqueKey() } }
    val added = playerRowVideos(more).filter { shown.add(it.uniqueKey()) }
    return map { row ->
        if (row.group !== group) row
        else row.copy(items = row.items + added, group = next ?: group, canLoadMore = next?.nextPageKey != null && more.isNotEmpty())
    }
}

internal fun Modifier.onDownKey(action: () -> Unit): Modifier = onArrow(Key.DirectionDown, action)
private fun Modifier.onUpKey(action: () -> Unit): Modifier = onArrow(Key.DirectionUp, action)

/** A fresh press only: a held arrow that ran up to here stops here. */
private fun Modifier.onArrow(key: Key, action: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.key != key) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) action()
    true
}

/** Three across, which is how many YouTube puts in most rows. */
private val CARD_WIDTH = 276.dp
private val SIDE = 48.dp
private const val KEEP_EVERY_MS = 2_000L
