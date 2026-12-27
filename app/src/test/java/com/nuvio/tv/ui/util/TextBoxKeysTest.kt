package com.nuvio.tv.ui.util

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A text box and a remote Compose doesn't know as one (the test's keys come from no remote at all, like those). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class TextBoxKeysTest {
    @get:Rule val compose = createComposeRule()

    private var shown = 0
    private var text by mutableStateOf("Test")

    private fun show(keys: Boolean = true) {
        val box = FocusRequester()
        val keyboard = object : SoftwareKeyboardController {
            override fun show() { shown++ }
            override fun hide() = Unit
        }
        compose.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                NuvioTheme {
                    Column {
                        NuvioActionButton("Cancel", {}, Modifier.testTag("above"))
                        BasicTextField(
                            text,
                            { text = it },
                            Modifier.testTag("box").focusRequester(box).then(if (keys) Modifier.textBoxKeys() else Modifier),
                            singleLine = true
                        )
                        NuvioActionButton("Create", {}, Modifier.testTag("below"))
                    }
                }
            }
        }
        compose.runOnIdle { box.requestFocus(); shown = 0 }
    }

    private fun press(key: Key) = compose.onNodeWithTag("box").performKeyInput { pressKey(key) }

    @Test
    fun `Down and Up leave the box`() {
        show()
        press(Key.DirectionDown)
        compose.onNodeWithTag("below").assertIsFocused()
        compose.onNodeWithTag("below").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("box").assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithTag("above").assertIsFocused()
    }

    @Test
    fun `OK opens the keyboard again and types nothing`() {
        show()
        press(Key.DirectionCenter)
        compose.onNodeWithTag("box").assertIsFocused()
        compose.runOnIdle { assertEquals(1, shown); assertEquals("Test", text) }
    }

    /** What textBoxKeys is for. If this fails, Compose does it by itself now and textBoxKeys can go. */
    @Test
    fun `without it the box keeps the arrows`() {
        show(keys = false)
        press(Key.DirectionDown)
        compose.onNodeWithTag("box").assertIsFocused()
    }
}
