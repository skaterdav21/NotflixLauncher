package com.notflix.mobile.personal

import kotlin.test.Test
import kotlin.test.assertEquals

class NotflixNextEpisodeFillTest {
    @Test
    fun fillGrowsEachSecondAndIsFullOnTheLast() {
        assertEquals(0f, notflixNextEpisodeFill(null, 5))
        assertEquals(0.2f, notflixNextEpisodeFill(5, 5))
        assertEquals(0.6f, notflixNextEpisodeFill(3, 5))
        assertEquals(1f, notflixNextEpisodeFill(1, 5))
        assertEquals(0f, notflixNextEpisodeFill(3, 0))
    }
}
