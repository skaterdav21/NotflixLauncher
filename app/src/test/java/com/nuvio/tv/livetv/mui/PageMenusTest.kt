package com.nuvio.tv.livetv.mui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.livetv.calendar.MuiCalList
import com.nuvio.tv.livetv.calendar.MuiCalRow
import com.nuvio.tv.livetv.calendar.MuiCalSection
import com.nuvio.tv.livetv.calendar.MuiCalTabItem
import com.nuvio.tv.livetv.calendar.MuiCalendarChrome
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.ondemand.MuiProviderTitle
import com.nuvio.tv.livetv.ondemand.MuiTidyBody
import com.nuvio.tv.livetv.ondemand.MuiTidyHeader
import com.nuvio.tv.livetv.ondemand.OnDemandRepository
import com.nuvio.tv.livetv.ondemand.OnDemandSeeAll
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel
import com.nuvio.tv.livetv.ondemand.PlaylistPicker
import com.nuvio.tv.livetv.ondemand.VodInfo
import com.nuvio.tv.livetv.ondemand.VodItem
import com.nuvio.tv.livetv.ondemand.VodKind
import com.nuvio.tv.livetv.ondemand.VodSort
import com.nuvio.tv.livetv.ondemand.VodSortPicker
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.RegionButton
import com.nuvio.tv.livetv.sports.RegionDialog
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsChannelSort
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsStrings
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import com.nuvio.tv.livetv.ui.LiveTvUiState
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.ui.components.MenuButton
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.MenuPage
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-xhdpi"

