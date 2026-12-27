package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared small parts, and the buttons beside each other (docs/THEME.md, "Shared parts"). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NuvioPartsTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { NuvioTheme { content() } }

    @Test
    fun `a message says why and its button works`() {
        var pressed = 0
        show { NuvioMessage("Couldn't load", "The server didn't answer.", Modifier.fillMaxSize(), action = "Retry", onAction = { pressed++ }) }
        compose.onNodeWithText("Couldn't load").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("The server didn't answer.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithText("Retry").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, pressed) }
    }

    @Test
    fun `the switch is one size, on or off`() {
        show { Row { NuvioSwitch(true, Modifier.testTag("on")); NuvioSwitch(false, Modifier.testTag("off")) } }
        for (tag in listOf("on", "off")) compose.onNodeWithTag(tag).assertWidthIsEqualTo(46.dp).assertHeightIsEqualTo(24.dp)
    }

    @Test
    fun `a drawn button keeps the bar's height, and an icon alone is named`() {
        show { Row { NuvioButtonLook("Guide", true, Modifier.testTag("word"), height = 30.dp); NuvioButtonLook(null, false, Modifier.testTag("icon"), icon = Icons.Default.Settings, height = 30.dp, spoken = "Settings") } }
        compose.onNodeWithTag("word").assertHeightIsEqualTo(30.dp)
        compose.onNodeWithTag("icon").assertWidthIsEqualTo(30.dp).assertHeightIsEqualTo(30.dp)
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test
    fun `buttons with long names never reach the one beside them`() {
        show {
            Column(Modifier.fillMaxSize().padding(48.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                    NuvioActionButton("Create Your Own Channel From These", {})
                    NuvioActionButton("Send It to Another Television", {})
                    NuvioRoundButton(Icons.Default.Settings, "Settings", {})
                }
            }
        }
        compose.assertNothingCutOff { compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }
    }

    @Test
    fun `a section heading keeps its size on a page laid out at another scale`() {
        show {
            Column {
                val screen = LocalDensity.current
                NuvioSectionHeading("Live", Modifier.testTag("plain"))
                CompositionLocalProvider(LocalNuvioDensity provides screen, LocalDensity provides Density(screen.density * 0.75f, screen.fontScale)) {
                    NuvioSectionHeading("Live", Modifier.testTag("scaled"))
                }
            }
        }
        fun size(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().size
        assertEquals(size("plain"), size("scaled"))
        compose.onAllNodesWithText("Live")[0].assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun `a list row is the same size with and without the highlight`() {
        show {
            Column {
                for (on in listOf(true, false)) Box(Modifier.testTag("row$on").nuvioRowLook(on).padding(NuvioTheme.spacing.md)) { NuvioGroupHeading("Row") }
            }
        }
        fun size(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().size
        assertEquals(size("rowtrue"), size("rowfalse"))
    }
}
