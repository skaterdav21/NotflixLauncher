package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.test.isFocused
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.livetv.home.LiveTvHomeDrawer
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The full-screen hero driven by the remote's keys. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
class HeroLandingKeysTest {
    @get:Rule val compose = createComposeRule()

    private var index = 0
    private var menuOpened = 0
    private var cardFocused = false

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle() // hands the state change to the next frame
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    @Test
    fun `right only goes on, and left opens the side menu from every title`() {
        val slides = List(3) { AmbientSlide("$it", "Title $it", "", null, emptyList(), itemId = "$it", apiType = "movie") }
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns MutableStateFlow(true)
        every { viewModel.slides } returns MutableStateFlow(slides)
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        every { viewModel.slideIndex = any() } answers { index = firstArg() }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalOpenSidebar provides { menuOpened++ }) {
                    HeroLandingHost(onOpen = { _, _ -> }, scrollToTopTrigger = 0, viewModel = viewModel) {
                        // A row left scrolled sideways: its first card hangs off the left edge.
                        Row(Modifier.offset(x = (-60).dp, y = 200.dp)) {
                            repeat(4) { Box(Modifier.size(120.dp).onFocusChanged { if (it.isFocused) cardFocused = true }.focusable()) }
                        }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        cardFocused = false

        press(Key.DirectionLeft)
        assertEquals(listOf(0, 1), listOf(index, menuOpened))
        for ((step, expected) in listOf(1, 2, 0).withIndex()) {
            press(Key.DirectionRight)
            assertEquals(expected, index)
            press(Key.DirectionLeft)
            assertEquals(listOf(expected, step + 2), listOf(index, menuOpened))
        }
        assertEquals(false, cardFocused)
    }

    @Test
    fun `right walks along the round buttons, which save and rate the title`() {
        val item = com.nuvio.tv.domain.model.MetaPreview(
            id = "0", type = com.nuvio.tv.domain.model.ContentType.MOVIE, name = "Title 0", poster = null,
            posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER, background = null, logo = null,
            description = null, releaseInfo = null, imdbRating = null, genres = emptyList()
        )
        val slides = List(2) { AmbientSlide("$it", "Title $it", "", null, emptyList(), itemId = "$it", apiType = "movie", item = item.copy(id = "$it")) }
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns MutableStateFlow(true)
        every { viewModel.slides } returns MutableStateFlow(slides)
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        every { viewModel.slideIndex = any() } answers { index = firstArg() }
        val opened = mutableListOf<String>()
        val saved = mutableListOf<String>()
        val rated = mutableListOf<Pair<String, DiscoverRating?>>()
        val actions = HeroTitleActions(
            inLibrary = { false },
            onToggleLibrary = { saved += it.id },
            rating = { null },
            onRate = { title, rating -> rated += title.id to rating },
            onShown = {}
        )
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalOpenSidebar provides { menuOpened++ }) {
                    HeroLandingHost(onOpen = { id, _ -> opened += id }, scrollToTopTrigger = 0, viewModel = viewModel, actions = actions) {}
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)

        press(Key.DirectionCenter)
        assertEquals(listOf("0"), opened)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("0"), saved)
        press(Key.DirectionRight)
        press(Key.DirectionCenter) // the three choices, on Like
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(listOf("0" to DiscoverRating.LOVE), rated)
        assertEquals(0, index)
        press(Key.DirectionRight)
        assertEquals(1, index)
        repeat(2) { press(Key.DirectionLeft) }
        assertEquals(0, menuOpened)
        press(Key.DirectionLeft)
        assertEquals(1, menuOpened)
        assertEquals(1, opened.size)