/** The menus that drop down from a button on Live TV, Sports, the Calendar and On Demand, each on its own page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TV, application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
open class PageMenusTest {
    @get:Rule val compose = createComposeRule()
    private val page by lazy { MenuPage(compose) }
    protected open val language = "en"

    private fun text(@StringRes id: Int, vararg args: Any) = RuntimeEnvironment.getApplication().getString(id, *args)
    private val long = "The Long Way Home After Midnight, Live From the Old Harbour Hall"
    private val now = 1_750_000_000_000L

    private fun channel(i: Int) = LiveChannel(
        key = "c$i", sourceId = "p", sourceName = "Playlist", name = if (i == 2) long else "Channel $i", tvgId = null, tvgName = null, logo = null,
        groupId = "g", group = "News", number = i, url = "",
    )

    @Before fun sportsWords() = SportsStrings.init(RuntimeEnvironment.getApplication())

    @Test
    fun `live tv's tools`() {
        val channels = (1..9).map(::channel)
        val programs = channels.associate { c -> c.key to (0..5).map { EpgProgram(now + (it - 1) * 1_800_000L, now + it * 1_800_000L, "Show $it") } }
        val groups = listOf(ChannelGroup("g", "News", 9), ChannelGroup("h", "Kids", 0))
        val vm = mockk<LiveTvViewModel>(relaxed = true)
        every { vm.settings } returns MutableStateFlow(LiveTvSettings(showPosters = false, showPreview = false))
        every { vm.settingsLoaded } returns MutableStateFlow(true)
        every { vm.uiState } returns MutableStateFlow(LiveTvUiState(groups = groups, selectedGroupId = "g", channels = channels, allVisibleChannels = channels))
        every { vm.playbackState } returns MutableStateFlow(com.nuvio.tv.livetv.player.LivePlaybackState())
        every { vm.userState } returns MutableStateFlow(LiveUserState())
        every { vm.programs } returns MutableStateFlow(programs)
        every { vm.now } returns MutableStateFlow(now)
        every { vm.displayChannels } returns MutableStateFlow(channels)
        every { vm.pictureShapes } returns MutableStateFlow(emptyMap())
        every { vm.playlistNames } returns MutableStateFlow(emptyMap())
        every { vm.addonPlaylists } returns MutableStateFlow(emptyMap())
        every { vm.collapsedPlaylists } returns MutableStateFlow(emptySet())
        every { vm.guideGeneration } returns MutableStateFlow(0)
        every { vm.guidePresentation } returns MutableStateFlow(com.nuvio.tv.livetv.ui.GuidePresentation())
        every { vm.guideFilters } returns MutableStateFlow(com.nuvio.tv.livetv.model.GuideChannelFilters())
        every { vm.catchup } returns MutableStateFlow(null)
        every { vm.status } returns MutableStateFlow(com.nuvio.tv.livetv.data.LiveTvStatus(loadedOnce = true))
        every { vm.activeProfileId } returns MutableStateFlow(1)
        every { vm.session.currentGroupId } returns MutableStateFlow("g")
        every { vm.prefs.userState } returns MutableStateFlow(LiveUserState())
        every { vm.playback.videoFinished } returns MutableSharedFlow()
        every { vm.playback.player } returns null
        page.show { MuiTheme { MuiLiveTvScreen({}, {}, {}, {}, {}, viewModel = vm) } }
        page.check(text(R.string.mui_guide_tools), "$language live tv tools")
    }

    @Test
    fun `the day on Sports`() {
        page.show { MuiTheme { MuiScale {
            val row = remember { SportsRowState(RuntimeEnvironment.getApplication()) }
            Column(Modifier.fillMaxSize().muiScreenBackground().muiPageFrame()) {
                MuiSportsTopBar(SportsTab.EVENTS, remember { FocusRequester() }, false, "10:07 PM", null, {}, {}, {}, {}, {})
                Spacer(Modifier.height(12.dp))
                MuiSportsRow(Sport.entries, null, true, false, remember { FocusRequester() }, "Tomorrow", { row.pickingDay = true }, {}, {}, {}, {}, {}, {})
            }
            MuiSportsRowMenus(row, Sport.entries, 1, -7..14, { d -> if (d == 1) "Tomorrow" else "Wednesday, December ${10 + d}" }, {}, {}, {})
        } } }
        page.check("Tomorrow", "$language sports day")
    }

    private fun team(id: String, name: String) = Side(TeamInfo("basketball/nba", id, name, name, id.uppercase(), null, null, null, null), "88", "10-3", false, id == "h")

    private fun game(state: GameState) {
        val ev = SportsEvent("e", "basketball/nba", now, true, state, "A Game", null, "3rd · 4:12", team("a", "Minnesota Timberwolves"), team("h", "Oklahoma City Thunder"))
        val vm = mockk<SportsViewModel>(relaxed = true)
        every { vm.matches } returns MutableStateFlow(mapOf("e" to (1..12).map { ChannelMatch(channel(it), 100, MatchReason.ChannelName, null, null, false) }))
        every { vm.matching } returns MutableStateFlow(false)
        every { vm.follows } returns MutableStateFlow(SportsFollows())
        every { vm.settings } returns MutableStateFlow(SportsSettings(autoCheckChannels = false))
        every { vm.sportsWindow } returns MutableStateFlow(null)
        every { vm.hasChannels } returns MutableStateFlow(true)
        every { vm.channelChecks } returns MutableStateFlow(emptyMap())
        every { vm.probeBlockedByPlayback } returns MutableStateFlow(false)
        every { vm.recheckingChannels } returns MutableStateFlow(false)
        every { vm.liveSettings } returns MutableStateFlow(LiveTvSettings())
        every { vm.playlists } returns MutableStateFlow(emptyList())
        every { vm.recorded } returns MutableStateFlow(emptyList())
        every { vm.repo.settings } returns MutableStateFlow(SportsSettings())
        every { vm.repo._matches } returns MutableStateFlow(mapOf("e" to listOf(mockk())))
        every { vm.repo.scope } returns CoroutineScope(Job().apply { cancel() })
        every { vm.repo.findJobs } returns java.util.concurrent.ConcurrentHashMap()
        every { vm.repo.addonJobs } returns java.util.concurrent.ConcurrentHashMap()
        every { vm.repo.vodMatches } returns MutableStateFlow(emptyMap())
        every { vm.repo.videoMatches } returns MutableStateFlow(emptyMap())
        every { vm.repo.vodAddons } returns MutableStateFlow(emptyMap())
        every { vm.repo.suggestNuvioSports } returns MutableStateFlow(false)
        every { vm.repo.channelOrder } returns MutableStateFlow(SportsChannelSort())
        page.show { MuiTheme { MuiScale { MuiGamePage(vm, ev, now, false, false, {}, {}, {}, {}, {}) } } }
    }

    @Test
    fun `a game's Follow`() {
        game(GameState.LIVE)
        page.check(text(R.string.mui_follow), "$language game follow")
    }

    @Test
    fun `a game's Sort and Recheck`() {
        game(GameState.LIVE)
        page.check(text(R.string.msp_sort_recheck), "$language game sort")
    }

    @Test
    fun `the region of a game's channels`() {
        page.show {
            var open by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(top = 220.dp, end = 40.dp), horizontalArrangement = Arrangement.End) {
                MenuButton({ open = true }) { place, press -> RegionButton("UK", place, press) }
            }
            if (open) RegionDialog(listOf("UK", "UK", "US", "CA", "AU", "DE", "FR", "ES", "NL", null), "UK", { open = false }, { open = false })
        }
        page.check(text(R.string.iptv_sports_region_uk_short), "$language region")
    }

    @Test
    fun `the calendar's filter`() {
        page.show { MuiTheme { MuiScale {
            var open by remember { mutableStateOf(false) }
            val names = listOf(R.string.sportsui_all, R.string.iptv_calendar_prime_time, R.string.collections_editor_emoji_category_streaming, R.string.iptv_calendar_following)
            MuiCalendarChrome(
                viewsShown = true, view = "LIST", onView = {}, filter = stringResource(names[2]), onFilter = { open = true },
                tabs = listOf(R.string.calendar_upcoming, R.string.iptv_calendar_airing_today, R.string.iptv_calendar_following).mapIndexed { i, t -> MuiCalTabItem(stringResource(t), i == 1, null) {} },
                clock = "Thu, Dec 24 · 10:07 PM", note = null, onSettings = {},
            ) {
                MuiCalList(listOf(MuiCalSection(null, (1..8).map { MuiCalRow("k$it", "8:00 PM", null, "Show $it", "Season 1", null, onOpen = {}, onLong = {}) })), remember { FocusRequester() }, 0, null)
            }
            if (open) MuiMenu(title = stringResource(R.string.usenet_filters), items = names.mapIndexed { i, n -> MuiItem(stringResource(n), selected = i == 2) {} }, focusIndex = 2, onClose = { open = false })
        } } }
        page.check(text(R.string.collections_editor_emoji_category_streaming), "$language calendar filter")
    }

    private fun card(i: Int) = MetaPreview("m$i", ContentType.MOVIE, name = "Movie $i", poster = null, posterShape = PosterShape.POSTER, background = null, logo = null, description = null, releaseInfo = null, imdbRating = null, genres = emptyList())
    private fun row(name: String) = CatalogRow("a", "a", "a", "c", name, ContentType.MOVIE, items = (1..12).map(::card), hasMore = false)

    @Test
    fun `on demand's playlist`() {
        val choices = listOf("Playlist One", long, "Playlist Three").mapIndexed { i, n -> OnDemandViewModel.VodPlaylistChoice("p$i", n, "1,204 movies · 310 series", hidden = i == 2) }
        page.show { MuiTheme { MuiScale { Column(Modifier.fillMaxSize().muiScreenBackground().muiPageFrame(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            MuiTidyHeader({ PlaylistPicker(choices, "p0") {} }, true, true, {}, {}, {}, remember { FocusRequester() }, true, {}, {}, remember { FocusRequester() }, {})
            MuiTidyBody(listOf(row("Trending")), emptyList(), false, { false }, { null }, remember { FocusRequester() }, {}, {}, {}, {}, {}, { _, _ -> }, null)
        } } } }
        page.check("Playlist One", "$language od playlist")
    }

    @Test
    fun `a group's sort in See All`() {
        page.show {
            var open by remember { mutableStateOf(false) }
            OnDemandSeeAll(row("Action and Adventure"), PosterCardDefaults.Style, true, {}, {}, {}, {}, sortLabel = "A–Z", onSort = { open = true })
            if (open) VodSortPicker(stringResource(R.string.iptv_od_sort_title, "Action and Adventure"), VodSort.NAME_AZ, stringResource(R.string.iptv_od_sort_default, "A–Z"), {}, { open = false })
        }
        page.check(text(R.string.iptv_od_sort_button, "A–Z"), "$language od sort")
    }

    @Config(application = CopiesTestApp::class)
    @Test
    fun `a movie's copies`() {
        val item = VodItem("p", VodKind.MOVIE, "1", "A Movie", null, "c", "mkv", null, 2024, "7.8", 0)
        val vm = mockk<OnDemandViewModel>(relaxed = true)
        every { vm.settings } returns MutableStateFlow(LiveTvSettings(onDemandAddonPosters = false))
        coEvery { vm.repository.info(any()) } returns VodInfo("A plot that runs for a line or two, as they do.", null, null, "Drama", null, "1h 52m")
        coEvery { vm.repository.versions(any(), any()) } returns listOf("4K" to "Playlist One", "1080p" to long, "720p" to "").map { OnDemandRepository.Version(item, it.first, it.second) }
        page.show { Box(Modifier.fillMaxSize(), Alignment.Center) { MuiProviderTitle(item, vm, {}, { _, _, _, _, _, _, _ -> }, {}, {}, "Remove From Home") } }
        page.check(text(R.string.mui_od_playing_from), "$language od copies")
    }
}

/** The app for a movie's page, which asks it for the profile. */
class CopiesTestApp : android.app.Application(), dagger.hilt.internal.GeneratedComponentManager<Any> {
    private interface Component : LiveTvStartupEntryPoint, dagger.hilt.internal.GeneratedComponent
    private val component = mockk<Component>(relaxed = true) {
        every { profileManager().activeProfileReady } returns MutableStateFlow(true)
        every { profileManager().activeProfileId } returns MutableStateFlow(1)
    }
    override fun generatedComponent(): Any = component
}

/** The same in a language with long names. */
@Config(sdk = [34], qualifiers = "de-$TV", application = LayoutTestApp::class)
class PageMenusGermanTest : PageMenusTest() {
    override val language = "de"
}
