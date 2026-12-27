package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.effectiveGuideSize
import androidx.compose.runtime.collectAsState
import com.nuvio.tv.livetv.model.ChannelPlacement

/** How tall each channel row is: compact or normal, taller when show times are shown. */
internal fun guideRowHeight(s: LiveTvSettings): Dp {
    val h = when (s.effectiveGuideSize) {
        "COMPACT" -> if (s.showProgramTimes) 44.dp else 32.dp
        "LARGE" -> if (s.showProgramTimes) 64.dp else 47.dp
        "XLARGE" -> if (s.showProgramTimes) 76.dp else 56.dp
        else -> if (s.showProgramTimes) 52.dp else 38.dp
    }
    if (s.detailedNames) return maxOf(h, 14.dp + 32.dp * guideScale(s))
    // Two-line channel names need room for two lines of the name.
    if (!s.twoLineChannelNames || !s.showChannelNames) return h
    val twoLineMin = when (s.effectiveGuideSize) {
        "COMPACT" -> 40.dp
        "LARGE" -> 50.dp
        "XLARGE" -> 58.dp
        else -> 44.dp
    }
    return maxOf(h, twoLineMin)
}

/** Guide Size: how much bigger (or smaller) the guide's text is than Standard. */
internal fun guideScale(s: LiveTvSettings): Float = when (s.effectiveGuideSize) {
    "COMPACT" -> 0.93f
    "LARGE" -> 1.2f
    "XLARGE" -> 1.4f
    else -> 1f
}

/** The size scale for the guide parts below it (rows, groups); 1 = Standard. */
internal val LocalGuideScale = androidx.compose.runtime.compositionLocalOf { 1f }

/** A text size in the guide, grown or shrunk with Guide Size. */
@Composable
@androidx.compose.runtime.ReadOnlyComposable
internal fun gsp(v: Float): androidx.compose.ui.unit.TextUnit = (v * LocalGuideScale.current).sp

/** An icon or column size in the guide, grown with Guide Size (never smaller than Standard). */
@Composable
@androidx.compose.runtime.ReadOnlyComposable
internal fun gdp(v: Float): Dp = (v * LocalGuideScale.current.coerceAtLeast(1f)).dp

/** How much time the guide shows across: Extra Large shows 1½ hours so short shows' text fits. */
internal fun guideWindowMs(s: LiveTvSettings): Long =
    if (s.effectiveGuideSize == "XLARGE" || com.nuvio.tv.mobile.MobileMode.scaffoldShown) 90L * 60L * 1000L else WINDOW_MS

/**
 * A part of the guide screen in a function of its own. The guide screen's body was one block of
 * code too big for Android to compile (over its size limit, so it always ran in the slow,
 * interpreted way), and all of it ran again at every key press. In parts, each part is compiled
 * and can run again on its own. [ColumnPart] and [RowPart] are the same inside a Column and a Row
 * (their content can still use weight and alignment).
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.BoxPart(
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) = content()

/** [BoxPart] inside a Column. */
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.ColumnPart(
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) = content()

/** [BoxPart] inside a Row. */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.RowPart(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) = content()