        // Moving off the choices closes them and carries on from Rate: left to Save, right to the next title.
        repeat(2) { press(Key.DirectionRight) }
        press(Key.DirectionCenter)
        repeat(2) { press(Key.DirectionLeft) } // from Like past the first choice
        press(Key.DirectionCenter)
        assertEquals(listOf("0", "1"), saved)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        val before = index
        repeat(2) { press(Key.DirectionRight) } // Love, then off the end
        assertEquals((before + 1) % 2, index)
        assertEquals("nothing rated by leaving", 1, rated.size)
    }

    @Test
    fun `the Live TV row opens under the hero's lower part`() {
        val slides = List(2) { AmbientSlide("$it", "Title $it", "", null, emptyList(), itemId = "$it", apiType = "movie") }
        val peek = HeroPeek().apply { heroOverDrawer = true }
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns MutableStateFlow(true)
        every { viewModel.slides } returns MutableStateFlow(slides)
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns peek
        val rows = FocusRequester()
        LiveTvHomeDrawer.available = true
        LiveTvHomeDrawer.heightPx = 100
        LiveTvHomeDrawer.focusRow = { true }
        try {
            compose.mainClock.autoAdvance = false
            compose.setContent {
                NuvioTheme {
                    CompositionLocalProvider(LocalContentFocusRequester provides rows) {
                        HeroLandingHost(onOpen = { _, _ -> }, scrollToTopTrigger = 0, viewModel = viewModel) {
                            Box(Modifier.size(50.dp).focusRequester(rows).focusable())
                        }
                    }
                }
            }
            compose.mainClock.advanceTimeBy(500)
            fun top() = compose.onAllNodesWithText("Title 0", useUnmergedTree = true)[0].fetchSemanticsNode().positionInRoot.y
            val landed = top()
            press(Key.DirectionDown)
            compose.mainClock.advanceTimeBy(1000)
            assertEquals("all the way past the hero", true, peek.pastHero())
            compose.runOnIdle { LiveTvHomeDrawer.openFromBelow() }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1000)
            assertEquals("up by the row's height only", landed - 100f, top(), 1f)
            assertEquals(false, peek.pastHero())
            assertEquals("the rows' own hero is gone", 0f, peek.rowsHeroAlpha(), 0.01f)
        } finally {
            LiveTvHomeDrawer.close()
            LiveTvHomeDrawer.available = false
            LiveTvHomeDrawer.heightPx = 0
            LiveTvHomeDrawer.focusRow = null
        }
    }

    @Test
    fun `the rows never have the highlight on the way to Play, at the start or on Home`() {
        val slides = MutableStateFlow(emptyList<AmbientSlide>())
        val settled = MutableStateFlow(false)
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns settled
        every { viewModel.slides } returns slides
        every { viewModel.landing } returns true
        var handled = 0
        every { viewModel.topHandled } answers { handled }
        every { viewModel.topHandled = any() } answers { handled = firstArg() }
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        val card = FocusRequester()
        val seen = mutableListOf<Boolean>()
        var trigger by mutableStateOf(0)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalContentFocusRequester provides card) {
                    HeroLandingHost(onOpen = { _, _ -> }, scrollToTopTrigger = trigger, viewModel = viewModel) {
                        // As Home does at the start and when Home is pressed: its first card asks for the highlight.
                        LaunchedEffect(trigger) { card.requestFocus() }
                        Box(Modifier.size(50.dp).focusRequester(card).onFocusChanged { seen += it.isFocused }.focusable())
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("waiting for the hero", false, true in seen)
        compose.runOnIdle {
            slides.value = List(3) { AmbientSlide("$it", "Title $it", "", null, emptyList(), itemId = "$it", apiType = "movie", catalogName = "New") }
            settled.value = true
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.onNode(isFocused()).assertExists()
        assertEquals(false, true in seen)
        compose.runOnIdle { trigger = 1 }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        assertEquals("Home on the hero", false, true in seen)
        press(Key.DirectionDown)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("Down reaches the card", true, seen.last())
        seen.clear()
        compose.runOnIdle { trigger = 2 }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1000)
        assertEquals("Home in the rows: once off the card, and not back", listOf(false), seen)
    }

    @Test
    fun `without a hero the rows get the highlight they were kept from`() {
        val settled = MutableStateFlow(false)
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns settled
        every { viewModel.slides } returns MutableStateFlow(emptyList())
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        val card = FocusRequester()
        var focused = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalContentFocusRequester provides card) {
                    HeroLandingHost(onOpen = { _, _ -> }, scrollToTopTrigger = 0, viewModel = viewModel) {
                        LaunchedEffect(Unit) { card.requestFocus() }
                        Box(Modifier.size(50.dp).focusRequester(card).onFocusChanged { focused = it.isFocused }.focusable())
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(300)
        assertEquals(false, focused)
        compose.runOnIdle { settled.value = true }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        assertEquals(true, focused)
    }
}
