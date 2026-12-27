package com.nuvio.tv.youtube

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The videos picked to play next, as in the YouTube apps: Play Next and Add to Queue in a video's menu. They come
 * before a playlist or YouTube's own pick, also with Keep Playing off, and leave the queue as they start. Kept until
 * Nuvio closes; another Nuvio profile doesn't see them.
 */
object NuTubeQueue {
    private val _items = MutableStateFlow<List<YtItem>>(emptyList())
    val items: StateFlow<List<YtItem>> = _items.asStateFlow()
    private var profile = 0

    /** Another profile's queue is let go. */
    private fun mine() {
        val now = YouTubeAccountScopes.activeProfile
        if (profile != now) _items.value = emptyList()
        profile = now
    }

    fun canHold(item: YtItem): Boolean = item.kind == YtKind.VIDEO && item.videoId != null && !item.isLive && !item.isShorts

    fun has(videoId: String?): Boolean = _items.value.any { it.videoId == videoId }

    fun playNext(item: YtItem) { mine(); _items.value = listOf(item) + _items.value.filter { it.videoId != item.videoId } }

    fun add(item: YtItem) { mine(); if (!has(item.videoId)) _items.value += item }

    fun remove(videoId: String?) { _items.value = _items.value.filter { it.videoId != videoId } }

    /** What the queue plays after [videoId], or null. */
    fun after(videoId: String): YtItem? {
        mine()
        return _items.value.firstOrNull { it.videoId != videoId }
    }
}

/** The queue of the profile in use, as it changes. */
@Composable
internal fun rememberNuTubeQueue(): List<YtItem> {
    remember { NuTubeQueue.after("") } // Lets another profile's queue go
    val items by NuTubeQueue.items.collectAsState()
    return items
}

/** [page] with the queue as its first row, on nuTube's Home while something is queued; and that row, or null. */
internal fun withQueue(page: YtUiState, queued: List<YtItem>, title: String): Pair<YtUiState, YtRow?> {
    if (queued.isEmpty() || page.tab != YtTab.HOME || page.subTitle != null || page.rows.isEmpty()) return page to null
    val row = YtRow(title, queued)
    return page.copy(rows = listOf(row) + page.rows) to row
}

@Composable
internal fun rememberWithQueue(page: YtUiState): Pair<YtUiState, YtRow?> {
    val queued = rememberNuTubeQueue()
    val title = stringResource(R.string.iptv_od_queue)
    return remember(page, queued, title) { withQueue(page, queued, title) }
}

/** Over the queue's cards: its name and Play Queue, which Up from a card reaches. */
@Composable
internal fun NuTubeQueueTitle(focus: FocusRequester, up: FocusRequester?, down: FocusRequester, onPlay: () -> Unit) {
    Row(
        Modifier.padding(start = CARD_EDGE, bottom = NuvioTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
    ) {
        Text(stringResource(R.string.iptv_od_queue), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
        NuvioActionButton(
            stringResource(R.string.nutube_queue_play), onPlay,
            Modifier.focusRequester(focus).focusProperties {
                if (up != null) this.up = up
                this.down = down
                right = FocusRequester.Cancel
            },
            icon = Icons.Default.PlayArrow
        )
    }
}

/** A card taken out of the queue took the highlight with it: on to the queue's first card, or the page's. */
@Composable
internal fun KeepQueueFocus(row: YtRow?, nav: FeedNavigation, firstCard: FocusRequester?) {
    val size = row?.items?.size ?: 0
    val before = remember(nav) { intArrayOf(size) }
    LaunchedEffect(size) {
        if (size < before[0] && nav.row == 0) focusSoon(firstCard)
        before[0] = size
    }
}

/**
 * By touch: the queue's row came in over the first one, which the list keeps in place, so it would sit out of sight above a
 * page that looks scrolled to its top. Further down the page nothing moves.
 */
@Composable
internal fun ShowNewQueue(queued: Boolean, page: LazyGridState) {
    val before = remember(page) { booleanArrayOf(queued) }
    LaunchedEffect(queued) {
        if (queued && !before[0]) {
            withFrameNanos { }
            if (page.firstVisibleItemIndex == 1) page.animateScrollToItem(0)
        }
        before[0] = queued
    }
}

/** The queue's rows in a video's menu. */
@Composable
internal fun NuTubeQueueRows(item: YtItem, onDone: () -> Unit) {
    if (!NuTubeQueue.canHold(item)) return
    val context = LocalContext.current
    val added = stringResource(R.string.nutube_queue_added)
    fun put(how: (YtItem) -> Unit) {
        how(item)
        Toast.makeText(context, added, Toast.LENGTH_SHORT).show()
        onDone()
    }
    NuvioMenuRow(stringResource(R.string.nutube_queue_next), onClick = { put(NuTubeQueue::playNext) })
    if (NuTubeQueue.has(item.videoId)) {
        NuvioMenuRow(stringResource(R.string.nutube_queue_remove), onClick = { NuTubeQueue.remove(item.videoId); onDone() })
    } else {
        NuvioMenuRow(stringResource(R.string.nutube_queue_add), onClick = { put(NuTubeQueue::add) })
    }
}

/** The menu of a video listed in the player (related videos, the queue). */
@Composable
internal fun NuTubeQueueMenu(item: YtItem, onClose: () -> Unit) {
    NuvioMenuDialog(title = item.title, subtitle = item.author, onDismiss = onClose) { NuTubeQueueRows(item, onClose) }
}

/** Holding OK on a card does [action]; a short press goes on to the card. Timed here: some remotes send no repeats. */
@Composable
internal fun Modifier.nuTubeHoldOk(action: (() -> Unit)?): Modifier {
    if (action == null) return this
    val latest by rememberUpdatedState(action)
    val scope = rememberCoroutineScope()
    val hold = remember { arrayOfNulls<Job>(1) }
    var done by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { e ->
        if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        if (e.type == KeyEventType.KeyDown) {
            if (e.nativeKeyEvent.repeatCount == 0) {
                done = false
                hold[0]?.cancel()
                hold[0] = scope.launch { delay(HOLD_MS); done = true; latest() }
            }
            return@onPreviewKeyEvent done
        }
        hold[0]?.cancel()
        done
    }
}

private const val HOLD_MS = 550L
