package com.nuvio.tv

import org.junit.After
import io.mockk.unmockkAll
import io.mockk.mockkObject
import io.mockk.every
import com.nuvio.tv.ui.components.LaunchAnimationGpu
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.tv.ui.components.LaunchAnimationState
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

    @After fun tearDown() = unmockkAll()

    @Test
    fun `after the profile picker the animation plays to its end over Home, once per pick`() {
        mockkObject(LaunchAnimationGpu) // no graphics here
        every { LaunchAnimationGpu.surfaceSupported(any()) } returns false
        val played = mutableListOf<LaunchAnimationState>()
        var destination by mutableStateOf(StartupDestination.ProfileSelection)
        var loading by mutableStateOf(false)
        var covering = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                StartupSplashOverlay(
                    showSplash = loading,
                    startupDestination = destination,
                    splashBackground = SplashBackground(),
                    replay = { LaunchAnimationState(R.raw.splash, R.drawable.ic_splash_logo).also { played += it } },
                    onCovering = { covering = it },
                    onSplashHidden = {}
                )
            }
        }
        fun run(change: () -> Unit) { compose.runOnIdle(change); repeat(3) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(50) } }
        assertEquals(false, covering)
        run { destination = StartupDestination.Loading; loading = true }
        assertEquals(1 to true, played.size to covering)
        run { destination = StartupDestination.Home; loading = false; played[0].playing = true }
        assertEquals("Home is ready, the animation isn't done", true, covering)
        run { played[0].playing = false }
        assertEquals(false, covering)
        compose.mainClock.advanceTimeBy(1000)
        run { loading = true }
        assertEquals("not without the picker", 1, played.size)
    }
}
