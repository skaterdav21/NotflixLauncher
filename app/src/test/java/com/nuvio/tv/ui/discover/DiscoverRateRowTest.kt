package com.nuvio.tv.ui.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The three thumbs in a title's long-press menu: side by side, every name whole. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-television-mdpi")
class DiscoverRateRowTest {
    @get:Rule val compose = createComposeRule()

    private fun check(vararg names: String) {
        compose.setContent {
            NuvioTheme { Box(Modifier.width(392.dp)) { DiscoverRateRow(DiscoverRating.LIKE, {}) } }
        }
        compose.waitForIdle()
        for (name in names) {
            val laid = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult].action!!(laid)
            val text = laid.single()
            assertFalse("$name is cut off", (0 until text.lineCount).any(text::isLineEllipsized))
        }
        val buttons = compose.onAllNodes(hasClickAction())
        buttons.assertCountEquals(3)
        assertEquals("one height", 1, buttons.fetchSemanticsNodes().map { it.size.height }.toSet().size)
    }

    @Test fun `in English`() = check("Not For Me", "I Like This", "Love This")

    @Test @Config(qualifiers = "de-w960dp-h540dp-land-television-mdpi")
    fun `in German`() = check("Nichts für mich", "Gefällt mir", "Liebe ich")
}
