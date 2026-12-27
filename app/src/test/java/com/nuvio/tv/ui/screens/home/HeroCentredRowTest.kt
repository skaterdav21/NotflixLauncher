package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Layout › Center the First Row Under the Carousel. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", application = android.app.Application::class)
class HeroCentredRowTest {
    @get:Rule val compose = createComposeRule()
    private var scrolled by mutableFloatStateOf(0f)
    private var cards by mutableStateOf(3)
    private var centred by mutableStateOf(true)
    private var direction by mutableStateOf(LayoutDirection.Ltr)

    private fun left(card: Int): Float {
        compose.waitForIdle()
        return compose.onNodeWithTag("$card").getUnclippedBoundsInRoot().left.value
    }

    @Test
    fun `a short row is in the middle under the hero and slides to the left as the page scrolls`() {
        val peek = HeroPeek().apply { scrolled = { this@HeroCentredRowTest.scrolled } }
        compose.setContent {
            CompositionLocalProvider(LocalCentredRowPeek provides peek.takeIf { centred }, LocalLayoutDirection provides direction) {
                val list = rememberLazyListState()
                LazyRow(Modifier.fillMaxWidth().centredUnderHero(list), list, PaddingValues(horizontal = 52.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(cards) { Box(Modifier.size(100.dp).testTag("$it")) }
                }
            }
        }
        // Three cards and two gaps: 324 of 960.
        assertEquals(318f, left(0), 0.6f)
        scrolled = .5f
        assertEquals((318f + 52f) / 2, left(0), 0.6f)
        scrolled = 1f
        assertEquals(52f, left(0), 0.6f)

        scrolled = 0f
        direction = LayoutDirection.Rtl
        assertEquals("the middle from the right too", 318f + 224f, left(0), 0.6f)
        direction = LayoutDirection.Ltr
        cards = 12
        assertEquals("a row that fills the screen stays", 52f, left(0), 0.6f)
        cards = 3
        centred = false
        assertEquals("switched off", 52f, left(0), 0.6f)
    }
}
