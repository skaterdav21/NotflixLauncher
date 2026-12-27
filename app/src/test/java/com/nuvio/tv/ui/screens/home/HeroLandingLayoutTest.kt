package com.nuvio.tv.ui.screens.home

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.allowHardware
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.StableList
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The real Modern Home under the full-screen hero: what of its first row is on screen. */
@OptIn(ExperimentalTestApi::class, DelicateCoilApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class HeroLandingLayoutTest(private val style: ContinueWatchingCardStyle) {
    @get:Rule val compose = createComposeRule()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun styles() = ContinueWatchingCardStyle.entries.map { arrayOf<Any>(it) }
    }

    private fun art(name: String, a: Int, b: Int): String {
        val file = File.createTempFile(name, ".png")
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        bmp.setPixels(IntArray(1280 * 720) { if ((it % 1280 / 80 + it / 1280 / 80) % 2 == 0) a else b }, 0, 1280, 0, 0, 1280, 720)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return "file://${file.path}"
    }
    private val heroArt = art("hero", 0xFF40C020.toInt(), 0xFF208010.toInt())

    private fun settle(times: Int = 12) = repeat(times) { compose.mainClock.advanceTimeBy(200); Thread.sleep(10); compose.waitForIdle() }

    private fun row(key: String, title: String, index: Int) = HeroCarouselRow(key, title, index, StableList(List(6) {
        val hero = HeroPreview("Show $it", null, null, null, yearText = null, imdbText = null, genres = StableList(), poster = null, backdrop = null, imageUrl = null)
        val progress = WatchProgress("$key$it", "series", "Show $it", null, null, null, "v$it", 1, 2, "Episode", 10, 100, 1)
        ModernCarouselItem("$key$it", "Show $it", null, null, hero, ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress)))
    }))

    private var opened: String? = null

    /** A text's place on screen, in dp. */
    private fun bounds(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true)[0].getUnclippedBoundsInRoot()

    private fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }

    @Test
    fun `the first row is whole under the hero, and after Down`() {
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(true)
        every { viewModel.settled } returns MutableStateFlow(true)
        every { viewModel.slides } returns MutableStateFlow(List(3) { AmbientSlide("$it", "Title $it", heroArt, null, listOf("Comedy"), itemId = "$it", apiType = "series", catalogName = "AI For You", year = "2019") })
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        val rows = StableList(listOf(row(MODERN_CONTINUE_WATCHING_ROW_KEY, "Continue Watching", 0), row(MODERN_UPCOMING_ROW_KEY, "Upcoming", 1), row(MODERN_YOUTUBE_ROW_KEY, "Videos", 2)))
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext<android.content.Context>()).allowHardware(false).build()) // pictures the test can draw
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme { CompositionLocalProvider(LocalContentFocusRequester provides remember { FocusRequester() }) {
                HeroLandingHost(onOpen = { _, _ -> opened = HeroBackdropState.consumeAndClear() }, scrollToTopTrigger = 0, viewModel = viewModel) {
                    ModernHomeContent(
                        uiState = HomeUiState(isLoading = false, continueWatchingCardStyle = style),
                        modernPresentation = ModernHomePresentationState(rows = rows),
                        focusState = HomeScreenFocusState(),
                        enrichingItemId = mutableStateOf(null),
                        enrichedPreviews = mutableStateOf(emptyMap()),
                        failedEnrichmentIds = mutableStateOf(emptySet()),
                        onNavigateToDetail = { _, _, _ -> },
                        onContinueWatchingClick = {},
                        onRequestTrailerPreview = { _, _, _, _ -> },
                        onLoadMoreCatalog = { _, _, _ -> },
                        onRemoveContinueWatching = { _, _, _, _ -> },
                        onSaveFocusState = { _, _, _, _, _, _, _, _ -> }
                    )
                }
            } }
        }
        settle(20)
        val title = bounds("Continue Watching")
        val play = bounds("Play")
        assertEquals("in line with the hero's text", bounds("Title 0").left.value, title.left.value, 0.6f)
        val tag = bounds("AI FOR YOU")
        val dots = compose.onNodeWithContentDescription("1 of 3", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("the catalog's name is over the dots, beside Play", tag.bottom <= dots.top && tag.left == dots.left && tag.left > play.right)
        assertEquals("both centred on Play", (play.top + play.bottom).value / 2, (tag.top + dots.bottom).value / 2, 1f)
        assertTrue("clear of Play: $play $title", title.top - play.bottom >= 40.dp)
        val rowBottom = compose.onAllNodes(isFocusable(), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.boundsInRoot }.filter { it.top / 2f > title.bottom.value - 1f && it.top / 2f < title.bottom.value + 20f }.maxOf { it.bottom / 2f }
        assertTrue("the whole card is on screen: $rowBottom", rowBottom in title.bottom.value + 60f..540f - 15f)

        // Down: the hero's text and the rows move by the same distance all the way.
        press(Key.DirectionDown)
        repeat(3) {
            compose.mainClock.advanceTimeBy(112)
            compose.waitForIdle()
            assertEquals((bounds("Play").top - play.top).value, (bounds("Continue Watching").top - title.top).value, 1f)
        }
        settle()
        val list = compose.onAllNodes(hasScrollToIndexAction(), useUnmergedTree = true).fetchSemanticsNodes().maxBy { it.size.height }.boundsInRoot.top / 2f
        assertTrue("the title is not cut off", bounds("Continue Watching").top.value >= list - 0.6f)
        press(Key.DirectionDown)
        settle()
        assertTrue("nor the next row's", bounds("Upcoming").top.value >= list - 0.6f)
        press(Key.DirectionUp)
        settle()
        press(Key.DirectionUp)
        settle()
        assertEquals(title.top.value, bounds("Continue Watching").top.value, 0.6f)

        // The page a title opens shows that title's picture while it loads, not the first row's.
        HeroBackdropState.update("first row's")
        press(Key.DirectionCenter)
        settle(2)
        assertEquals(heroArt, opened)
    }
}
