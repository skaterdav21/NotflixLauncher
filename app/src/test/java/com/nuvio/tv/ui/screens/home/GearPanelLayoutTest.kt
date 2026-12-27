package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.core.apps.InstalledAppsRepository
import com.nuvio.tv.core.apps.MenuApp
import com.nuvio.tv.core.media.NowPlayingInfo
import com.nuvio.tv.core.media.NowPlayingSource
import com.nuvio.tv.core.media.SleepTimer
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.launcher.LauncherEntryPoint
import com.nuvio.tv.launcher.NowPlayingControl
import com.nuvio.tv.launcher.NowPlayingControls
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import com.nuvio.tv.ui.components.AppMoveState
import com.nuvio.tv.ui.screens.settings.NowPlayingControlsDialog
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Stands in for the app's Hilt component, for composables that ask it for a store. */
class LayoutTestApp : android.app.Application(), dagger.hilt.internal.GeneratedComponentManager<Any> {
    private val component = object : HomeCardSizeEntryPoint, LauncherEntryPoint, dagger.hilt.internal.GeneratedComponent {
        override fun layoutPreferences() = mockk<LayoutPreferenceDataStore>(relaxed = true) { every { posterCardWidthDp } returns flowOf(126) }
        override fun installedAppsRepository() = mockk<InstalledAppsRepository>(relaxed = true)
    }
    override fun generatedComponent(): Any = component
}

/** Every button of the gear panel, its pinned row, Now Playing and their menus is in full view when highlighted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GearPanelLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val song = NowPlayingInfo(
        "com.nuvio.tv", "Nuvio", "The Longest Song Title Anyone Has Ever Recorded (Live)", "An Orchestra With A Very Long Name",
        null, true, true, true, NowPlayingSource.MUSIC, null, "abc123def45"
    )

    private fun check(content: @Composable () -> Unit) {
        compose.setContent { NuvioTheme { content() } }
        settle()
        compose.assertNothingCutOff { settle() }
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun apps(count: Int) = (1..count).map { MenuApp("p$it", "Application $it", Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888), false) }

    @Test
    fun `the panel with every tile`() {
        SleepTimer.set(context, 120)
        check {
            Box(Modifier.width(392.dp).fillMaxHeight()) {
                HomeQuickSettingsPanel(FocusRequester(), {}, {}, {}, {}, {}, {}, move = AppMoveState(), partyAvailable = true)
            }
        }
        SleepTimer.set(context, null)
    }

    @Test
    fun `pinned apps over two lines`() = check { Column(Modifier.width(392.dp).padding(16.dp)) { GearPinsRow(apps(8), null, {}, {}) } }

    @Test
    fun `the last used apps`() = check { Column(Modifier.width(392.dp).padding(20.dp)) { RecentAppsLine(apps(6), Modifier, {}, {}) } }

    @Test
    fun `the sleep timer menu`() = check { GearSleepTimerMenu({}, {}) }

    @Test
    fun `the Now Playing buttons setting`() = check { NowPlayingControlsDialog {} }

    @Test
    fun `Now Playing with all its buttons, in the panel and on Home`() {
        NowPlayingControls.setShown(context, NowPlayingControl.PREVIOUS, true)
        check {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.width(360.dp)) { GearNowPlayingTile(song, {}) }
                NowPlayingBar(song, NowPlayingBarSize.TOP_BAR, {})
            }
        }
        NowPlayingControls.setShown(context, NowPlayingControl.PREVIOUS, false)
    }
}
