package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-port-mdpi", application = android.app.Application::class)
class MobileStatusBarRoomTest {
    @get:Rule val compose = createComposeRule()

    private var page = Rect.Zero
    private var content = Rect.Zero
    private var picture = Rect.Zero
    private var painted = 0f

    private fun show(room: Int) {
        compose.setContent {
            val top = with(LocalDensity.current) { room.toDp() }
            Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.boundsInRoot() }.padding(top = top)) {
                CompositionLocalProvider(LocalStatusBarRoom provides { room }) {
                    Box(Modifier.fillMaxSize().pageBackground(Modifier.onSizeChanged { painted = it.height.toFloat() })) {
                        Box(Modifier.fillMaxWidth().height(100.dp).behindStatusBar().onGloballyPositioned { picture = it.boundsInRoot() })
                        Box(Modifier.fillMaxSize().onGloballyPositioned { content = it.boundsInRoot() })
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the background and picture reach the top of the screen, the page stays clear of the clock`() {
        show(room = 40)
        assertEquals(page.height, painted, 0.5f)
        assertEquals(0f, picture.top, 0.5f)
        assertEquals(140f, picture.bottom, 0.5f)
        assertEquals(40f, content.top, 0.5f)
        assertEquals(page.bottom, content.bottom, 0.5f)
    }

    @Test
    fun `without a status bar nothing changes`() {
        show(room = 0)
        assertEquals(page.height, painted, 0.5f)
        assertEquals(Rect(0f, 0f, page.width, 100f), picture)
        assertEquals(page, content)
    }
}
