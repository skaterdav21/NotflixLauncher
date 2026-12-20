package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleBraceCommentSanitizerTest {

    @Test
    fun stripsEscapedAndUnescapedAssCommentsLeavingDialogueIntact() {
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.stripBraceComments("{\\an8}Hola mundo"))
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.stripBraceComments("{comentario del traductor} Hola mundo"))
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.stripBraceComments("\\{comentario comentario\\} Hola mundo"))
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.stripBraceComments("Hola {nota} mundo"))
    }

    @Test
    fun dropsCueWhenOnlyBraceCommentRemains() {
        assertNull(SubtitleBraceCommentSanitizer.stripBraceComments("{comentario comentario}"))
        assertNull(SubtitleBraceCommentSanitizer.stripBraceComments("\\{comentario comentario\\}"))
    }

    @Test
    fun keepsNormalSubtitlesUntouched() {
        val plain = "- ¿Vamos ya?\n- Sí, ahora mismo."
        assertEquals(plain, SubtitleBraceCommentSanitizer.stripBraceComments(plain))
    }

    @Test
    fun removalRangesMatchTheOldLineCleanup() {
        val braces = Regex("""\\?\{[^}\r\n]*\\?\}[ \t]*""")
        val samples = listOf(
            "{\\an8}Hola\n\n{nota}\nmundo  ",
            "Uno {a}\n{b}\nDos\n",
            "{x}\n  \nTres {y}",
        )
        for (text in samples) {
            val old = braces.replace(text, "")
                .lines().map { it.trimEnd() }.filter { it.isNotBlank() }.joinToString("\n")
            assertEquals(old, SubtitleBraceCommentSanitizer.stripBraceComments(text))
        }
    }
}
