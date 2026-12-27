package com.nuvio.tv.livetv.mui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.unit.dp
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.ui.GuidePresentation
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Hold Left for Groups in the guide: a tap of Left opens the side menu, a hold the group list. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideHoldLeftTest {
    @get:Rule val compose = createComposeRule()

    private var menus = 0

    private fun guide(settings: LiveTvSettings, catchup: Boolean = false) {
        val now = System.currentTimeMillis()
        val channels = (1..6).map {
            LiveChannel(
                key = "c$it", sourceId = "s", sourceName = "TV", name = "Channel $it", tvgId = null, tvgName = null, logo = null,
                groupId = "g", group = "News", number = it, url = "http://localhost/$it",
                catchup = if (catchup) CatchupInfo("default", null, 3) else null,
            )
        }
        val hour = 3_600_000L
        val programs = channels.associate { ch ->
            ch.key to (-6..6).map { EpgProgram(now - hour / 2 + it * hour, now + hour / 2 + it * hour, "Show $it") }
        }
        val vm = mockk<LiveTvViewModel>(relaxed = true)
        every { vm.settings } returns MutableStateFlow(settings.copy(showPosters = false))
        every { vm.userState } returns MutableStateFlow(LiveUserState())
        every { vm.programs } returns MutableStateFlow(programs)
        every { vm.guidePresentation } returns MutableStateFlow(GuidePresentation())
        every { vm.guideGeneration } returns MutableStateFlow(0)
        every { vm.collapsedPlaylists } returns MutableStateFlow(emptySet())
        every { vm.playlistNames } returns MutableStateFlow(emptyMap())
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalOpenSidebar provides { menus++ }) {
                    MuiScale {
                        MuiGuide(
                            vm = vm, channels = channels, programs = programs, loadingChannels = false, now = now, use24h = false,
                            playingKey = null, groupTitle = "News", groupId = "g", onWatch = {}, onWatchArchive = {},
                            onChannelMenu = {}, pickedDate = null, previewWidth = 300.dp,
                            groups = listOf(ChannelGroup("g", "News", 6), ChannelGroup("h", "Kids", 0)),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun left(ms: Long) {
        compose.onNode(isFocused()).performKeyInput {
            keyDown(Key.DirectionLeft)
            advanceEventTime(ms)
            keyUp(Key.DirectionLeft)
        }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    /** The group list is showing (its Search button is only there with it). */
    private fun groupsShown() = compose.onAllNodesWithText("Search…").fetchSemanticsNodes().isNotEmpty()

    @Test fun `off, a tap opens the groups`() {
        guide(LiveTvSettings(groupsOnHoldLeft = false))
        left(50)
        assertEquals(true to 0, groupsShown() to menus)
    }

    @Test fun `on, a tap opens the side menu and not the groups`() {
        guide(LiveTvSettings(groupsOnHoldLeft = true))
        left(50)
        assertEquals(false to 1, groupsShown() to menus)
    }

    @Test fun `on, a long hold opens the groups and goes no further`() {
        guide(LiveTvSettings(groupsOnHoldLeft = true))
        left(2_000)
        assertEquals(true to 0, groupsShown() to menus)
        // The rest of the hold didn't move the highlight on from the group: Left goes up to Search first.
        left(50)
        assertEquals(true to 0, groupsShown() to menus)
    }

    @Test fun `on, catch-up channels do the same`() {
        guide(LiveTvSettings(groupsOnHoldLeft = true), catchup = true)
        left(50)
        assertEquals(false to 1, groupsShown() to menus)
        left(2_000)
        assertEquals(true to 1, groupsShown() to menus)
    }
}
