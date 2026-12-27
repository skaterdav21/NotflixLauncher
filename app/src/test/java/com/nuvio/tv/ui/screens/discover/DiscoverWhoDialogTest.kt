package com.nuvio.tv.ui.screens.discover

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Who is watching" on Discover, with the remote. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class DiscoverWhoDialogTest {
    @get:Rule val compose = createComposeRule()

    private var others by mutableStateOf(emptySet<Int>())
    private var family by mutableStateOf(false)
    private var closed = false

    private fun show(count: Int, kids: Boolean = false) {
        asTelevision()
        val profiles = (1..count).map { UserProfile(it, "Person $it", "#336699") }
        compose.setContent {
            NuvioTheme {
                DiscoverWhoDialog(
                    others, family, kids, profiles, emptyMap(), activeId = 1,
                    onProfile = { others = if (it.id in others) others - it.id else others + it.id },
                    onFamily = { family = !family }, onDismiss = { closed = true }
                )
            }
        }
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun focused(text: String) = compose.onNode(hasText(text) and isFocused()).assertIsFocused()

    @Test
    fun `one profile picks Family night or Just me, and OK closes`() {
        show(1)
        focused("Just me")
        press(Key.DirectionDown)
        focused("Family night")
        press(Key.DirectionCenter)
        assertTrue(family && closed)
    }

    @Test
    fun `one profile on Family night goes back to Just me`() {
        family = true
        show(1)
        focused("Family night")
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        assertTrue(!family && closed)
    }

    @Test
    fun `picking what is already on only closes`() {
        show(1)
        press(Key.DirectionCenter)
        assertTrue(!family && closed)
    }

    @Test
    fun `with more profiles the remote passes over you, and Done closes`() {
        show(3)
        focused("Person 2")
        press(Key.DirectionUp)
        focused("Person 2")
        press(Key.DirectionCenter)
        assertEquals(setOf(2), others)
        repeat(2) { press(Key.DirectionDown) }
        focused("Family night")
        press(Key.DirectionCenter)
        assertTrue(family)
        assertFalse(closed)
        press(Key.DirectionDown)
        focused("Done")
        press(Key.DirectionCenter)
        assertTrue(closed)
    }

    @Test
    fun `a kids profile on its own has only Family night`() {
        show(1, kids = true)
        focused("Family night")
        press(Key.DirectionUp)
        focused("Family night")
    }

    @Test fun `nothing is cut off with one profile`() { show(1); compose.assertNothingCutOff { compose.waitForIdle() } }
    @Test fun `nothing is cut off with every profile there can be`() { show(6); compose.assertNothingCutOff { compose.waitForIdle() } }
}
