package com.nuvio.tv.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeeThroughTest {
    @Test
    fun `a see-through card gets fainter, not white`() {
        val glass = Color.White.copy(alpha = 0.10f)
        assertTrue(glass.faded(0.6f).alpha < glass.alpha)
        assertEquals(0.06f, glass.faded(0.6f).alpha, 0.01f)
    }

    @Test
    fun `a solid colour fades as before`() {
        val solid = Color(0xFF242424)
        assertEquals(solid.copy(alpha = 0.6f), solid.faded(0.6f))
    }
}
