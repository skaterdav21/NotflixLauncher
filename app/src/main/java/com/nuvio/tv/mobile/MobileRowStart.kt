package com.nuvio.tv.mobile

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The first card each row last showed, kept while Home is off screen (a player is open). */
private val lastFirst = HashMap<String, String>()

/** Home puts the row back where it was, and the highlight on its card, for about this long after it opens. */
private const val SETTLE_MS = 2_500L

/**
 * Phone: Continue Watching shows its first card when that card is a new one. What you just watched moves to the
 * front, but the row came back to its old place, with the card hidden past the left edge. A finger on the row stops it.
 */
@Composable
internal fun MobileRowShowsNewFirst(rowKey: String, list: LazyListState, firstKey: String?) {
    if (firstKey == null || !rememberIsPhoneDevice()) return
    LaunchedEffect(list, firstKey) {
        val before = lastFirst.put(rowKey, firstKey)
        if (before == null || before == firstKey) return@LaunchedEffect
        withTimeoutOrNull(SETTLE_MS) {
            val keeper = launch {
                snapshotFlow { !list.isScrollInProgress && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) }
                    .collect { away -> if (away) list.scrollToItem(0) }
            }
            list.interactionSource.interactions.first { it is DragInteraction.Start }
            keeper.cancel()
        }
    }
}
