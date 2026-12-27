package com.nuvio.tv.mobile

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A press and hold on a card: only when it is meant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-420dpi", application = LayoutTestApp::class)
class MobileHoldTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var held = 0

    private fun press(ms: Long, by: Offset = Offset.Zero) {
        compose.onRoot().performTouchInput { down(center); if (by != Offset.Zero) moveBy(by); advanceEventTime(ms); up() }
        compose.waitForIdle()
    }

    @Test fun `a thumb resting on the way is not a hold`() {
        compose.setContent { Box(Modifier.fillMaxSize().mobileHold { held++ }) }
        press(HOLD_MS - 150)
        assertEquals(0, held)
        press(HOLD_MS + 200, by = Offset(0f, 120f))
        assertEquals("a swipe that stops before letting go", 0, held)
        press(HOLD_MS + 200)
        assertEquals("one on purpose", 1, held)
    }

    @Test fun `a finger that stops a moving list is not a hold`() {
        assertTrue(stopsAMovingList(movedAtMs = 1_000, downAtMs = 1_016))
        assertTrue(stopsAMovingList(movedAtMs = 1_000, downAtMs = 1_200))
        assertFalse(stopsAMovingList(movedAtMs = 1_000, downAtMs = 2_000))
        assertFalse("it never moved", stopsAMovingList(movedAtMs = 0, downAtMs = 100))
        val card = HoldMoved()
        card.placed(Offset(0f, 10f), 500)
        assertEquals("being put on the page is not moving", 0, card.at)
        card.placed(Offset(0f, 10f), 600)
        assertEquals(0, card.at)
        card.placed(Offset(0f, 4f), 700)
        assertEquals(700, card.at)
    }
}
