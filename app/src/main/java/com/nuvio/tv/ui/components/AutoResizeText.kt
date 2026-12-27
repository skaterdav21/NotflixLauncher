package com.nuvio.tv.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import java.text.BreakIterator

/**
 * Single-line text that shrinks its font size to fit the available width
 * instead of truncating with an ellipsis. Backed by Compose's official
 * BasicText autoSize support.
 */
@Composable
fun AutoResizeText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    minFontSize: TextUnit = 9.sp,
    textAlign: TextAlign? = null
) {
    val maxFontSize = if (style.fontSize.type == TextUnitType.Sp) style.fontSize else 14.sp
    val autoSize = remember(minFontSize, maxFontSize) {
        TextAutoSize.StepBased(
            minFontSize = minFontSize,
            maxFontSize = maxFontSize,
            stepSize = 1.sp
        )
    }
    val mergedStyle = remember(style, textAlign) {
        if (textAlign != null) style.copy(textAlign = textAlign) else style
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = mergedStyle,
        color = ColorProducer { color },
        autoSize = autoSize,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip
    )
}

/** Text over a few lines that shrinks a little when a word is too long for its line, instead of breaking it in two ("Authenticato-r"); a longer word yet is cut on one line. */
@Composable
fun WholeWordText(text: String, color: Color, style: TextStyle, maxLines: Int, modifier: Modifier = Modifier) {
    var scale by remember(text, style) { mutableStateOf(1f) }
    var cut by remember(text, style) { mutableStateOf(false) }
    Text(
        text = text,
        modifier = modifier,
        style = if (cut) style else style.copy(fontSize = style.fontSize * scale),
        color = color,
        maxLines = if (cut) 1 else maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!cut && it.breaksAWord(text)) if (scale > SMALLEST_WORD) scale -= .05f else cut = true }
    )
}

/** The least of its usual size [WholeWordText] shrinks to. */
private const val SMALLEST_WORD = .8f

/** A line ends inside a word, not where the language lets one end (Chinese and Japanese may end anywhere). */
private fun TextLayoutResult.breaksAWord(text: String): Boolean {
    if (lineCount < 2) return false
    val breaks = BreakIterator.getLineInstance().apply { setText(text) }
    return (0 until lineCount - 1).any { line -> getLineEnd(line).let { it < text.length && !breaks.isBoundary(it) } }
}
