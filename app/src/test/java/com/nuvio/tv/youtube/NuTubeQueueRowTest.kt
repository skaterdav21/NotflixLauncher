package com.nuvio.tv.youtube

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** By touch, the first video queued brings the queue's row into view when the page is at its top. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w400dp-h800dp-mdpi")
class NuTubeQueueRowTest {
    @get:Rule
    val compose = createComposeRule()

    private var queued by mutableStateOf(false)

    private fun placeAfterQueueing(start: Int): Int {
        val state = LazyGridState(start)
        compose.setContent {
            ShowNewQueue(queued, state)
            LazyVerticalGrid(GridCells.Fixed(1), state = state) {
                items(listOfNotNull("queue".takeIf { queued }) + List(12) { "row $it" }, key = { it }) { Box(Modifier.fillMaxWidth().height(200.dp)) }
            }
        }
        compose.runOnIdle { queued = true }
        compose.waitForIdle()
        return compose.runOnIdle { state.firstVisibleItemIndex }
    }

    @Test
    fun `at the top the new row shows`() = assertEquals(0, placeAfterQueueing(0))

    @Test
    fun `further down the page stays where it is`() = assertEquals(5, placeAfterQueueing(4))
}
