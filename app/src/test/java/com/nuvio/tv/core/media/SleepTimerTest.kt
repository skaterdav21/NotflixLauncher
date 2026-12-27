package com.nuvio.tv.core.media

import android.app.AlarmManager
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SleepTimerTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var fired = 0

    @Before
    fun listen() {
        SleepTimer.set(context, null)
        scope.launch { SleepTimer.fired.collect { fired++ } }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun stop() {
        scope.cancel()
        SleepTimer.set(context, null)
    }

    private fun alarms() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms

    private fun pass(minutes: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(minutes))

    @Test
    fun `it goes off once when the time is up, then is off`() {
        SleepTimer.set(context, 15)
        val at = SystemClock.elapsedRealtime() + 15 * 60_000L
        assertEquals(at, alarms().single().triggerAtMs)
        pass(15)
        SleepTimer.onAlarm(context)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, fired)
        assertNull(SleepTimer.running(context).value)
        // Other players are paused both ways: the remote's Pause, and taking the sound.
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE), audio.dispatchedMediaKeyEvents.map { it.keyCode })
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, audio.lastAudioFocusRequest.durationHint)
        SleepTimer.onAlarm(context)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, fired)
    }

    @Test
    fun `a new length replaces the old one and off removes it`() {
        SleepTimer.set(context, 90)
        SleepTimer.set(context, 30)
        assertEquals(1, alarms().size)
        assertEquals(30, SleepTimer.running(context).value?.minutes)
        SleepTimer.set(context, null)
        assertEquals(0, alarms().size)
        assertNull(SleepTimer.running(context).value)
    }

    @Test
    fun `a TV that slept past the time does not pause what plays after it wakes`() {
        SleepTimer.set(context, 15)
        // Take the alarm away so it can arrive late, as it does after sleep.
        context.getSystemService(AlarmManager::class.java).cancel(alarms().single().operation!!)
        pass(60)
        SleepTimer.onAlarm(context)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, fired)
        assertNull(SleepTimer.running(context).value)
    }

    @Test
    fun `the last minute counts as one`() {
        assertEquals(15, SleepTimer.minutesLeft(15 * 60_000L, 0))
        assertEquals(15, SleepTimer.minutesLeft(15 * 60_000L, 1))
        assertEquals(14, SleepTimer.minutesLeft(15 * 60_000L, 60_000L))
        assertEquals(1, SleepTimer.minutesLeft(15 * 60_000L, 15 * 60_000L))
    }
}
