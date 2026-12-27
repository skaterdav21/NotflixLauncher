package com.nuvio.tv.mobile

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledAppsRepository
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.launcher.LauncherEntryPoint
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.calendar.CalendarRepository
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.ondemand.OnDemandRepository
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.ui.screens.settings.SideMenuSettingsContent
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.internal.GeneratedComponent
import dagger.hilt.internal.GeneratedComponentManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the menu page reads, made up. */
class MenuPageTestApp : Application(), GeneratedComponentManager<Any> {
    private val apps = mockk<InstalledAppsRepository>(relaxed = true) {
        every { pinned } returns MutableStateFlow(emptyList())
        every { labels } returns MutableStateFlow(emptyMap())
    }
    private val prefs = mockk<LiveTvPreferences>(relaxed = true) { every { settings } returns flowOf(LiveTvSettings()) }
    private val sports = mockk<SportsRepository>(relaxed = true) { every { settings } returns MutableStateFlow(SportsSettings()) }
    private val calendar = mockk<CalendarRepository>(relaxed = true) { every { follows } returns MutableStateFlow(emptyList()) }
    private val layout = mockk<LayoutPreferenceDataStore>(relaxed = true) { every { discoverLocation } returns flowOf(DiscoverLocation.IN_SEARCH) }
    private val onDemand = mockk<OnDemandRepository>(relaxed = true) { every { hasContent } returns MutableStateFlow(true) }
    private val component = mockk<GeneratedComponent>(moreInterfaces = arrayOf(CalendarEntryPoint::class, LauncherEntryPoint::class)) {
        every { (this@mockk as LauncherEntryPoint).installedAppsRepository() } returns apps
        every { (this@mockk as CalendarEntryPoint).liveTvPreferences() } returns prefs
        every { (this@mockk as CalendarEntryPoint).sportsRepository() } returns sports
        every { (this@mockk as CalendarEntryPoint).liveCalendarRepository() } returns calendar
        every { (this@mockk as CalendarEntryPoint).layoutPreferences() } returns layout
        every { (this@mockk as CalendarEntryPoint).onDemandRepository() } returns onDemand
    }

    override fun generatedComponent(): Any = component
}

/** Settings' Sidebar page on a phone, worded for touch, with room for the pages' names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = MenuPageTestApp::class, qualifiers = "w411dp-h891dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneMenuPageTest {
    @get:Rule val compose = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Before fun phone() { MobileMode.phoneDevice = true }

    @After fun clear() { MobileMode.phoneDevice = false }

    private fun show() {
        compose.setContent { NuvioTheme { Box(Modifier.fillMaxSize()) { SideMenuSettingsContent(essentialMode = true) } } }
        compose.waitForIdle()
    }

    @Test
    fun `an upright phone gets the choice to follow the launcher`() {
        show()
        compose.onNodeWithText(text(R.string.iptv_side_menu_menu_features)).assertExists()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithText(text(R.string.phone_same_menu)).assertExists()
        var part = 0
        compose.assertTapsFit {
            if (++part > 1) return@assertTapsFit false // The pages, then what the app starts on
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(part)
            compose.waitForIdle()
            true
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun `it fits a phone held sideways`() {
        show()
        var part = 0
        compose.assertTapsFit {
            if (++part > 2) return@assertTapsFit false // The pages, what the app starts on, the look
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(part)
            compose.waitForIdle()
            true
        }
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `on a TV nothing in the three groups is cut off`() {
        MobileMode.phoneDevice = false
        show()
        compose.onNodeWithText(text(R.string.iptv_side_menu_menu_features)).assertExists()
        assertEquals(0, compose.onAllNodesWithText(text(R.string.phone_same_menu)).fetchSemanticsNodes().size)
        for (group in 0..2) {
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(group)
            compose.assertNothingCutOff {
                compose.mainClock.advanceTimeBy(1_000)
                compose.waitForIdle()
            }
        }
    }
}
