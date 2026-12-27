package com.nuvio.tv.ui.screens.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioSkins
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.SkinParts
import com.nuvio.tv.ui.theme.SkinSpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page with every shared part, in every theme and in one that isn't in the app (docs/THEMES.md). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSamplePageTest {
    @get:Rule val compose = createComposeRule()

    private fun check(id: AppSkin, spec: (AppSkin) -> SkinSpec = NuvioSkins::spec) {
        compose.mainClock.autoAdvance = false // The spinner never stops
        compose.setContent { NuvioTheme { ThemeSamplePage({}, id, spec) } }
        compose.assertNothingCutOff { compose.mainClock.advanceTimeBy(600) }
    }

    @Test fun `nothing is cut off in Classic`() = check(AppSkin.CLASSIC)

    @Test fun `nothing is cut off in Glass`() = check(AppSkin.GLASS)

    @Test fun `nothing is cut off in Material`() = check(AppSkin.MATERIAL)

    @Test
    fun `a trial theme with other corners and growth needs no page changed`() =
        check(AppSkin.CLASSIC) { SkinSpec(parts = SkinParts(controlCorner = 6.dp, rowCorner = 4.dp, fieldCorner = 4.dp, overlayCorner = 0.dp, tileRing = 3.dp, tileLift = 1f, buttonLift = 1f, panelRoom = 16.dp, menuGap = 6.dp)) }

    @Test
    fun `picking a theme here shows it`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { ThemeSamplePage({}, AppSkin.CLASSIC) } }
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Material").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle() // The pick is noticed, then drawn
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithText("Material").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xhdpi")
    fun `it fits an upright phone`() {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { ThemeSamplePage({}, AppSkin.GLASS) } }
        compose.mainClock.advanceTimeBy(600)
        var part = 0
        compose.assertTapsFit {
            if (++part > 6) return@assertTapsFit false // Seven parts from top to bottom
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(part)
            compose.mainClock.advanceTimeBy(600)
            true
        }
    }
}
