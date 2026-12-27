package com.nuvio.tv.youtube

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Times in descriptions and comments: what counts as one, and the parts a TV goes through. */
class NuTubeTimesTest {
    @Test fun `minutes, hours and what isn't a time`() {
        assertEquals(83_000L, firstTime("1:23 The start"))
        assertEquals(3_753_000L, firstTime("at 1:02:33 it happens"))
        assertNull(firstTime("Ratio 16:9, score 3:1, 12:75"))
        assertNull(firstTime("1:02:33:44"))
    }

    @Test fun `each time and address can be tapped, and the text stays the same`() {
        val said = "0:00 Intro\n2:30 More at https://example.com/a?t=1:20."
        val seen = mutableListOf<Long>()
        val text = withTappableTimes(said, Color.Red) { seen += it }
        assertEquals(said, text.text)
        val links = text.getLinkAnnotations(0, text.length).map { it.item }
        assertEquals(3, links.size)
        links.filterIsInstance<LinkAnnotation.Clickable>().forEach { it.linkInteractionListener?.onClick(it) }
        assertEquals(listOf(0L, 150_000L), seen)
        assertEquals("https://example.com/a?t=1:20", links.filterIsInstance<LinkAnnotation.Url>().single().url)
    }

    @Test fun `a line with a time is a part of its own, long paragraphs are cut`() {
        val parts = descriptionParts("Hello\nthere\n\n0:10 One\n0:20 Two\n" + "word ".repeat(200))
        assertEquals(DescriptionPart("Hello\nthere", null), parts[0])
        assertEquals(listOf(10_000L, 20_000L), parts.mapNotNull { it.timeMs })
        assertTrue(parts.all { it.text.length <= 280 && it.text.isNotBlank() })
        assertEquals(200, parts.drop(3).sumOf { it.text.split(' ').size })
    }
}
