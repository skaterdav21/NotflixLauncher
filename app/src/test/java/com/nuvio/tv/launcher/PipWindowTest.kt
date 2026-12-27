package com.nuvio.tv.launcher

import android.view.KeyEvent
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PipWindowTest {
    @Before fun show() = PipWindow.onShowing(true)
    @After fun hide() = PipWindow.onShowing(false)

    private fun key(code: Int, down: Boolean, repeat: Int = 0, heldMs: Long = 0) = PipWindow.onKey(
        mockk<KeyEvent> {
            every { keyCode } returns code
            every { action } returns if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
            every { repeatCount } returns repeat
            every { downTime } returns 1_000L
            every { eventTime } returns 1_000L + heldMs
        }
    )

    @Test fun `every spot can be reached, and the middle is stepped over`() {
        assertEquals(8, PipSpot.entries.size)
        assertEquals(PipSpot.LEFT, PipSpot.RIGHT.moved(-1, 0))
        assertEquals(PipSpot.TOP, PipSpot.BOTTOM.moved(0, -1))
        assertEquals(PipSpot.BOTTOM, PipSpot.BOTTOM_RIGHT.moved(-1, 0))
        assertEquals(PipSpot.BOTTOM_RIGHT, PipSpot.BOTTOM_RIGHT.moved(1, 0))
        assertEquals(PipSpot.TOP, PipSpot.TOP.moved(0, -1))
    }

    @Test fun `a short Back is the page's own`() {
        assertFalse(key(KeyEvent.KEYCODE_BACK, down = true))
        assertFalse(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 120))
        assertFalse(PipWindow.focused)
    }

    private fun press(code: Int) { key(code, down = true); key(code, down = false) }

    @Test fun `a held Back puts the highlight on play-pause, with or without repeats`() {
        assertFalse(key(KeyEvent.KEYCODE_BACK, down = true))
        assertTrue(key(KeyEvent.KEYCODE_BACK, down = true, repeat = 1, heldMs = 400))
        assertTrue(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 700))
        assertTrue(PipWindow.focused)
        assertEquals(PipControl.PLAY_PAUSE, PipWindow.control)

        press(KeyEvent.KEYCODE_BACK)
        assertFalse(PipWindow.focused)
        key(KeyEvent.KEYCODE_BACK, down = true)
        assertTrue(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 700))
        assertTrue(PipWindow.focused)
    }

    @Test fun `letting go of the held Back does not leave again`() {
        key(KeyEvent.KEYCODE_BACK, down = true)
        PipWindow.focus() // the hold timer
        assertTrue(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 700))
        assertTrue(PipWindow.focused)
    }

    @Test fun `left and right step through the buttons and OK presses one`() {
        val done = mutableListOf<PipControl>()
        PipWindow.onControl = { done += it }
        PipWindow.focus()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        repeat(5) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        PipWindow.onControl = {}
        assertEquals(listOf(PipControl.PLAY_PAUSE, PipControl.EXPAND, PipControl.CLOSE), done)
    }

    @Test fun `no window, no keys taken, nor a press begun before it showed`() {
        PipWindow.onShowing(false)
        key(KeyEvent.KEYCODE_BACK, down = true)
        assertFalse(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 900))
        PipWindow.onShowing(true)
        assertFalse(key(KeyEvent.KEYCODE_BACK, down = false, heldMs = 900))
        assertFalse(PipWindow.focused)
    }

    @Test fun `the release of the OK that shrank the channel is not a click on Home`() {
        PipWindow.onShowing(false)
        PipWindow.swallowHeldOk()
        assertTrue(key(KeyEvent.KEYCODE_DPAD_CENTER, down = false))
        assertFalse(key(KeyEvent.KEYCODE_DPAD_CENTER, down = true))
        assertFalse(key(KeyEvent.KEYCODE_DPAD_CENTER, down = false))
    }

    @Test fun `moving goes one spot a press, Back returns to the buttons and OK to the page`() {
        PipWindow.focus()
        PipWindow.press(PipControl.MOVE)
        assertTrue(PipWindow.moving)
        val from = PipWindow.spot
        assertTrue(key(KeyEvent.KEYCODE_DPAD_UP, down = true))
        assertTrue(key(KeyEvent.KEYCODE_DPAD_UP, down = true, repeat = 1))
        assertEquals(from.moved(0, -1), PipWindow.spot)
        assertFalse(key(KeyEvent.KEYCODE_VOLUME_UP, down = true))
        press(KeyEvent.KEYCODE_BACK)
        assertFalse(PipWindow.moving)
        assertTrue(PipWindow.focused)
        PipWindow.press(PipControl.MOVE)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(PipWindow.focused)
    }
}
