package com.nuvio.tv.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a grid's cards give way for one more to fit in a line. */
class CardFitTest {
    @Test
    fun `cards that nearly fit once more are made a touch smaller`() {
        // nuTube on a TV: four of its usual cards miss by 36 dp.
        val fitted = fittedCardWidth(878.dp, 225.4.dp, 4.dp)
        assertEquals(216.dp, fitted)
        assertTrue(fitted * 4 + 4.dp * 3 <= 878.dp)
    }

    @Test
    fun `cards keep their size when another is far from fitting, or they fit exactly`() {
        assertEquals(280.dp, fittedCardWidth(878.dp, 280.dp, 4.dp))
        assertEquals(100.dp, fittedCardWidth(430.dp, 100.dp, 10.dp))
        assertEquals(300.dp, fittedCardWidth(200.dp, 300.dp, 10.dp))
    }

    @Test
    fun `a poster keeps its shape`() {
        val style = PosterCardStyle(width = 126.dp, height = 189.dp)
        val fitted = style.fittedTo(948.dp, 12.dp, landscape = false)
        assertEquals(style.aspectRatio, fitted.aspectRatio, 0.001f)
        assertEquals(126.dp, style.fittedTo(816.dp, 12.dp, landscape = false).width)
    }
}
