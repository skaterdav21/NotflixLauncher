package com.nuvio.tv.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import com.music.bitchord.data.lyrics.LyricLine
import com.nuvio.tv.R
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.ui.components.listEdgeFade
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** How large lyrics are: under the player on a phone, beside it, or over the whole screen (and beside it on a tablet). */
internal enum class LyricsSize(val sung: TextUnit, val untimed: TextUnit, val gap: Dp) {
    SMALL(MusicType.Headline, MusicType.Title, 12.dp),
    SIDE(MusicType.Display, MusicType.Large, 22.dp),
    FULL(MusicType.Hero, MusicType.Headline, 28.dp)
}

/** How many lines show on each side of the one being sung. */
private const val LINES_AROUND = 2

/** How long the lines take to move up by one. */
private const val LINE_CHANGE_MS = 350

/** A song's lines to read, in order; instrumental stretches (empty lines) aren't any. */
internal fun readLines(lines: List<LyricLine>): List<LyricLine> = lines.filterNot { it.isGap }

/**
 * The place among the [readLines] of the line in focus: the one being sung, or the one coming up before the singing
 * starts and during an instrumental stretch.
 */
internal fun lyricInFocus(lines: List<LyricLine>, positionMs: Long): Int {
    val current = lines.indexOfLast { it.timeMs <= positionMs }
    val before = if (current <= 0) 0 else lines.subList(0, current).count { !it.isGap }
    return before.coerceAtMost((lines.count { !it.isGap } - 1).coerceAtLeast(0))
}

/** How much smaller lyrics are drawn (1 = not at all) so that any five lines, long ones on two rows, fit in the height. */
internal fun lyricFit(heights: (scale: Float) -> List<Float>, gap: Float, room: Float): Float = FITS.firstOrNull { scale ->
    val tall = heights(scale)
    tall.indices.all { at ->
        fun side(step: Int) = tall[at] / 2 + (1..LINES_AROUND).sumOf { tall.getOrNull(at + it * step)?.plus(gap * scale)?.toDouble() ?: 0.0 }
        maxOf(side(-1), side(1)) <= room / 2
    }
} ?: FITS.last()

private val FITS = listOf(1f, 0.9f, 0.8f, 0.7f, 0.6f)

/** The song's lyrics: following the song where they are timed, otherwise the whole text to scroll through. */
@Composable
internal fun LyricsPanel(
    state: MusicLyricsViewModel.State,
    positionMs: Long,
    size: LyricsSize,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxHeight()) {
        when (state) {
            MusicLyricsViewModel.State.Idle -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = stringResource(R.string.music_p2_play_a_track_to_see),
                    color = MusicPalette.textMuted,
                    fontSize = MusicType.Body
                )
            }
            MusicLyricsViewModel.State.Loading -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = MusicPalette.accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp)
                )
            }
            MusicLyricsViewModel.State.Unavailable -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopStart
            ) {
                Text(
                    text = stringResource(R.string.music_lyrics_none),
                    color = MusicPalette.textMuted,
                    fontSize = MusicType.Body
                )
            }
            is MusicLyricsViewModel.State.Ready ->
                if (state.lyrics.hasTiming) SungLyrics(state.lyrics.lines, positionMs, size)
                else UntimedLyrics(state.lyrics.lines, size)
        }
    }
}

/** Lyrics without times: all of them, to scroll through. */
@Composable
private fun ColumnScope.UntimedLyrics(lines: List<LyricLine>, size: LyricsSize) {
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth().listEdgeFade(listState),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "lyrics-untimed") {
            Text(
                text = stringResource(R.string.music_p2_lyrics_aren_t_time_synced),
                color = MusicLook.OnImage.copy(alpha = 0.6f),
                fontSize = MusicType.Small
            )
        }
        itemsIndexed(lines, key = { index, _ -> index }) { _, line ->
            if (line.isGap) Spacer(Modifier.height(12.dp))
            else Text(
                text = line.text,
                color = MusicLook.OnImage.copy(alpha = 0.62f),
                fontSize = size.untimed,
                lineHeight = MusicType.HeadingLine
            )
        }
    }
}

