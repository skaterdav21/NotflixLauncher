package com.nuvio.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.AppSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Themes as files (docs/THEME_FILES.md). */
class ThemeFileTest {
    private fun file(rest: String) = """{"nuvioTheme": 1, "name": "Mine" $rest}"""
    private fun read(rest: String) = ThemeFile.read(file(rest))!!

    @Test
    fun `every built-in theme comes back from its file as it was`() = AppSkin.entries.forEach { id ->
        val theme = UserTheme(id.name, "Nuvio", NuvioSkins.spec(id))
        val back = ThemeFile.read(ThemeFile.write(theme))!!
        assertEquals("$id: nothing had to be changed", emptyList<String>(), back.changed)
        // The numbers go through text, so what counts is that the theme they make is written the same.
        assertEquals(ThemeFile.write(theme), ThemeFile.write(back.theme))
        assertEquals(theme.spec.parts.controlCorner, back.theme.spec.parts.controlCorner)
        assertEquals(theme.spec.pageLight?.light, back.theme.spec.pageLight?.light)
    }

    @Test
    fun `what a file leaves out is Classic's`() {
        val back = read("")
        assertEquals(SkinSpec(), back.theme.spec)
        assertEquals("", back.theme.author)
        assertTrue(back.changed.isEmpty())
    }

    @Test
    fun `a setting from a newer version is passed over`() =
        assertEquals(SkinSpec(), read(""", "sounds": {"click": "loud"}, "colors": {"somethingNew": "accent"}""").theme.spec)

    @Test
    fun `colours are read as words`() {
        assertEquals(SkinTone.Fixed(Color(0xFF102030)), ToneWords.read("#102030"))
        assertEquals(SkinTone.Fixed(Color(0x80102030)), ToneWords.read("#80102030"))
        assertEquals(SkinTone.Accent, ToneWords.read(" Accent "))
        assertEquals(SkinTone.Hue(.9f, .82f), ToneWords.read("hue(90, 82)"))
        assertEquals(SkinTone.Clear(SkinTone.Mix(SkinTone.Fixed(Color.Black), SkinTone.Ring, .5f), .25f), ToneWords.read("clear(mix(#000000, ring, 50), 25)"))
        for (wrong in listOf("", "blue", "#12345", "hue(90)", "hue(90, 820)", "mix(accent, ring)", "clear(accent, NaN)", "clear(".repeat(9) + "accent" + ", 5)".repeat(9)))
            assertNull(wrong, ToneWords.read(wrong))
    }

    @Test
    fun `a value that is wrong or out of range is put right, and named`() {
        val back = read(""", "colors": {"accent": "blue", "card": "#101010"}, "shapes": {"ring": 0, "tileGrowth": 500, "buttons": "round", "rows": 7}""")
        assertNull(back.theme.spec.palette.accent)
        assertEquals(SkinTone.Fixed(Color(0xFF101010)), back.theme.spec.palette.card)
        assertEquals("the highlight can't be hidden", 1.dp, back.theme.spec.parts.tileRing)
        assertEquals(1.1f, back.theme.spec.parts.tileLift, 0.001f)
        assertEquals(7.dp, back.theme.spec.parts.rowCorner)
        assertEquals(setOf("colors.accent", "shapes.ring", "shapes.tileGrowth"), back.changed.toSet())
    }

    @Test
    fun `other files are refused`() {
        for (other in listOf("", "[]", "not a file", "{}", """{"name": "Mine"}""", """{"nuvioTheme": 1}""", """{"nuvioTheme": 1, "name": "  "}""",
            "[".repeat(100_000), file(""", "x": ${"[".repeat(5_000)}"""), file(""", "x": "${"a".repeat(ThemeFile.MAX_BYTES)}"""")))
            assertNull(other.take(40), ThemeFile.read(other))
    }

    @Test
    fun `a name can't break the page it is shown on`() {
        val back = ThemeFile.read("""{"nuvioTheme": 1, "name": "A\n\u202E${"b".repeat(200)}", "author": 7}""")!!
        assertEquals("A" + "b".repeat(ThemeFile.MAX_NAME - 1), back.theme.name)
        assertEquals("", back.theme.author)
    }

    @Test
    fun `a gradient with its places mixed up is left out`() {
        val back = read(""", "panels": {"fill": {"stops": [[100, "#000000"], [0, "#111111"]]}}""")
        assertNull(back.theme.spec.panel)
        assertEquals(listOf("panels.fill"), back.changed)
    }
}
