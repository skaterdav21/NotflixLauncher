package com.nuvio.tv.youtube

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink

/** Times written in a description or a comment ("1:02:33"), which jump there in the video, as in the YouTube apps. */
private val TIME = Regex("""(?<![\d:.])(?:(\d{1,2}):)?(\d{1,2}):([0-5]\d)(?![\d:])""")
private val WEB = Regex("""https?://[^\s<>"]+""")

private fun MatchResult.ms(): Long {
    val (h, m, s) = destructured
    return ((h.toLongOrNull() ?: 0L) * 3600L + m.toLong() * 60L + s.toLong()) * 1000L
}

/** The first time written in [text], in ms. */
internal fun firstTime(text: String): Long? = TIME.find(text)?.ms()

/** [text] with its times, and its web addresses, to be tapped. */
internal fun withTappableTimes(text: String, color: Color, onTime: (Long) -> Unit): AnnotatedString = buildAnnotatedString {
    val look = TextLinkStyles(SpanStyle(color = color))
    val web = WEB.findAll(text).toList()
    val times = TIME.findAll(text).filter { t -> web.none { t.range.first in it.range } }
    var at = 0
    (web + times).sortedBy { it.range.first }.forEach { found ->
        append(text.substring(at, found.range.first))
        val link = if (found.value.startsWith("http")) LinkAnnotation.Url(found.value.trimEnd('.', ',', ')'), look)
        else LinkAnnotation.Clickable("time", look) { onTime(found.ms()) } // theme-check: ok: a tag, never shown
        withLink(link) { append(found.value) }
        at = found.range.last + 1
    }
    append(text.substring(at))
}

/** One part of a description on a TV: a paragraph, or a line with a time that OK jumps to. */
internal data class DescriptionPart(val text: String, val timeMs: Long?)

/** A description cut into parts short enough to go through with Up and Down. */
internal fun descriptionParts(text: String): List<DescriptionPart> = buildList {
    val paragraph = StringBuilder()
    fun close() {
        var rest = paragraph.toString().trim()
        while (rest.length > PART_LENGTH) {
            val cut = rest.lastIndexOfAny(charArrayOf(' ', '\n'), PART_LENGTH).takeIf { it > 0 } ?: PART_LENGTH
            add(DescriptionPart(rest.substring(0, cut).trim(), null))
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) add(DescriptionPart(rest, null))
        paragraph.clear()
    }
    text.lines().forEach { line ->
        val time = firstTime(line)
        when {
            time != null -> { close(); add(DescriptionPart(line.trim(), time)) }
            line.isBlank() -> close()
            else -> paragraph.append(line).append('\n')
        }
    }
    close()
}

private const val PART_LENGTH = 280
