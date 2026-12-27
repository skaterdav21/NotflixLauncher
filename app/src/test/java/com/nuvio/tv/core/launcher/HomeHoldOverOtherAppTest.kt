package com.nuvio.tv.core.launcher

import android.app.Application
import android.view.KeyEvent
import com.nuvio.tv.MainActivity
import com.nuvio.tv.ui.screens.home.GearPanelActivity
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The Home button with another app in front, as the accessibility service sees it (Nuvio is not resumed here). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeHoldOverOtherAppTest {
    private val app = RuntimeEnvironment.getApplication()
    private lateinit var service: LauncherAccessibilityService

    @Before
    fun setUp() {
        LauncherSetup.allowAccessibilityFallback(app)
        val store = mockk<ButtonMappingDataStore>(relaxed = true) { every { state } returns flowOf(ButtonMapperPersistedState()) }
        // Registers itself as the instance the service asks.
        ButtonKeyEventHandler(ButtonMappingRepository(store), mockk(relaxed = true), mockk(relaxed = true))
        service = Robolectric.buildService(LauncherAccessibilityService::class.java).create().get()
    }

    private fun home(action: Int, at: Long): Boolean {
        val onKeyEvent = LauncherAccessibilityService::class.java.getDeclaredMethod("onKeyEvent", KeyEvent::class.java)
        onKeyEvent.isAccessible = true
        return onKeyEvent.invoke(service, KeyEvent(at, at, action, KeyEvent.KEYCODE_HOME, 0)) as Boolean
    }

    private fun started(): String? = shadowOf(app).nextStartedActivity?.component?.className

    @Test
    fun `holding Home opens the gear panel and letting go does nothing more`() {
        assertEquals(true, home(KeyEvent.ACTION_DOWN, 1_000))
        assertNull(started())
        ShadowLooper.idleMainLooper(700, TimeUnit.MILLISECONDS)
        assertEquals(GearPanelActivity::class.java.name, started())
        assertEquals(true, home(KeyEvent.ACTION_UP, 1_800))
        assertNull(started())
    }

    @Test
    fun `a short press opens Home and no gear panel follows`() {
        home(KeyEvent.ACTION_DOWN, 1_000)
        home(KeyEvent.ACTION_UP, 1_100)
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(true, intent.getBooleanExtra(LauncherHomeRequest.EXTRA_GO_HOME, false))
        assertEquals(1_100L, intent.getLongExtra(LauncherHomeRequest.EXTRA_HOME_PRESS_UPTIME_MS, 0))
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertNull(started())
        ShadowLooper.idleMainLooper(5_000, TimeUnit.MILLISECONDS)
        var next = shadowOf(app).nextStartedActivity
        while (next != null) {
            assertEquals(MainActivity::class.java.name, next.component?.className)
            next = shadowOf(app).nextStartedActivity
        }
    }
}
