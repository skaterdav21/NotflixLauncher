package com.nuvio.tv.ui.util

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.tv.material3.Button
import com.nuvio.tv.ui.screens.detail.PlayButton
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Holding a title's Play opens its sources without also picking one. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class IgnoreHeldSelectTest {
    @get:Rule val compose = createComposeRule()
    private var played = 0
    private var picked = 0
    private var sources by mutableStateOf(false)

    private fun show() {
        compose.setContent {
            NuvioTheme {
                val focus = remember(sources) { FocusRequester() }
                LaunchedEffect(sources) { focus.requestFocus() }
                if (sources) Box(Modifier.ignoreHeldSelect()) {
                    Button(onClick = { picked++ }, modifier = Modifier.focusRequester(focus)) { Text("Source") }
                } else {
                    PlayButton(text = "Play", onClick = { played++ }, onLongPress = { sources = true }, focusRequester = focus)
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a press plays`() {
        show()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, played); assertEquals(false, sources) }
    }

    @Test
    fun `a hold opens the sources and picks nothing until the next press`() {
        show()
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(1_500) }
        compose.runOnIdle { assertEquals(true, sources) }
        compose.onRoot().performKeyInput { advanceEventTime(1_000); keyUp(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(0, played); assertEquals(0, picked) }
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, picked) }
    }
}
