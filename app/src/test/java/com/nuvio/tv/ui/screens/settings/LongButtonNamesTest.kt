package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** The two pop-ups whose side-by-side buttons have long names: whole in the languages with the longest ones. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LongButtonNamesTest(private val language: String) {
    @get:Rule val compose = createComposeRule()

    private fun check(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("+$language")
        asTelevision()
        compose.setContent { NuvioTheme(content = content) }
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("No text on the pop-up", texts.size >= 3)
        val cut = texts.filter { node ->
            val layout = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layout)
            layout.any { it.hasVisualOverflow || (0 until it.lineCount).any(it::isLineEllipsized) }
        }.map { it.config[SemanticsProperties.Text].joinToString() }
        assertEquals("Cut off in $language", emptyList<String>(), cut)
    }

    @Test fun `switching to Essential`() = check { ExperienceModeConfirmationDialog(ExperienceMode.ESSENTIAL, {}, {}) }

    @Test fun `switching to Advanced`() = check { ExperienceModeConfirmationDialog(ExperienceMode.ADVANCED, {}, {}) }

    @Test fun `turning error reports off`() = check { SentrySettingsDialog(enabled = true, {}, {}) }

    @Test fun `turning error reports on`() = check { SentrySettingsDialog(enabled = false, {}, {}) }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "ar", "de", "el", "fr", "hu", "ru", "ta")
    }
}
