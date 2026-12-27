package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A row fades where it runs past an edge, and never over the card resting at its start. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h200dp-land-mdpi", application = android.app.Application::class)
class ScrollEdgeFadeTest {
    @get:Rule val compose = createComposeRule()

    private val state = LazyListState()
    private lateinit var view: View

    /** White cards of 100 dp with 10 dp between them, 52 dp in, on black. */
    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) = compose.setContent {
        view = LocalView.current
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Box(Modifier.fillMaxWidth().background(Color.Black)) {
                LazyRow(
                    Modifier.fillMaxWidth().rowEdgeFade(state, 52.dp),
                    state = state,
                    contentPadding = PaddingValues(horizontal = 52.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) { items(8) { Box(Modifier.size(100.dp).background(Color.White)) } }
            }
        }
    }

    private fun scrollTo(index: Int): Bitmap {
        compose.runOnIdle { runBlocking { state.scrollToItem(index) } }
        compose.waitForIdle()
        return compose.runOnIdle { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) } }
    }

    private fun Bitmap.at(x: Int) = getPixel(x, 50) and 0xFF

    @Test
    fun `the card before fades away and the one at the start is untouched`() {
        show()
        val row = scrollTo(3)
        assertTrue("gone at the edge: ${row.at(1)}", row.at(1) < 20)
        assertTrue("half way: ${row.at(22)}", row.at(22) in 100..155)
        assertEquals("nothing on the card at the start", 255, row.at(52))
        assertTrue("fades at the other side too: ${row.at(398)}", row.at(398) < 20)
    }

    @Test
    fun `no fade on a side with nothing more`() {
        show()
        assertEquals(255, scrollTo(0).at(52))
        val end = scrollTo(7)
        assertEquals("the last card is whole", 255, end.at(347))
        assertEquals(255, end.at(248))
    }

    @Test
    fun `right to left it is the other way round`() {
        show(LayoutDirection.Rtl)
        val row = scrollTo(3)
        assertTrue(row.at(398) < 20)
        assertEquals(255, row.at(347))
    }
}
