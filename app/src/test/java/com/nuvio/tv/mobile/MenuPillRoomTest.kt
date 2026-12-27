package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverRatingEntry
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.livetv.mui.MuiScale
import com.nuvio.tv.livetv.mui.MuiTopLine
import com.nuvio.tv.livetv.ondemand.DownloadShowPage
import com.nuvio.tv.livetv.ondemand.DownloadedShow
import com.nuvio.tv.livetv.ondemand.VodDownload
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.record.LiveTvRecording
import com.nuvio.tv.livetv.record.RecordedShow
import com.nuvio.tv.livetv.record.RecordedShowPage
import com.nuvio.tv.ui.screens.settings.DiscoverThumbsPage
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.mui.muiPageFrame
import com.nuvio.tv.livetv.ondemand.OnDemandSeeAll
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.screens.apps.AppsScreen
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.screens.library.LibraryViewMode
import com.nuvio.tv.ui.screens.library.LibraryViewModeRow
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** A tablet held sideways: nothing of a page lies under the menu's pill, and its top row, Back button included, is level with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuPillRoomTest {
    @get:Rule(order = 0) val tablet = TabletPill()
    @get:Rule(order = 1) val compose = createComposeRule()

    /** A tablet, unless the test says it is a TV. */
    @Before fun touch() = tablet.touch()

    private fun show(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { content() } }
        settle()
    }
    private fun settle() = repeat(15) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }

    @Composable
    private fun Library() = Column(Modifier.fillMaxSize().padding(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.xl)) {
        LibraryViewModeRow(
            LibraryViewMode.entries, LibraryViewMode.Saved, remember { FocusRequester() }, {},
            trailing = { NuvioTab("Downloads", selected = false, onClick = {}) }, modifier = Modifier.besideMenuPill(NuvioTheme.spacing.xl)
        )
    }

    @Composable
    private fun Calendar() = MuiTheme {
        Column(Modifier.fillMaxSize().muiPageFrame()) { MuiTopLine(tabs = { NuvioTab("Saved", selected = true, onClick = {}) }, buttons = {}) }
    }

    @Test
    fun `Library's tabs`() {
        show { tablet.Page { Library() } }
        tablet.assertClear(compose, "library", top = "Saved")
    }

    @Test
    fun `On Demand's See All`() {
        show {
            tablet.Page {
                OnDemandSeeAll(
                    CatalogRow("a", "A", "https://example.com", "top", "Science Fiction and Fantasy", ContentType.MOVIE, items = emptyList()),
                    PosterCardDefaults.Style, true, {}, {}, {}, {}, sortLabel = "A-Z"
                )
            }
        }
        tablet.assertClear(compose, "see-all", top = "Science Fiction and Fantasy")
    }

    @Test
    fun `Apps, with and without the note of hidden ones`() {
        val apps = MutableStateFlow(List(20) { InstalledApp("app$it", "App $it", true) })
        val model = mockk<InstalledAppsViewModel>(relaxed = true) { every { pageApps } returns apps; every { this@mockk.apps } returns apps; coEvery { image(any(), any()) } returns null }
        show { tablet.Page { AppsScreen(model) } }
        tablet.assertClear(compose, "apps")
        apps.value = apps.value.map { it.copy(hiddenOnPage = it.packageName == "app1") }
        settle()
        tablet.assertClear(compose, "apps-note")
    }

    private lateinit var nav: NavHostController

    private fun opened(page: String, content: @Composable () -> Unit) {
        show {
            nav = rememberNavController()
            CompositionLocalProvider(LocalPhoneNav provides nav) {
                tablet.Page {
                    NavHost(nav, "home") {
                        listOf("home", "search").forEach { route -> mobilePage(route) { Box(Modifier.fillMaxSize()) } }
                        mobilePage(page) { content() }
                    }
                }
            }
        }
        compose.runOnUiThread { nav.navigate("search"); nav.navigate(page) }
        settle()
        tablet.assertClear(compose, "back-$page", top = "Saved")
        val back = compose.onNodeWithContentDescription("Back", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val tab = compose.onNodeWithText("Saved", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the tabs after Back: $back $tab", tab.left > back.right)
        assertEquals("level", tab.center.y, back.center.y, 3f)
    }

    @Test
    fun `Your Thumbs`() {
        val rated = List(6) { DiscoverRatingEntry(DiscoverTitle("tmdb:$it", "series", "Title $it", null), DiscoverRating.LOVE, 1L) }
        show {
            tablet.Page {
                Box(Modifier.fillMaxSize().padding(horizontal = discoverEdge(), vertical = discoverEdgeTall())) {
                    DiscoverThumbsPage(rated, { _, _ -> }, Modifier.besideMenuPill(discoverEdgeTall()))
                }
            }
        }
        tablet.assertClear(compose, "thumbs")
    }

    @Test
    fun `a show in Downloads`() {
        val episodes = List(6) { VodDownload("e$it", "Episode $it", VodDownloadStatus.COMPLETE, bytes = 900_000_000, show = "A Show With a Fairly Long Name", season = 1, episode = it + 1, episodeName = "Episode name $it", series = true) }
        show {
            tablet.Page { MuiTheme { MuiScale { DownloadShowPage(DownloadedShow("s", "A Show With a Fairly Long Name", "", null, episodes), "Playlist", {}, {}, {}, emptySet(), {}, {}, {}) } } }
        }
        tablet.assertClear(compose, "download-show")
    }

    @Test
    fun `a show in Recordings`() {
        val episodes = List(6) { LiveTvRecording("r$it", "k", "Channel", null, "A Show With a Fairly Long Name", episode = "S1 E${it + 1}", startedAtMs = 1L, stopAtMs = 2L, durationSec = 1800.0, sizeBytes = 900_000_000, dir = "/tmp") }
        show {
            tablet.Page {
                MuiTheme { MuiScale {
                    RecordedShowPage(
                        RecordedShow("s", "A Show With a Fairly Long Name", episodes), emptyMap(), resumeTick = 0, resumeOf = { null }, isWatched = { false },
                        onPlay = {}, onMenu = {}, onMarkAllWatched = {}, onMoveAll = {}, onDeleteAll = {}, onClose = {}, backdrop = ""
                    )
                } }
            }
        }
        tablet.assertClear(compose, "recording-show")
    }

    @Test
    fun `a page the pill never shows on leaves it no room, also while the page before still shows it`() {
        show {
            tablet.Page { CompositionLocalProvider(LocalPageHasPill provides false) { Library() } }
        }
        val tab = compose.onNodeWithText("Saved", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$tab", tab.left < 90f && tab.top > 30f)
        assertEquals(listOf(true, true, true, false, false, false),
            listOf(pillShowsOn("youtube", null), pillShowsOn("discover_mixes", "home"), pillShowsOn("recordings", "home"),
                pillShowsOn("recordings", "live_tv"), pillShowsOn("discover_taste", "home"), pillShowsOn("detail/{itemId}", "home")))
    }

    @Test fun `the Back button of a page opened from another stands beside the pill`() = opened("library") { Library() }

    @Test fun `and on the redesigned pages`() = opened("calendar") { Calendar() }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-mdpi")
    fun `upright, with the bottom bar and no pill, a row stays where it was`() {
        show { Library() }
        val tab = compose.onNodeWithText("Saved", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        tablet.picture(compose, "library-upright")
        assertTrue("$tab", tab.left < 90f && tab.top < 60f)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `Library on a TV with Modern Sidebar`() {
        television()
        show { tablet.Page { Library() } }
        tablet.assertClear(compose, "tv-library", top = "Saved")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `Apps on a TV with Modern Sidebar`() {
        television()
        val apps = MutableStateFlow(List(20) { InstalledApp("app$it", "App $it", true) })
        val model = mockk<InstalledAppsViewModel>(relaxed = true) { every { pageApps } returns apps; every { this@mockk.apps } returns apps; coEvery { image(any(), any()) } returns null }
        show { tablet.Page { AppsScreen(model) } }
        tablet.assertClear(compose, "tv-apps")
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `See All on a TV with Modern Sidebar`() {
        television()
        show {
            tablet.Page {
                OnDemandSeeAll(
                    CatalogRow("a", "A", "https://example.com", "top", "Science Fiction and Fantasy", ContentType.MOVIE, items = emptyList()),
                    PosterCardDefaults.Style, true, {}, {}, {}, {}, sortLabel = "A-Z"
                )
            }
        }
        tablet.assertClear(compose, "tv-see-all", top = "Science Fiction and Fantasy")
    }

    private fun television() {
        MobileMode.touchscreen = null
        asTelevision()
    }
}
