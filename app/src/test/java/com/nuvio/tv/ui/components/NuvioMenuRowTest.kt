package com.nuvio.tv.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NuvioMenuRowTest {
    @Test
    fun `a menu's row still grows by a tenth`() = assertTrue(menuRowLift(240.dp) >= 1.1f)

    @Test
    fun `a row across a wide window stays inside it`() {
        val overEachEnd = 600 * (menuRowLift(600.dp) - 1f) / 2
        assertEquals(14f, overEachEnd, 0.01f)
    }

    @Test
    fun `a row not measured yet doesn't grow`() = assertEquals(1f, menuRowLift(0.dp))
}
