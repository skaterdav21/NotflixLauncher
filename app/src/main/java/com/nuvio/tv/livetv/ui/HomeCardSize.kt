package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface HomeCardSizeEntryPoint {
    fun layoutPreferences(): LayoutPreferenceDataStore
}

/**
 * The size of Home's wide (landscape) cards, for the Sports and Calendar cards: it follows the
 * poster size setting (Settings › Layout) as Home does (ModernHomeContent: width × 1.24 × 1.34, 16:9).
 */
@Composable
internal fun rememberHomeWideCardSize(): DpSize {
    val context = LocalContext.current
    val prefs = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, HomeCardSizeEntryPoint::class.java).layoutPreferences()
    }
    val posterWidth by prefs.posterCardWidthDp.collectAsState(initial = DEFAULT_POSTER_WIDTH)
    val width = com.nuvio.tv.ui.components.pageCardWidth(posterWidth) // This page's own size, when it has one
    return remember(width) { homeWideCardSize(width) }
}

/** Home's wide card for a poster [posterWidth] dp wide. */
internal fun homeWideCardSize(posterWidth: Int): DpSize {
    val width = posterWidth.dp * 1.24f * 1.34f
    return DpSize(width, width / 1.77f)
}

private const val DEFAULT_POSTER_WIDTH = 126
