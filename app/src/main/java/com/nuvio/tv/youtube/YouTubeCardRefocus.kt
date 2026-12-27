package com.nuvio.tv.youtube

/**
 * Where the highlight goes when the card it was on leaves the page (Not interested, Never show this channel): the
 * next card in its row (or grid), else the one before it. Without this, focus fell back to the first tab.
 */
internal fun YouTubeViewModel.refocusAfterRemoving(removed: (YtItem) -> Boolean, key: String) {
    val st = _state.value
    val line = st.rows.firstOrNull { row -> row.items.any { it.uniqueKey() == key } }?.items ?: st.grid
    val i = line.indexOfFirst { it.uniqueKey() == key }
    if (i < 0) return
    val next = (line.drop(i + 1) + line.take(i).reversed()).firstOrNull { !removed(it) }
    refocusKey.value = next?.uniqueKey()
}

/** The highlight has landed on [refocusKey]'s card. */
internal fun YouTubeViewModel.refocusDone() {
    refocusKey.value = null
}
