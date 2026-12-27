package com.nuvio.tv.livetv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.screens.home.HeroLanding
import com.nuvio.tv.ui.screens.home.HomeTopBarFocus
import com.nuvio.tv.ui.util.tryRequestFocus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Live TV drawer driven by the remote's keys, on a page laid out like a Home layout. */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land")
class LiveTvHomeDrawerTest {
    @get:Rule val compose = createComposeRule()

    private var focused = ""
    private val listState = LazyListState()

    @After
    fun tearDown() {
        HomeTopBarFocus.attached = false
        HeroLanding.attached = false
        LiveTvHomeDrawer.updateBannerShown = false
        LiveTvHomeDrawer.close()
    }

    @Composable
    private fun Card(name: String, modifier: Modifier = Modifier) =
        Box(modifier.size(120.dp, 100.dp).testTag(name).onFocusChanged { if (it.isFocused) focused = name }.focusable())

    /** [above]: rows (or a hero) over Continue Watching. [landing]: the full-screen hero is there to go up to. */
    @Composable
    private fun Home(above: List<String> = emptyList(), landing: Boolean = false, channels: Boolean = true) {
        val rows = above + listOf("cw", "row1", "row2", "row3", "row4", "row5")
        val content = remember { FocusRequester() }
        val firstChannel = remember { FocusRequester() }
        val lastChannel = remember { arrayOf(firstChannel) }
        val secondChannel = remember { FocusRequester() }
        Box(Modifier.fillMaxSize()) {
            LiveTvHomeDrawerHost(
                enabled = true,
                anchorTop = {
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.firstOrNull { it.key == "cw" }?.let { it.offset - info.viewportStartOffset }
                },
                rowAbove = { above.isNotEmpty() },
                focusRows = { content.tryRequestFocus() },
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(400.dp),
                row = {
                    DisposableEffect(Unit) {
                        LiveTvHomeDrawer.available = channels
                        LiveTvHomeDrawer.focusRow = { fromStart -> (if (fromStart) firstChannel else lastChannel[0]).tryRequestFocus() }
                        onDispose { LiveTvHomeDrawer.available = false; LiveTvHomeDrawer.focusRow = null }
                    }
                    Row(Modifier.padding(top = 20.dp)) {
                        Card("channel1", Modifier.focusRequester(firstChannel).onFocusChanged { if (it.isFocused) lastChannel[0] = firstChannel }
                            .focusProperties { canFocus = LiveTvHomeDrawer.open })
                        Card("channel2", Modifier.focusRequester(secondChannel).onFocusChanged { if (it.isFocused) lastChannel[0] = secondChannel }
                            .focusProperties { canFocus = LiveTvHomeDrawer.open })
                    }
                }
            ) { drawer ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides RowAtTop) {
                    LazyColumn(state = listState, modifier = drawer.fillMaxSize().focusRequester(content).focusRestorer()) {
                        items(rows, key = { it }) { name ->
                            Row(Modifier.height(200.dp).upOpensLiveTvDrawer { name == "cw" }.focusRestorer().focusGroup()) {
                                Card(name)
                                Card("$name-2")
                            }
                        }
                    }
                }
            }
            if (landing) {
                DisposableEffect(Unit) { HeroLanding.attached = true; onDispose { HeroLanding.attached = false } }
                Card("landing", Modifier.focusRequester(HeroLanding.requester))
            }
            DisposableEffect(Unit) { HomeTopBarFocus.attached = true; onDispose { HomeTopBarFocus.attached = false } }
            Row(
                Modifier.align(Alignment.TopEnd).focusRequester(HomeTopBarFocus.requester)
                    .onKeyEvent { it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown && HomeTopBarFocus.leaveDownward() }
                    .focusGroup()
            ) { Box(Modifier.size(40.dp).testTag("gear").onFocusChanged { if (it.isFocused) focused = "gear" }.focusable()) }
        }
    }

    private fun press(first: Key, second: Key? = null, third: Key? = null) = listOfNotNull(first, second, third).forEach { key ->
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun startOn(name: String) {
        compose.onNodeWithTag(name).fetchSemanticsNode().let { node ->
            compose.runOnUiThread { node.config[androidx.compose.ui.semantics.SemanticsActions.RequestFocus].action?.invoke() }
        }
        compose.waitForIdle()
        assertEquals(name, focused)
    }

    private fun assertClosedOn(name: String) {
        assertEquals(name, focused)
        assertFalse("the drawer closes", LiveTvHomeDrawer.open)
    }

    @Test
    fun `up opens it on the first channel and down goes back to the card you were on`() {
        compose.setContent { Home() }
        startOn("cw-2")
        press(Key.DirectionUp)
        assertEquals("channel1", focused)
        assertTrue(LiveTvHomeDrawer.open)
        press(Key.DirectionRight)
        assertEquals("channel2", focused)
        press(Key.DirectionDown)
        assertClosedOn("cw-2")
    }

    @Test
    fun `it opens every time, in and out quickly`() {
        compose.setContent { Home() }
        startOn("cw")
        compose.mainClock.autoAdvance = false // nothing is waited for: the keys land in the same frame
        repeat(10) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
            assertEquals("channel1", focused)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            assertClosedOn("cw")
        }
    }

    @Test
    fun `it opens after coming back up from far down the page`() {
        compose.setContent { Home() }
        startOn("cw")
        repeat(4) { press(Key.DirectionDown) }
        assertEquals("row4", focused)
        repeat(4) { press(Key.DirectionUp) }
        assertClosedOn("cw")
        press(Key.DirectionUp)
        assertEquals("channel1", focused)
    }

    @Test
    fun `opening moves the rows down without scrolling the page`() {
        compose.setContent { Home() }
        startOn("cw")
        val before = compose.onNodeWithTag("cw").getUnclippedBoundsInRoot().top
        press(Key.DirectionUp)
        assertEquals(120f, (compose.onNodeWithTag("cw").getUnclippedBoundsInRoot().top - before).value, 1f)
        assertEquals(before.value + 20f, compose.onNodeWithTag("channel1").getUnclippedBoundsInRoot().top.value, 1f)
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
        press(Key.DirectionDown)
        assertEquals(before.value, compose.onNodeWithTag("cw").getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test
    fun `up reaches the top bar, and down returns to the channel you were on`() {
        compose.setContent { Home() }
        startOn("cw")
        press(Key.DirectionUp, Key.DirectionRight, Key.DirectionUp)
        assertEquals("gear", focused)
        press(Key.DirectionDown)
        assertEquals("channel2", focused)
        press(Key.DirectionDown)
        assertClosedOn("cw")
    }

    @Test
    fun `up goes on to the full-screen hero and closes it`() {
        compose.setContent { Home(landing = true) }
        startOn("cw")
        press(Key.DirectionUp, Key.DirectionUp)
        assertClosedOn("landing")
    }

    @Test
    fun `up goes on to a hero in the page and down from it skips the drawer`() {
        compose.setContent { Home(above = listOf("hero")) }
        startOn("cw")
        press(Key.DirectionUp)
        assertEquals("channel1", focused)
        press(Key.DirectionUp)
        assertClosedOn("hero")
        press(Key.DirectionDown)
        assertClosedOn("cw")
    }

    @Test
    fun `it opens above Continue Watching moved down the page, and up leaves it for the row above`() {
        compose.setContent { Home(above = listOf("a", "b")) }
        startOn("a")
        press(Key.DirectionDown, Key.DirectionDown)
        assertEquals("cw", focused)
        press(Key.DirectionUp)
        assertEquals("channel1", focused)
        press(Key.DirectionUp)
        assertClosedOn("b")
    }

    @Test
    fun `without channels up goes straight past`() {
        compose.setContent { Home(landing = false, channels = false) }
        startOn("cw")
        press(Key.DirectionUp)
        assertClosedOn("gear")
    }

    /** As the layouts do: the highlighted row goes to the top of the page. */
    private object RowAtTop : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset
    }
}
