package com.nuvio.tv.mobile

import com.nuvio.tv.ui.components.AppMoveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A picked-up app or tile goes where a finger taps. */
class MobilePlaceAtTest {
    private val ids = listOf("a", "b", "c", "d")

    @Test
    fun `a tap does nothing special while nothing is picked up`() {
        val moved = ArrayList<Int>()
        val state = AppMoveState().apply { step = { moved += it } }
        assertFalse(state.placeAt("c", ids))
        assertTrue(moved.isEmpty())
    }

    @Test
    fun `it moves the whole way in one step and is put down`() {
        val moved = ArrayList<Int>()
        val state = AppMoveState().apply { step = { moved += it } }
        state.pickUp("d")
        assertTrue(state.placeAt("a", ids))
        assertEquals(listOf(-3), moved)
        assertNull(state.carrying)
    }

    @Test
    fun `a tap on itself just puts it down`() {
        val moved = ArrayList<Int>()
        val state = AppMoveState().apply { step = { moved += it } }
        state.pickUp("b")
        assertTrue(state.placeAt("b", ids))
        assertTrue(moved.isEmpty())
        assertNull(state.carrying)
    }
}
