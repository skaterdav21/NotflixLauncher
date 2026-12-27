package com.nuvio.tv.mobile

import com.nuvio.tv.ui.screens.player.PlayerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Turning the phone while something plays (PhoneTurn.kt, MobileFilmUpright.kt). */
class PhoneTurnTest {
    @Test fun `held upright, sideways, or neither`() {
        listOf(0, 20, 340, 359).forEach { assertEquals("$it", false, heldSideways(it)) }
        listOf(70, 90, 120, 250, 270).forEach { assertEquals("$it", true, heldSideways(it)) }
        listOf(-1, 45, 180, 310).forEach { assertNull("$it", heldSideways(it)) } // -1: lying flat
    }

    @Test fun `a list or a problem takes a movie to full screen`() {
        assertFalse(PlayerUiState().needsWholeScreen())
        assertTrue(PlayerUiState(showEpisodesPanel = true).needsWholeScreen())
        assertTrue(PlayerUiState(showSourcesPanel = true).needsWholeScreen())
        assertTrue(PlayerUiState(error = "x").needsWholeScreen())
    }
}
