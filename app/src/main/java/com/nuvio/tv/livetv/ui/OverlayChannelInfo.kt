package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * A [ScrollingDescription] that is as tall as the text needs, up to [maxLines] lines, instead of a fixed
 * number of lines. Longer text still scrolls inside the cap. Used by the channel list / EPG overlay's details card. Fork file.
 */
@Composable
internal fun ExpandingDescription(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = NuvioTheme.colors.TextSecondary,
    size: TextUnit = 14.sp,
    minLines: Int = 2,
    maxLines: Int = 14
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val lines = remember(text, size, width) {
            if (width <= 0 || width == Constraints.Infinity) minLines
            else measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(fontSize = size, lineHeight = size * 1.3f),
                constraints = Constraints(maxWidth = width)
            ).lineCount
        }
        ScrollingDescription(text, color = color, size = size, maxLines = lines.coerceIn(minLines, maxLines))
    }
}
