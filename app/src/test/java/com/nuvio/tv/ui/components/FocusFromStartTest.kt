package com.nuvio.tv.ui.components

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FocusFromStartTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `a highlight that came before the button listened is still seen, and goes when it moves on`() {
        val source = FocusFromStart()
        val usual = MutableInteractionSource()
        val focus = FocusInteraction.Focus()
        source.tryEmit(focus)
        usual.tryEmit(focus)
        var seen = false
        var usualSeen = false
        compose.setContent {
            seen = source.collectIsFocusedAsState().value
            usualSeen = usual.collectIsFocusedAsState().value
        }
        compose.runOnIdle { assertTrue(seen); assertFalse("the usual source misses it", usualSeen) }
        source.tryEmit(FocusInteraction.Unfocus(focus))
        compose.runOnIdle { assertFalse(seen) }
    }
}
