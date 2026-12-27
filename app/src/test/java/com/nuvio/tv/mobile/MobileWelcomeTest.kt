package com.nuvio.tv.mobile

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.nuvio.tv.ui.screens.account.AccountUiState
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first screen on a phone or tablet: a choice of signing in or not, by touch, and which devices get it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h360dp-land", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MobileWelcomeTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()

    private fun show(firstRun: Boolean, state: AccountUiState = AccountUiState(), emailLogin: Boolean = false) = compose.setContent {
        NuvioTheme { MobileWelcome(state, firstRun, emailLogin, { _, _ -> }, { calls += "link" }, {}, { calls += "cancel" }, { calls += "leave" }) }
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    @Test fun `the first run can be skipped with a tap`() {
        show(firstRun = true)
        button("Not Now, Just Use the App").performScrollTo().performClick()
        assertEquals(listOf("leave"), calls)
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land") fun `a tablet held sideways answers a tap`() {
        MobileMode.touchscreen = true
        try {
            show(firstRun = true)
            button("Sign In").performClick()
            button("Back").performScrollTo().performClick()
            button("Not Now, Just Use the App").performClick()
            assertEquals(listOf("link", "cancel", "leave"), calls)
        } finally {
            MobileMode.touchscreen = null
        }
    }

    @Test fun `Sign In asks for a code, never a password, and Back closes it again`() {
        show(firstRun = true, AccountUiState(qrLoginUserCode = "ABCD1234"))
        button("Sign In").performScrollTo().performClick()
        compose.onNodeWithText("ABCD1234").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Password").assertDoesNotExist()
        button("Open nuvio.tv/link").assertExists()
        button("Back").performScrollTo().performClick()
        button("Not Now, Just Use the App").assertExists()
        assertEquals(listOf("link", "cancel"), calls)
    }

    @Test fun `from Settings it opens on the code`() {
        show(firstRun = false)
        button("Back").performScrollTo().performClick()
        assertEquals(listOf("link", "leave"), calls)
    }

    @Test fun `Nuvio's page opens by itself, once, and the button opens it again`() {
        fun opened() = generateSequence { shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity }.map { it.dataString }.toList()
        show(firstRun = false, AccountUiState(qrLoginUserCode = "ABCD1234", qrLoginUrl = "https://example.com/link?code=ABCD1234"))
        compose.waitForIdle()
        assertEquals(listOf("https://example.com/link?code=ABCD1234"), opened())
        button("Open nuvio.tv/link").performScrollTo().performClick()
        assertEquals(1, opened().size)
    }

    @Test @Config(qualifiers = "el-w320dp-h640dp-port") fun `nothing on the code page is cut off on a small phone`() {
        show(firstRun = false, AccountUiState(qrLoginUserCode = "ABCD1234"))
        compose.assertTapsFit()
    }

    @Test fun `a failed sign-in says why and can be tried again`() {
        show(firstRun = false, AccountUiState(error = "No connection"))
        compose.onNodeWithText("No connection").performScrollTo().assertIsDisplayed()
        button("Retry").performScrollTo().performClick()
        assertEquals(listOf("link", "link"), calls)
    }

    @Test fun `only someone's own server asks for a password`() {
        show(firstRun = false, emailLogin = true)
        compose.onNodeWithText("Password").performScrollTo().assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun `phones and tablets are handheld, TVs and TV boxes are not`() {
        fun handheld(tv: Boolean, dp: Int, touch: Boolean) = MobileMode.isHandheld(tv, dp) { touch }
        assertTrue(handheld(tv = false, dp = 411, touch = true))
        assertTrue(handheld(tv = false, dp = 800, touch = true))
        assertFalse(handheld(tv = false, dp = 720, touch = false)) // a TV box on a tablet's Android
        assertFalse(handheld(tv = true, dp = 540, touch = true))
    }
}
