package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Fork file. The "Go to Apps Row" button action: [request] asks Home to scroll to its Apps row and put the focus on
 * the first app. Each layout (Classic, Grid, Modern) calls [takeScroll] from one effect to do the scroll, and
 * InstalledAppsHomeRow / the Modern tile call [takeFocus]. A request goes stale after [TTL_MS], so a press made while
 * the row is hidden cannot fire later when it appears.
 */
object AppsRowJump {
    private const val TTL_MS = 4000L
    private val _nonce = MutableStateFlow(0)
    val nonce: StateFlow<Int> = _nonce
    private var requestedAt = 0L
    private var scrollHandled = 0
    private var focusHandled = 0

    fun request() {
        requestedAt = android.os.SystemClock.elapsedRealtime()
        _nonce.value += 1
    }

    private fun live(n: Int) = n != 0 && android.os.SystemClock.elapsedRealtime() - requestedAt < TTL_MS

    fun takeScroll(): Boolean {
        val n = _nonce.value
        if (n == scrollHandled) return false
        scrollHandled = n
        return live(n)
    }

    fun takeFocus(): Boolean {
        val n = _nonce.value
        if (n == focusHandled) return false
        focusHandled = n
        return live(n)
    }
}

/** Scrolls a LazyColumn so the item with [key] is at the top. False when no such item exists. */
suspend fun LazyListState.scrollToKeyedItem(key: Any): Boolean {
    var i = 0
    while (i < layoutInfo.totalItemsCount) {
        scrollToItem(i)
        withFrameNanos { }
        val hit = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (hit != null) { scrollToItem(hit.index); return true }
        i += (layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
    }
    return false
}

/** Scrolls a LazyVerticalGrid so the item with [key] is at the top. False when no such item exists. */
suspend fun LazyGridState.scrollToKeyedItem(key: Any): Boolean {
    var i = 0
    while (i < layoutInfo.totalItemsCount) {
        scrollToItem(i)
        withFrameNanos { }
        val hit = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (hit != null) { scrollToItem(hit.index); return true }
        i += (layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
    }
    return false
}
