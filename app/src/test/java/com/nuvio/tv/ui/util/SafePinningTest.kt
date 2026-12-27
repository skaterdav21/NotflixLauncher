package com.nuvio.tv.ui.util

import androidx.compose.ui.layout.PinnableContainer
import org.junit.Assert.assertEquals
import org.junit.Test

class SafePinningTest {
    private fun container(pin: () -> PinnableContainer.PinnedHandle) = object : PinnableContainer { override fun pin() = pin() }

    @Test
    fun `an item that is gone is not pinned, and nothing is thrown`() {
        val gone = container { throw IllegalStateException("Pin should not be called on an already disposed item ") }
        SafePinnableContainer(gone).pin().release()
    }

    @Test
    fun `an item that is there is pinned and let go as before`() {
        var pins = 0
        val item = container { pins++; PinnableContainer.PinnedHandle { pins-- } }
        val handle = SafePinnableContainer(item).pin()
        assertEquals(1, pins)
        handle.release()
        assertEquals(0, pins)
    }
}
