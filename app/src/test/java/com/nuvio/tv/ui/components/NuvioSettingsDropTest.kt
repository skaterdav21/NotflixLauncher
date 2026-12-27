package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Where a page's settings panel drops down from. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-television-mdpi")
class NuvioSettingsDropTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the panel gets the place of the button just pressed, once`() {
        var opened = 0
        lateinit var button: SettingsButtonPlace
        compose.setContent {
            button = rememberSettingsButton { opened++ }
            Box(Modifier.offset(100.dp, 20.dp).then(button.modifier).size(40.dp))
        }
        compose.waitForIdle()
        assertNull("nothing was pressed yet", SettingsButtonPlace.take())
        button.onClick()
        assertEquals(1, opened)
        val pressed = SettingsButtonPlace.take()
        assertSame(button, pressed)
        assertEquals(Rect(100f, 20f, 140f, 60f), pressed!!.bounds)
        assertNull("a panel opened another way must not drop from it", SettingsButtonPlace.take())
    }

    @Test fun `a button with its name showing is taken by its round end`() {
        val wide = Rect(100f, 20f, 300f, 60f)
        assertEquals(Rect(260f, 20f, 300f, 60f), endCircle(wide, rtl = false))
        assertEquals(Rect(100f, 20f, 140f, 60f), endCircle(wide, rtl = true))
        val round = Rect(0f, 0f, 40f, 40f)
        assertEquals(round, endCircle(round, rtl = false))
    }

    /** A tablet's density that no gap comes out whole at: rounding must not put the buttons a pixel beside the page's. */
    @Test @Config(qualifiers = "w960dp-h600dp-land-340dpi")
    fun `the panel's copy of the buttons never leaves their place, opening or closing`() {
        val open = mutableStateOf(false)
        var page = Rect.Zero
        val copies = mutableSetOf<Rect>()
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                    Box(Modifier.padding(top = 13.dp, end = 21.dp).size(151.dp, 41.dp).onGloballyPositioned { page = Rect(it.positionOnScreen(), it.size.toSize()) })
                }
                if (open.value) NuvioMenuDropDown("Settings", MenuBar(page) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { copies += it.boundsInWindow() })
                }, onDismiss = { open.value = false }) { NuvioMenuRow("Autoplay", onClick = {}) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        fun frames(count: Int) = repeat(count) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
        open.value = true
        frames(30)
        assertEquals(setOf(page), copies)
        ShadowDialog.getLatestDialog().onBackPressed()
        frames(4)
        assertEquals("it shrinks back first", true, open.value)
        frames(30)
        assertEquals(false, open.value)
        assertEquals(setOf(page), copies)
    }
}
