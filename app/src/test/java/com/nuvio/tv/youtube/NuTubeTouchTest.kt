package com.nuvio.tv.youtube

import com.nuvio.tv.ui.screens.player.PlaybackTimelineState
import com.nuvio.tv.ui.screens.player.PlayerEvent
import com.nuvio.tv.ui.screens.player.PlayerUiState
import com.nuvio.tv.ui.screens.player.PlayerViewModel
import com.nuvio.tv.ui.screens.player.endHeldSpeed
import com.nuvio.tv.ui.screens.player.startHeldSpeed
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Holding OK or a finger on a nuTube video, and the taps that skip. */
@OptIn(ExperimentalCoroutinesApi::class)
class NuTubeTouchTest {
    private val state = MutableStateFlow(PlayerUiState(isPlaying = true))
    private val player = mockk<PlayerViewModel>(relaxed = true)
    private var pauses = 0

    @Before fun setUp() {
        mockkStatic("com.nuvio.tv.ui.screens.player.PlayerHeldSpeedKt")
        every { player.uiState } returns state
        every { player.playbackTimeline } returns MutableStateFlow(PlaybackTimelineState(duration = 600_000L))
        every { player.startHeldSpeed() } returns true
        every { player.endHeldSpeed() } returns Unit
    }

    @After fun tearDown() = unmockkStatic("com.nuvio.tv.ui.screens.player.PlayerHeldSpeedKt")

    private fun TestScope.touch() = NuTubeTouch(player, backgroundScope)

    @Test fun `a short press of OK pauses and never speeds up`() = runTest {
        val touch = touch()
        assertTrue(touch.okPressed(repeat = false))
        advanceTimeBy(200)
        assertTrue(touch.okReleased { pauses++ })
        advanceTimeBy(2_000)
        assertEquals(1, pauses)
        assertFalse(touch.fast)
        verify(exactly = 0) { player.startHeldSpeed() }
    }

    @Test fun `OK held speeds up until it's let go, without pausing`() = runTest {
        val touch = touch()
        touch.okPressed(repeat = false)
        advanceTimeBy(600)
        assertTrue(touch.fast)
        assertTrue(touch.okPressed(repeat = true))
        assertTrue(touch.okReleased { pauses++ })
        assertEquals(0, pauses)
        assertFalse(touch.fast)
        verify(exactly = 1) { player.endHeldSpeed() }
    }

    @Test fun `a paused video leaves OK to the player`() = runTest {
        state.value = PlayerUiState(isPlaying = false)
        val touch = touch()
        assertFalse(touch.okPressed(repeat = false))
        assertFalse(touch.okReleased { pauses++ })
        assertEquals(0, pauses)
    }

    @Test fun `each tap adds to the count, the other side starts again`() = runTest {
        val touch = touch()
        touch.skip(forward = true); touch.skip(forward = true)
        assertEquals(20, touch.skipped)
        touch.skip(forward = false)
        assertEquals(-10, touch.skipped)
        verify(exactly = 2) { player.onEvent(PlayerEvent.OnSeekBy(10_000L)) }
        verify(exactly = 1) { player.onEvent(PlayerEvent.OnSeekBy(-10_000L)) }
        advanceTimeBy(1_000)
        assertNull(touch.skipped)
    }
}
