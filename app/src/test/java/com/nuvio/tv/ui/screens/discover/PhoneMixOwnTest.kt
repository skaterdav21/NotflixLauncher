package com.nuvio.tv.ui.screens.discover

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.nuvio.tv.core.discover.DiscoverMixDecade
import com.nuvio.tv.core.discover.DiscoverMixPreview
import com.nuvio.tv.core.discover.DiscoverMixRecipe
import com.nuvio.tv.core.discover.DiscoverWidened
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Create Your Own Channel on an upright phone: a row for each choice, which opens as a menu over its row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class PhoneMixOwnTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val touch = TabletPill(byFinger = true)

    @Before fun touchscreen() = touch.touch()

    private val picks = List(15) { DiscoverPick(it, true, "Show $it", null, null, released = "1995-01-01", rating = 8f, votes = 500, overview = "") }
    private val state = MutableStateFlow(DiscoverMixOwnState(preview = DiscoverMixPreview(picks, DiscoverWidened.VOTES, false), finding = false))
    private val model = mockk<DiscoverMixOwnViewModel>(relaxed = true).also { model ->
        every { model.state } returns state
        every { model.made } returns emptyFlow()
        every { model.change(any()) } answers { state.update { it.copy(recipe = firstArg<(DiscoverMixRecipe) -> DiscoverMixRecipe>()(it.recipe)) } }
    }

    private fun settle() = repeat(10) { compose.mainClock.advanceTimeBy(100); Thread.sleep(10); compose.waitForIdle() }

    private fun check(name: String) {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { DiscoverMixOwnScreen(onBack = {}, onMade = {}, viewModel = model) } }
        settle()
        touch.picture(compose, "own-$name")
        val row = compose.onNodeWithText("Decade").getUnclippedBoundsInRoot()
        compose.onNodeWithText("Start over").assertDoesNotExist()
        compose.onNodeWithText("Decade").performClick()
        settle()
        touch.picture(compose, "own-$name-menu")
        assertEquals("the page stays where it was", row, compose.onNodeWithText("Decade").getUnclippedBoundsInRoot())
        compose.onNodeWithText("90s").performClick()
        settle()
        assertEquals(DiscoverMixDecade.NINETIES, state.value.recipe.decade)
        touch.picture(compose, "own-$name-chosen")
        val wide = compose.onAllNodes(isRoot()).onLast().getUnclippedBoundsInRoot().right
        listOf("Create Channel", "Start over", "15 shows").forEach {
            val at = compose.onNodeWithText(it, substring = true).performScrollTo().getUnclippedBoundsInRoot()
            assertTrue("$it: $at", at.left.value >= 0 && at.right <= wide)
        }
    }

    @Test fun `each choice is a row that opens over itself`() = check("phone")

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `on a small phone`() = check("small")

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-xhdpi")
    fun `on a tablet held upright`() = check("tablet")
}
