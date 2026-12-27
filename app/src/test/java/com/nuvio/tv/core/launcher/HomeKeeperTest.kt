package com.nuvio.tv.core.launcher

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.BuildConfig
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Home opens after an update, on a TV the phone setup never paired with (nothing to repair over ADB). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeKeeperTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var home = STOCK
    private var overrideOn = false

    @Before fun setUp() {
        HomeKeeper.settleMs = 100
        HomeKeeper.takesEffectMs = 100
        mockkObject(LauncherSetup, LauncherAccessibilityService.Companion, AccessibilityWatchdog)
        every { LauncherSetup.homePackage(any()) } answers { home }
        every { LauncherSetup.homeWorks(any()) } answers { home == context.packageName || overrideOn }
        every { LauncherAccessibilityService.isServiceEnabled(any()) } answers { overrideOn }
        every { AccessibilityWatchdog.ensureEnabled(any()) } returns false
        LauncherSetup.preferences(context).edit().clear().commit()
        HomeKeeper.dismiss(context)
        LauncherSetup.preferences(context).edit().clear().commit()
    }

    @After fun tearDown() {
        HomeKeeper.settleMs = 8_000
        HomeKeeper.takesEffectMs = 8_000
        unmockkAll()
    }

    /** Runs the check to its end: it always leaves the version it looked at. */
    private fun check(): HomeKeeper.Problem? {
        val prefs = LauncherSetup.preferences(context)
        prefs.edit().putBoolean("home_check_pending", prefs.getBoolean("home_check_pending", false)).commit()
        val before = prefs.getLong("last_seen_version_code", -1)
        val done = java.util.concurrent.CountDownLatch(1)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            if (p.getLong("last_seen_version_code", -1) == BuildConfig.VERSION_CODE.toLong() && !p.getBoolean("home_check_pending", false)) done.countDown()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        HomeKeeper.start(context)
        val until = System.currentTimeMillis() + 40_000
        while (done.count > 0 && System.currentTimeMillis() < until) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(50)
            if (before == BuildConfig.VERSION_CODE.toLong() && !prefs.getBoolean("home_check_pending", false)) break
        }
        Thread.sleep(200)
        return HomeKeeper.problem.value
    }

    private fun updated() = LauncherSetup.preferences(context).edit().putLong("last_seen_version_code", 1L).commit()

    @Test fun `home lost in an update is offered back`() {
        overrideOn = true
        HomeKeeper.note(context)
        updated()
        overrideOn = false
        HomeKeeper.note(context) // the app is opened before the check has run
        assertEquals(HomeKeeper.Problem.LOST_AFTER_UPDATE, check())
    }

    @Test fun `an update that kept home says nothing`() {
        overrideOn = true
        HomeKeeper.note(context)
        updated()
        assertEquals(null, check())
    }

    @Test fun `someone who went back to the tv's launcher is left alone`() {
        overrideOn = true
        HomeKeeper.note(context)
        check()
        overrideOn = false
        HomeKeeper.note(context)
        HomeKeeper.markUpdated(context)
        assertEquals(null, check())
    }

    @Test fun `a setup screen on home is reported at any start`() {
        home = DeviceCommands.GOOGLE_TV_SETUP_FALLBACK
        assertEquals(HomeKeeper.Problem.SETUP_SCREEN_IS_HOME, check())
    }

    private companion object { const val STOCK = DeviceCommands.GOOGLE_TV_LAUNCHER }
}
