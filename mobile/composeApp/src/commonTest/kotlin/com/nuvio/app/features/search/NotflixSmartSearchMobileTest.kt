package com.nuvio.app.features.search

import com.nuvio.app.features.player.SubtitleBraceCommentSanitizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixSmartSearchMobileTest {

    @Test
    fun punctuationAndDiacriticsMatchAsExact() {
        assertEquals(0, smartTitleMatchRank("Desprotegida: El crimen de Pazos", "Desprotegida, el crimen de Pazos"))
        assertEquals(0, smartTitleMatchRank("Amélie", "Amelie"))
    }

    @Test
    fun fallbackCandidatesSplitSubtitlesAndLongQueries() {
        val candidates = notflixSmartQueryCandidates("Desprotegida, el crimen de Pazos")
        assertTrue(candidates.contains("Desprotegida el crimen de Pazos"))
        assertTrue(candidates.contains("el crimen de Pazos"))
        assertTrue(candidates.contains("Desprotegida"))
    }

    @Test
    fun typoToleranceWorksInKmp() {
        assertEquals(4, smartTitleMatchRank("Desprotegida", "Desprotejida"))
        assertEquals(4, smartTitleMatchRank("El crimen de Pazos", "El crimen de Pasos"))
    }

    @Test
    fun braceCommentSanitizerStripsCommentsAndKeepsDialogue() {
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.strip("{\\an8}Hola mundo"))
        assertEquals("Hola mundo", SubtitleBraceCommentSanitizer.strip("\\{comentario\\} Hola mundo"))
        assertNull(SubtitleBraceCommentSanitizer.strip("{solo comentario}"))
    }
}
