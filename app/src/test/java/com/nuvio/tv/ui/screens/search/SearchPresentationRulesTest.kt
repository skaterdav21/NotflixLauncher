package com.nuvio.tv.ui.screens.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchPresentationRulesTest {

    @Test
    fun `one character is not a submitted search, two are`() {
        assertEquals("", submittedSearchQuery("a"))
        assertEquals("ab", submittedSearchQuery(" ab "))
    }
}
