package com.nuvio.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.tv.ui.components.StartupDestination
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StartupSplashOverlayTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `after the profile picker the splash only stays until Home is ready`() {
        var destination by mutableStateOf(StartupDestination.ProfileSelection)
        var loading by mutableStateOf(false)
        var covering = false
        var hidden = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                StartupSplashOverlay(
                    showSplash = loading,
                    startupDestination = destination,
                    splashBackground = SplashBackground(),
                    onCovering = { covering = it },
                    onSplashHidden = { hidden++ }
                )
            }
        }
        fun run(change: () -> Unit) { compose.runOnIdle(change); repeat(3) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(50) } }
        assertEquals(false to 0, covering to hidden)
        run { destination = StartupDestination.Loading; loading = true }
        assertEquals(true, covering)
        run { destination = StartupDestination.Home; loading = false }
        assertEquals("nothing holds Home back once it is ready", false, covering)
        repeat(3) { compose.mainClock.advanceTimeBy(500); compose.waitForIdle() }
        assertEquals(1, hidden)
    }
}
