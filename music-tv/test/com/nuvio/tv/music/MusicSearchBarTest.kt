package com.nuvio.tv.music

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.NuTubeSearchState
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Music's Search, first in the top bar and driven with the remote as nuTube's is. */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicSearchBarTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }
    private val home = FocusRequester()
    private val search = NuTubeSearchState()
    private var back: OnBackPressedDispatcher? = null
    private val searched = mutableListOf<String>()

    @Before fun show() {
        asTelevision()
        compose.setContent {
            back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            NuvioTheme { MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote) {
                Column(Modifier.fillMaxSize().padding(8.dp)) {
                    MusicTopNavigation(
                        MusicTab.HOME, {}, MusicPlayerStore.State(), null, null, false, {}, {}, {}, {}, {}, {}, MusicBarButtons(), home,
                        search = search, suggestions = listOf("rainy day jazz", "ivy coast"), onSearch = { searched += it }
                    )
                    MusicButton("Card", onClick = {})
                }
            } } }
        }
        settle()
        compose.runOnUiThread { home.requestFocus() }
        settle()
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    private fun press(key: Key) {
        compose.onAllNodes(isFocused()).onFirst().performKeyInput { pressKey(key) }
        settle()
    }

    private fun button(text: String) = compose.onAllNodes(hasClickAction() and (hasText(text) or hasContentDescription(text))).onFirst()

    @Test fun `Up from the page lands on Home, and Left from there on Search`() {
        press(Key.DirectionDown)
        button("Card").assertIsFocused()
        press(Key.DirectionUp)
        button("Home").assertIsFocused()
        press(Key.DirectionLeft)
        button("Search").assertIsFocused()
    }

    @Test fun `recent searches show under the open box, and picking one searches for it`() {
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        // Only a real remote's arrows leave the text field, which takes the focus back from anything else while typing.
        compose.runOnUiThread { search.editing = false; search.firstSuggestion.requestFocus() }
        settle()
        button("rainy day jazz").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("rainy day jazz"), searched)
    }

    @Test fun `Back closes the box and returns to the magnifier`() {
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        compose.runOnUiThread { back!!.onBackPressed() }
        settle()
        assertEquals(false, search.shown)
        button("Search").assertIsFocused()
    }

    @Test fun `nothing in the bar is cut off`() = compose.assertNothingCutOff { settle() }
}
