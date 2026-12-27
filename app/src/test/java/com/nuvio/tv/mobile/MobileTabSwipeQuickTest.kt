package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Swipes one straight after the other, on a page whose tabs take a moment to load (Live TV's groups). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class MobileTabSwipeQuickTest {
    @get:Rule val compose = createComposeRule()

    private var asked by mutableIntStateOf(4)
    private var shown by mutableIntStateOf(4)

    private fun page(loadMs: Long, count: Int = 9) {
        compose.setContent {
            LaunchedEffect(asked) { delay(loadMs); shown = asked }
            Box(Modifier.fillMaxSize().testTag("page").mobileTabSwipe(shown, count) { asked = it })
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun swipe(left: Boolean) {
        compose.onNodeWithTag("page").performTouchInput { if (left) swipeLeft(durationMillis = 200) else swipeRight(durationMillis = 200) }
        compose.mainClock.advanceTimeBy(48)
    }

    private fun rest(ms: Long = 2_500) = compose.mainClock.advanceTimeBy(ms)

    @Test fun `three on and two back, before any of them shows`() {
        page(loadMs = 1_000)
        repeat(3) { swipe(left = true) }
        rest()
        assertEquals(7, shown)
        repeat(2) { swipe(left = false) }
        rest()
        assertEquals(5, shown)
    }

    @Test fun `on and straight back is where it was`() {
        page(loadMs = 1_000)
        swipe(left = true)
        swipe(left = false)
        rest()
        assertEquals(4, shown)
    }

    @Test fun `no further than the last tab`() {
        page(loadMs = 1_000, count = 6)
        repeat(4) { swipe(left = true) }
        rest()
        assertEquals(5, shown)
    }

    @Test fun `a tab tapped in between counts`() {
        page(loadMs = 0)
        swipe(left = true)
        rest()
        asked = 1
        rest()
        swipe(left = true)
        rest()
        assertEquals(2, shown)
    }
}
