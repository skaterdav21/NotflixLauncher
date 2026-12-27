package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.ui.components.CatalogRowSection
import com.nuvio.tv.ui.components.CollectionRowSection
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The tiles of Home's Classic and Grid layouts that aren't posters: See All and a collection's folders. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeRowTilesTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val tablet = TabletPill()

    private val pressed = mutableListOf<String>()
    private val folders = listOf(CollectionFolder("a", "Pixar", coverEmoji = "🎬"), CollectionFolder("b", "Studio Ghibli and friends"))

    @Before fun television() { asTelevision() }

    private fun show(content: @Composable () -> Unit) = compose.setContent { NuvioTheme { content() } }

    private fun settle() { compose.mainClock.advanceTimeBy(900); compose.waitForIdle() }

    private fun tile(text: String) = compose.onNode(hasClickAction() and (hasText(text) or hasAnyDescendant(hasText(text))))

    private fun ok(text: String) {
        tile(text).performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        tile(text).performKeyInput { pressKey(Key.DirectionCenter) }
        settle()
    }

    @Composable
    private fun ClassicRows() = Column(Modifier.padding(vertical = 24.dp)) {
        CatalogRowSection(
            CatalogRow("addon", "Addon", "https://example.com", "top", "Popular", ContentType.MOVIE, items = emptyList()),
            onItemClick = { _, _, _ -> }, onSeeAll = { pressed += "all" }
        )
        CollectionRowSection(Collection("c", "Studios", folders = folders), onFolderClick = { c, f -> pressed += "$c/$f" })
    }

    @Composable
    private fun Grid() = GridHomeContent(
        HomeUiState(
            continueWatchingEnabled = false,
            gridItems = listOf(
                GridItem.CollectionHeader("c", "Studios"),
                GridItem.CollectionFolder("c", "Studios", true, folders[0]),
                GridItem.CollectionFolder("c", "Studios", false, folders[1]),
                GridItem.SectionDivider("Popular", "top", "https://example.com", "addon", "movie"),
                GridItem.SeeAll("top", "addon", "https://example.com", "movie")
            )
        ),
        gridFocusState = HomeScreenFocusState(),
        onNavigateToDetail = { _, _, _ -> }, onContinueWatchingClick = {}, onContinueWatchingDetails = {},
        onNavigateToCatalogSeeAll = { _, _, _ -> pressed += "all" },
        onNavigateToFolderDetail = { c, f -> pressed += "$c/$f" },
        onRemoveContinueWatching = { _, _, _, _ -> },
        onSaveGridFocusState = { _, _, _ -> }
    )

    @Test
    fun `Classic's See All and folders take the remote`() {
        show { ClassicRows() }
        settle()
        ok("See All"); ok("Pixar"); ok("Studio Ghibli and friends")
        assertEquals(listOf("all", "c/a", "c/b"), pressed)
    }

    @Test
    fun `Grid's See All and folders take the remote`() {
        show { Grid() }
        settle()
        ok("Pixar"); ok("Studio Ghibli and friends"); ok("See All")
        assertEquals(listOf("c/a", "c/b", "all"), pressed)
    }

    @Test
    fun `nothing is cut off in Classic's rows`() {
        show { ClassicRows() }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    fun `nothing is cut off in the Grid`() {
        show { Grid() }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `on a tablet the Grid starts below the menu's pill`() {
        tablet.touch()
        show { tablet.Page { Grid() } }
        settle()
        tablet.assertClear(compose, "grid")
    }

    @Test
    fun `on a TV with Modern Sidebar the Grid starts below the menu's pill`() {
        show { tablet.Page { Grid() } }
        settle()
        tile("Pixar").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        tablet.assertClear(compose, "tv-grid")
    }

    @Composable
    private fun Classic() = ClassicHomeContent(
        HomeUiState(isLoading = false, continueWatchingEnabled = false, heroSectionEnabled = false, homeRows = List(4) { HomeRow.CollectionRow(Collection("c$it", "Studios $it", folders = folders)) }),
        com.nuvio.tv.ui.components.PosterCardDefaults.Style, HomeScreenFocusState(), emptyMap(), emptyMap(),
        onNavigateToDetail = { _, _, _ -> }, onContinueWatchingClick = {}, onContinueWatchingDetails = {},
        onNavigateToCatalogSeeAll = { _, _, _ -> }, onRemoveContinueWatching = { _, _, _, _ -> },
        onRequestTrailerPreview = {}, onSaveFocusState = { _, _, _, _, _, _, _, _ -> }
    )

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `on a tablet Classic starts below the menu's pill`() {
        tablet.touch()
        show { tablet.Page { Classic() } }
        settle()
        tablet.assertClear(compose, "classic")
    }

    @Test
    fun `on a TV with Modern Sidebar Classic starts below the menu's pill`() {
        show { tablet.Page { Classic() } }
        settle()
        tablet.assertClear(compose, "tv-classic")
        repeat(2) { row ->
            compose.onAllNodes(hasClickAction() and (hasText("Pixar") or hasAnyDescendant(hasText("Pixar"))))[row + 1].performSemanticsAction(SemanticsActions.RequestFocus)
            settle()
            tablet.picture(compose, "tv-classic-row${row + 1}")
            // The row scrolled away passes behind the pill; the highlighted row's title never rests there.
            val title = compose.onNodeWithText("Studios ${row + 1}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$title", title.top >= tablet.pill.bottom)
        }
    }
}
