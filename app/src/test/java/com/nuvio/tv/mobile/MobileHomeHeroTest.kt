package com.nuvio.tv.mobile

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.HeroCarouselRow
import com.nuvio.tv.ui.screens.home.HeroPreview
import com.nuvio.tv.ui.screens.home.HomeScreenFocusState
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.MODERN_CONTINUE_WATCHING_ROW_KEY
import com.nuvio.tv.ui.screens.home.ModernCarouselItem
import com.nuvio.tv.ui.screens.home.ModernHomeContent
import com.nuvio.tv.ui.screens.home.ModernHomePresentationState
import com.nuvio.tv.ui.screens.home.ModernPayload
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.StableList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real Home on an upright phone: its hero, and the rows under it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class MobileHomeHeroTest {
    @get:Rule val compose = createComposeRule()

    @Before fun touchscreen() { MobileMode.touchscreen = true }
    @After fun unknown() { MobileMode.touchscreen = null }

    private var opened: String? = null
    private val asked = mutableListOf<String>()
    private val names = listOf("The Shop Around the Corner", "Second Film", "Third Film")

    private fun film(i: Int) = HeroPreview(
        names[i], null, "What it is about", "Movie", yearText = "January 12, 1940", runtimeText = "1h 39min", imdbText = "8.0", ageRatingText = "NR",
        statusText = "Released", genres = StableList(listOf("Comedy")), poster = null, backdrop = null, imageUrl = null, discoverReason = "Because you like Christmas"
    )

    private fun rows() = StableList(listOf(
        HeroCarouselRow(MODERN_CONTINUE_WATCHING_ROW_KEY, "Continue Watching", 0, StableList(List(5) {
            val progress = WatchProgress("cw$it", "series", "Show $it", null, null, null, "v$it", 1, 2, "Episode", 10, 100, 1)
            ModernCarouselItem("cw$it", "Show $it", null, null, HeroPreview("Show $it", null, null, null, yearText = null, imdbText = null, genres = StableList(), poster = null, backdrop = null, imageUrl = null), ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress)))
        })),
        HeroCarouselRow("picked", "Picked for You - Discover", 1, StableList(names.indices.map { i ->
            val meta = MetaPreview("tt$i", ContentType.MOVIE, name = names[i], poster = null, posterShape = PosterShape.POSTER, background = null, logo = null, description = null, releaseInfo = "1940", imdbRating = 8f, genres = listOf("Comedy"))
            ModernCarouselItem("picked$i", names[i], null, null, film(i), ModernPayload.Catalog("picked$i", "tt$i", "movie", "", names[i], null, "movie"), meta)
        }), catalogId = "picked", addonId = "discover", apiType = "movie"),
    ))

    private fun settle(times: Int = 12) = repeat(times) { compose.mainClock.advanceTimeBy(60); Thread.sleep(25); compose.waitForIdle() }

    private fun home() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme { CompositionLocalProvider(LocalContentFocusRequester provides remember { FocusRequester() }) {
                ModernHomeContent(
                    uiState = HomeUiState(isLoading = false), modernPresentation = ModernHomePresentationState(rows = rows()),
                    focusState = HomeScreenFocusState(), enrichingItemId = mutableStateOf(null), enrichedPreviews = mutableStateOf(emptyMap()),
                    failedEnrichmentIds = mutableStateOf(names.indices.map { "tt$it" }.toSet()), onNavigateToDetail = { id, _, _ -> opened = id }, onContinueWatchingClick = {},
                    onRequestTrailerPreview = { _, _, _, _ -> }, onLoadMoreCatalog = { _, _, _ -> }, onRemoveContinueWatching = { _, _, _, _ -> },
                    onItemFocus = { asked += it.id }, onSaveFocusState = { _, _, _, _, _, _, _, _ -> }
                )
            } }
        }
        settle()
    }

    /** A text's place in the hero (the titles are in the row below too). The titles either side are ready but hidden, and not in the merged tree. */
    private fun at(text: String): DpRect = (compose.onAllNodesWithText(text).takeIf { it.fetchSemanticsNodes().isNotEmpty() } ?: compose.onAllNodesWithText(text, useUnmergedTree = true))[0].getUnclippedBoundsInRoot()

    private fun heroShows(name: String) = compose.onAllNodesWithText(name).fetchSemanticsNodes().any { it.boundsInRoot.top / 2 < at("View Details").top.value }

    private fun swipe(from: Offset, to: Offset) {
        compose.onRoot().performTouchInput { down(from); repeat(8) { moveBy((to - from) / 8f, 16) }; up() }
        settle()
    }

    @Test
    fun `everything in the hero is centred and stands above the rows`() {
        home()
        val rows = at("Continue Watching").top
        listOf(names[0], "Because you like Christmas", "View Details").forEach {
            val place = at(it)
            assertEquals("$it is centred", 411f / 2, (place.left + place.right).value / 2, 1.5f)
            assertTrue("$it is above the rows", place.bottom < rows)
        }
        assertTrue("the first catalog's row is on screen", at("Picked for You - Discover").bottom.value < 924f)
    }

    @Test
    fun `a finger turns the hero both ways, and an up or down drag moves the page`() {
        home()
        assertTrue(heroShows(names[0]))
        swipe(Offset(700f, 500f), Offset(300f, 500f))
        assertTrue("left: the next", heroShows(names[1]))
        assertEquals("its details are asked for", "tt1", asked.last())
        swipe(Offset(300f, 500f), Offset(700f, 500f))
        assertTrue("right: the one before", heroShows(names[0]))
        swipe(Offset(300f, 500f), Offset(700f, 500f))
        assertTrue("and round", heroShows(names[2]))
        val rows = at("Continue Watching").top
        swipe(Offset(400f, 800f), Offset(400f, 500f))
        assertTrue("the page follows an up drag", at("Continue Watching").top < rows)
        assertTrue("without turning the hero", heroShows(names[2]))
    }

    @Test
    fun `it moves on by itself, and View Details opens the title showing`() {
        home()
        repeat(6) { compose.mainClock.advanceTimeBy(1000); compose.waitForIdle() }
        assertTrue(heroShows(names[1]))
        val button = at("View Details")
        compose.onRoot().performTouchInput { val x = (button.left + button.right).toPx() / 2; val y = (button.top + button.bottom).toPx() / 2; down(Offset(x, y)); up() }
        settle()
        assertEquals("tt1", opened)
    }
}
