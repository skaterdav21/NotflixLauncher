package com.nuvio.tv.livetv.ondemand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodTitleMatchTest {
    @Test fun foldIgnoresAccentsAndCase() {
        assertEquals(VodTitleMatch.fold("Amelie"), VodTitleMatch.fold("Amélie"))
        assertEquals(VodTitleMatch.fold("Protection (très) rapproché"), VodTitleMatch.fold("PROTECTION TRES RAPPROCHE"))
        assertEquals("rockandroll", VodTitleMatch.fold("Rock & Roll"))
    }

    @Test fun foldMergesArabicVariants() {
        assertEquals(VodTitleMatch.fold("احمد"), VodTitleMatch.fold("أحمد"))
        assertEquals(VodTitleMatch.fold("مدينة"), VodTitleMatch.fold("مدينه"))
        assertEquals(VodTitleMatch.fold("علي"), VodTitleMatch.fold("على"))
        // vowel marks are ignored
        assertEquals(VodTitleMatch.fold("محمد"), VodTitleMatch.fold("مُحَمَّد"))
        // Arabic-Indic digits equal ordinary digits
        assertEquals(VodTitleMatch.fold("فيلم 2"), VodTitleMatch.fold("فيلم ٢"))
    }

    @Test fun foldKeepsDifferentTitlesApart() {
        assertTrue(VodTitleMatch.fold("Heat") != VodTitleMatch.fold("Heat 2"))
        assertTrue(VodTitleMatch.fold("Dune") != VodTitleMatch.fold("Dune Part Two"))
    }

    @Test fun queryKeepsParenthesizedWords() {
        assertEquals("Protection très rapproché", VodTitleMatch.query("Protection (très) rapproché"))
        assertEquals("Dune Part Two", VodTitleMatch.query("Dune (Part Two)"))
    }

    @Test fun withoutParensDropsThem() {
        assertEquals("Protection rapproché", VodTitleMatch.withoutParens("Protection (très) rapproché"))
        assertNull(VodTitleMatch.withoutParens("Plain Title"))
        assertNull(VodTitleMatch.withoutParens("(Only)"))
    }
}