/**
 * Lyrics that follow the song: the line being sung in the middle, large and sharp, with two before and two after it, each
 * more out of focus. Everything is drawn from one number, where the song is among the lines, so no line can lag or flash.
 */
@Composable
private fun ColumnScope.SungLyrics(lines: List<LyricLine>, positionMs: Long, size: LyricsSize) {
    val read = remember(lines) { readLines(lines) }
    if (read.isEmpty()) return
    val focus = lyricInFocus(lines, positionMs)
    // Performance Mode moves the lines at once and only fades them.
    val light by PerformanceMode.active.collectAsState()
    val at = remember(read) { Animatable(focus.toFloat()) }
    LaunchedEffect(at, focus) {
        if (light || abs(focus - at.value) > LINES_AROUND) at.snapTo(focus.toFloat()) else at.animateTo(focus.toFloat(), tween(LINE_CHANGE_MS))
    }
    val inFocus = read[focus]
    val share = inFocus.sungShare(positionMs, lines.getOrNull(lines.indexOf(inFocus) + 1)?.timeMs)
    // The player reports its position a few times a second; in between, the light travels instead of stepping.
    val sweep = key(read, focus) { animateFloatAsState(share, tween(durationMillis = 200, easing = LinearEasing), label = "lyric-sweep") }
    val shown by remember(at) { derivedStateOf { floor(at.value).toInt() - LINES_AROUND..ceil(at.value).toInt() + LINES_AROUND } }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer(cacheSize = 0)
        val style = LocalTextStyle.current.copy(fontSize = size.sung, fontWeight = FontWeight.Bold, lineHeight = MusicType.HeadingLine)
        val fit = remember(read, width, height, size, density, style.fontFamily) {
            val onOneRow = read.map { measurer.measure(it.text, style, softWrap = false, maxLines = 1).size }
            lyricFit(
                heights = { scale -> onOneRow.map { row -> row.height * scale * if (row.width * scale <= width) 1f else ceil(row.width * scale * 1.1f / width) } },
                gap = with(density) { size.gap.toPx() }, room = height.toFloat()
            )
        }
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                for (index in shown.first.coerceAtLeast(0)..shown.last.coerceAtMost(read.lastIndex)) key(index) {
                    SungLine(
                        text = read[index].text,
                        style = style.copy(fontSize = size.sung * fit),
                        light = light,
                        away = { index - at.value },
                        sung = { if (index < focus) 1f else if (index == focus) sweep.value else 0f },
                        modifier = Modifier.layoutId(index)
                    )
                }
            }
        ) { measurables, room ->
            val placed = measurables.associate { (it.layoutId as Int) to it.measure(Constraints(maxWidth = room.maxWidth)) }
            layout(room.maxWidth, room.maxHeight) {
                val gap = size.gap.toPx() * fit
                val from = floor(at.value).toInt()
                fun step(index: Int) = (placed[index]?.height ?: 0) / 2f + gap + (placed[index + 1]?.height ?: 0) / 2f
                // The middle of each line, counted from the middle of the line the song is at.
                val middles = HashMap<Int, Float>()
                middles[from] = -step(from) * (at.value - from)
                for (index in from + 1..(placed.keys.maxOrNull() ?: from)) middles[index] = middles.getValue(index - 1) + step(index - 1)
                for (index in from - 1 downTo (placed.keys.minOrNull() ?: from)) middles[index] = middles.getValue(index + 1) - step(index)
                placed.forEach { (index, line) ->
                    val top = room.maxHeight / 2f + middles.getValue(index) - line.height / 2f
                    val outside = maxOf(-top, top + line.height - room.maxHeight, 0f)
                    // A line without room for all of it isn't shown cut off.
                    line.placeWithLayer(0, top.roundToInt()) { alpha = (1f - outside * 4 / line.height.coerceAtLeast(1)).coerceIn(0f, 1f) }
                }
            }
        }
    }
}

