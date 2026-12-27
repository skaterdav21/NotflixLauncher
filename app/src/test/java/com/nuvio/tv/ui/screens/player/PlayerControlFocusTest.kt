package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Test

class PlayerControlFocusTest {
    private fun ok(action: Int, repeat: Int = 0) = mockk<KeyEvent> {
        every { keyCode } returns KeyEvent.KEYCODE_DPAD_CENTER
        every { this@mockk.action } returns action
        every { repeatCount } returns repeat
    }

    @Test fun okThatResumedWithHiddenControlsNeverReachesPlay() {
        val focus = PlayerControlFocus()
        assertFalse(focus.ownsConfirm(ok(KeyEvent.ACTION_DOWN)))
        focus.beginConfirm(KeyEvent.KEYCODE_DPAD_CENTER)
        focus.reset() // The controls coming up doesn't hand the press over.
        assertTrue(focus.ownsConfirm(ok(KeyEvent.ACTION_DOWN, repeat = 1)))
        assertTrue(focus.ownsConfirm(ok(KeyEvent.ACTION_UP)))
        // The next press is Play's own.
        assertFalse(focus.ownsConfirm(ok(KeyEvent.ACTION_DOWN)))
        assertFalse(focus.ownsConfirm(ok(KeyEvent.ACTION_UP)))
    }

    @Test fun aLostReleaseCannotSwallowTheNextOk() {
        val focus = PlayerControlFocus()
        focus.beginConfirm(KeyEvent.KEYCODE_DPAD_CENTER)
        assertFalse(focus.ownsConfirm(ok(KeyEvent.ACTION_DOWN)))
        assertFalse(focus.ownsConfirm(ok(KeyEvent.ACTION_UP)))
    }

    @Test fun menuBackOwnsOneReleaseAndDoesNotLeakToTheNextPanel() {
        val pending = PlayerControlFocus()
        pending.beginMenuBack(4)
        assertFalse(pending.finishMenuBack(111))
        // A platform Back callback closes More before the remote's release.
        pending.reset(preserveMenuBack = true)
        assertTrue(pending.finishMenuBack(4))
        assertFalse(pending.finishMenuBack(4))
        pending.beginMenuBack(4)
        pending.reset()
        assertFalse(pending.finishMenuBack(4))
    }

    @Test fun failedRequestCannotTrapTheNextPress() {
        val pending = PlayerControlFocus()
        pending.queue(true, 22)
        pending.stopWaiting()
        assertFalse(pending.awaitingFocus)
        assertNull(pending.takeDirection())
        assertTrue(pending.releaseArrow(22))
        assertFalse(pending.releaseArrow(22))
    }

    @Test fun onlyAttachedControlsCanTakeDirectionalInput() {
        val shown = PlayerUiState(showControls = true, showLoadingOverlay = false)
        assertTrue(shown.controlsVisible(false))
        assertFalse(shown.controlsVisible(true))
        assertFalse(shown.copy(showLoadingOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showAudioOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showSubtitleOverlay = true).controlsVisible(false))
        assertFalse(shown.copy(showSourcesPanel = true).controlsVisible(false))
        assertFalse(shown.copy(showControls = false).controlsVisible(false))
    }

    @Test fun pauseAndRightBeforeCompositionMovesOnce() {
        val pending = PlayerControlFocus()
        pending.queue(true, 22)
        pending.queue(true, 22)
        assertFalse(pending.releaseArrow(21))
        assertTrue(pending.releaseArrow(22))
        assertFalse(pending.releaseArrow(22))
        assertEquals(true, pending.takeDirection())
        assertNull(pending.takeDirection())
    }

    @Test fun closingMoreViaToggleDiffersFromBackAndDoesNotLeakToNextSession() {
        val pending = PlayerControlFocus()
        pending.keepToggle = true
        assertTrue(pending.consumeToggle())
        assertFalse(pending.consumeToggle())
        pending.queue(false)
        pending.keepToggle = true
        pending.reset()
        assertNull(pending.takeDirection())
        assertFalse(pending.consumeToggle())
    }
}
