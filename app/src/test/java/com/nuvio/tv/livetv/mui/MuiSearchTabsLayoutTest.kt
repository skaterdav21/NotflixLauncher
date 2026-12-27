package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.ui.SearchScope
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiSearchTabsLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `with every tab on, beside the side menu, every name and the settings button are in full view`() {
        val settings = LiveTvSettings(showInSidebar = true, onDemandEnabled = true)
        val model = MuiSearchModel("", settings, MuiSearchTab.EVERYTHING, tabsFor(settings), SearchScope(true, true, true), {}, {})
        compose.setContent {
            NuvioTheme {
                MuiTheme { MuiSearchTabs(model, FocusRequester(), null, null, FocusRequester(), {}, Modifier.padding(start = 72.dp)) }
            }
        }
        val app = RuntimeEnvironment.getApplication()
        val gear = compose.onNode(hasContentDescription(app.getString(R.string.muisearch_settings_title)), useUnmergedTree = true)
        gear.assertWidthIsEqualTo(20.dp)
        val gearLeft = gear.getUnclippedBoundsInRoot().left
        assertTrue(gear.getUnclippedBoundsInRoot().right < 960.dp)
        val music = compose.onNodeWithText(app.getString(R.string.music_nav_label)).getUnclippedBoundsInRoot()
        assertTrue("Music ends at ${music.right}, the button's icon starts at $gearLeft", music.right < gearLeft - 10.dp)
    }
}