/** How much of this line has been sung: by its words where they are timed, otherwise evenly until the next line. */
private fun LyricLine.sungShare(positionMs: Long, nextLineMs: Long?): Float {
    if (isWordSynced) return (revealedChars(positionMs) / text.length.coerceAtLeast(1)).coerceIn(0f, 1f)
    val end = sungUntilMs ?: nextLineMs ?: (timeMs + 4_000L)
    return ((positionMs - timeMs).toFloat() / (end - timeMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
}

/** How strong, and how blurred, a line is by its distance from the one in focus: that line, the next, the one after, gone. */
private val LIT = floatArrayOf(1f, 0.4f, 0.26f, 0f)
private val UNLIT = floatArrayOf(0.5f, 0.4f, 0.26f, 0f)
private val BLUR_DP = floatArrayOf(0f, 2f, 4.5f, 6f)

/** The value between two steps of a list like [LIT], [away] lines from its start. */
private fun FloatArray.at(away: Float): Float {
    val from = away.toInt().coerceIn(0, lastIndex)
    val to = (from + 1).coerceAtMost(lastIndex)
    return this[from] + (this[to] - this[from]) * (away - from).coerceIn(0f, 1f)
}

/** One line, [away] lines from the one in focus, of which [sung] (0 to 1) has been sung. */
@Composable
private fun SungLine(text: String, style: TextStyle, light: Boolean, away: () -> Float, sung: () -> Float, modifier: Modifier) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(
        text = text,
        // Drawn below, where its focus can change without laying the text out again.
        color = Color.Transparent,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = 1f - 0.06f * abs(away()).coerceAtMost(1f)
                scaleY = scaleX
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
            }
            .drawBehind {
                val drawn = layout ?: return@drawBehind
                val distance = abs(away())
                val lit = MusicLook.OnImage.copy(alpha = LIT.at(distance))
                val unlit = MusicLook.OnImage.copy(alpha = UNLIT.at(distance))
                val blur = if (light) 0f else BLUR_DP.at(distance).dp.toPx()
                val share = sung()
                when {
                    // Only the text's shadow is seen: it is soft on every Android version, where a blur needs Android 12.
                    blur >= 1f -> (if (share > 0.5f) lit else unlit).let { drawText(drawn, it.copy(alpha = 0.004f), shadow = Shadow(it, Offset.Zero, blur)) }
                    share <= 0f -> drawText(drawn, unlit)
                    share >= 1f -> drawText(drawn, lit)
                    else -> drawSweep(drawn, share * text.length, lit, unlit)
                }
            }
    )
}

/**
 * The line lighting up from [unlit] to [lit] as it is sung, [chars] characters so far, row by row. Each letter is drawn
 * once, in a colour that runs softly from one to the other, so nothing shows through at its edges.
 */
private fun DrawScope.drawSweep(text: TextLayoutResult, chars: Float, lit: Color, unlit: Color) {
    val soft = text.layoutInput.style.fontSize.toPx()
    for (row in 0 until text.lineCount) {
        val start = text.getLineStart(row)
        val end = text.getLineEnd(row, visibleEnd = true)
        if (end <= start) continue
        val share = ((chars - start) / (end - start)).coerceIn(0f, 1f)
        val left = text.getLineLeft(row)
        val right = text.getLineRight(row)
        val reach = (right - left + soft) * share
        val brush = if (text.getParagraphDirection(start) == ResolvedTextDirection.Rtl) {
            Brush.horizontalGradient(listOf(unlit, lit), startX = right - reach, endX = right - reach + soft)
        } else {
            Brush.horizontalGradient(listOf(lit, unlit), startX = left + reach - soft, endX = left + reach)
        }
        // Its own alpha, or it takes the one of the text laid out, which is transparent.
        clipRect(top = text.getLineTop(row), bottom = text.getLineBottom(row)) { drawText(text, brush, alpha = 1f) }
    }
}
