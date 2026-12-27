package com.nuvio.tv.ui.screens.home

/**
 * Rows Home adds by itself (Continue Watching, nuTube's Continue Watching, Upcoming) can be moved and turned
 * off in Settings › Layout › Home Content › Home Screen Rows, like the Apps row. Until one is placed there it
 * stays at the top, as before. A placed one goes in Home's row list as a [HomeRow.Placed] marker (a
 * GridItem.Placed for Grid), and every layout draws the row there: ModernHomePresentation.kt,
 * ClassicHomeContent.kt and GridHomeContent.kt.
 */
internal val HOME_PLACED_ROW_KEYS = listOf(
    MODERN_CONTINUE_WATCHING_ROW_KEY,
    MODERN_YOUTUBE_ROW_KEY,
    MODERN_UPCOMING_ROW_KEY
)

internal fun isHomePlacedRowKey(key: String): Boolean = key in HOME_PLACED_ROW_KEYS

/** The rows of [HOME_PLACED_ROW_KEYS] that have a place in [savedOrder] (Home Screen Rows has been changed). */
internal fun homePlacedRowKeysIn(savedOrder: Collection<String>): List<String> =
    HOME_PLACED_ROW_KEYS.filter { it in savedOrder }

/** The rows of [HOME_PLACED_ROW_KEYS] turned off in Home Screen Rows. */
internal fun hiddenPlacedRowKeys(rows: List<HomeRow>): Set<String> =
    rows.mapNotNullTo(HashSet()) { row -> (row as? HomeRow.Placed)?.takeIf { it.hidden }?.key }
