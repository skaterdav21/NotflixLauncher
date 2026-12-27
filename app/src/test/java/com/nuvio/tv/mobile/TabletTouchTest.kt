package com.nuvio.tv.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.ModernSidebarScaffold
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.launcher.SidebarPageMenuRequest
import com.nuvio.tv.livetv.ui.LocalSideMenuFit
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.search.SearchInputField
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.HeroCarouselRow
import com.nuvio.tv.ui.screens.home.HeroLandingHost
import com.nuvio.tv.ui.screens.home.HeroLandingViewModel
import com.nuvio.tv.ui.screens.home.HeroPeek
import com.nuvio.tv.ui.screens.home.HeroPreview
import com.nuvio.tv.ui.screens.home.HomeQuickSettingsPanel
import com.nuvio.tv.ui.screens.home.HomeScreenFocusState
import com.nuvio.tv.ui.screens.home.HomeSidePanel
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.screens.home.MODERN_CONTINUE_WATCHING_ROW_KEY
import com.nuvio.tv.ui.screens.home.MODERN_UPCOMING_ROW_KEY
import com.nuvio.tv.ui.screens.home.MODERN_YOUTUBE_ROW_KEY
import com.nuvio.tv.ui.screens.home.ModernCarouselItem
import com.nuvio.tv.ui.screens.home.ModernHomeContent
import com.nuvio.tv.ui.screens.home.ModernHomePresentationState
import com.nuvio.tv.ui.screens.home.ModernPayload
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.StableList
import com.nuvio.tv.ui.util.quietTap
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** A tablet held sideways, used by finger only: the gear panel, the side menu and Home. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletTouchTest {
    @get:Rule(order = 0)
    val touchMode = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
                MobileMode.touchscreen = true
                try { base.evaluate() } finally { MobileMode.touchscreen = null; MobileMode.phoneDevice = false }
            }
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun settle(times: Int = 10) {
        compose.mainClock.autoAdvance = false
        repeat(times) { Thread.sleep(20); compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { NuvioTheme { content() } }
        settle(15)
    }

    /** Where [text] is on the screen. */
    private fun at(text: String): Offset = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot.center
    private fun shown(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
    private fun window(text: String? = null) = compose.onAllNodes(isRoot()).let { roots ->
        val nodes = roots.fetchSemanticsNodes()
        roots[if (text == null) 0 else nodes.indexOf(nodes.first { root -> compose.onAllNodes(hasText(text), true).fetchSemanticsNodes().any { it.root === root.root } })]
    }
    private fun tap(text: String) { val p = at(text); window(text).performTouchInput { click(p) }; settle() }
    private fun hold(text: String) { val p = at(text); window(text).performTouchInput { longClick(p, 900) }; settle() }
    private fun drag(from: Offset, to: Offset) { window().performTouchInput { swipe(from, to, 250) }; settle(15) }

    private fun picture(name: String) {
        val folder = System.getenv("TABLET_SHOTS") ?: return
        val root = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().root as ViewRootForTest
        compose.runOnUiThread {
            val view = root.view
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test
    fun `the gear panel's tiles take a tap and a press and hold`() {
        var cameras = 0
        var closed = 0
        show {
            Box(Modifier.fillMaxSize().quietTap { closed++ }) {
                HomeSidePanel { HomeQuickSettingsPanel(FocusRequester(), {}, { cameras++ }, {}, {}, {}, { closed++ }) }
            }
        }
        picture("gear")
        tap("Cameras")
        assertEquals("the tile under the finger", 1, cameras)
        assertEquals("the panel stays", 0, closed)
        hold("Cameras")
        assertEquals("holding isn't a tap", 1, cameras)
        assertTrue("its menu", shown("Move"))
        picture("gear-menu")
    }

    @Test
    fun `a tap beside the gear panel closes it`() {
        var closed = 0
        show { Box(Modifier.fillMaxSize().quietTap { closed++ }) { HomeSidePanel {} } }
        window().performTouchInput { click(Offset(200f, 300f)) }
        settle()
        assertEquals(1, closed)
    }

    private var openedPage: String? = null
    private val pages = listOf(Screen.Home to "Home", Screen.Search to "Search", Screen.Library to "Library", Screen.LiveTv to "Live TV", Screen.YouTube to "nuTube", Screen.Music to "Music")
        .map { (page, name) -> DrawerItem(page.route, name, icon = Icons.Default.Settings) } +
        DrawerItem(Screen.Settings.route, "Settings", icon = Icons.Default.Settings, pinnedBottom = true)

    @Composable
    private fun Menu(page: String, content: @Composable () -> Unit = {}) {
        val nav = rememberNavController()
        val (modern, collapsed) = menuLook(modern = false, collapsed = true)
        assertTrue("the pill, whatever the settings", modern && !collapsed)
        CompositionLocalProvider(LocalSideMenuFit provides true, LocalPhonePages provides { NavHost(nav, Screen.Home.route) { pages.forEach { composable(it.route) { content() } } } }, LocalContentFocusRequester provides remember { FocusRequester() }) {
            ModernSidebarScaffold(
                longPressBackHeld = remember { mutableStateOf(false) }, navController = nav, startDestination = Screen.Home.route,
                currentRoute = page, rootRoutes = pages.map { it.route }.toSet(), drawerItems = pages, selectedDrawerRoute = page,
                selectedDrawerItem = pages.first { it.route == page }, sidebarCollapsed = collapsed, modernSidebarBlurEnabled = false,
                hideBuiltInHeaders = false, activeProfileName = "", activeProfileColorHex = "#FFFFFF", activeProfileAvatarImageUrl = null,
                showProfileSelector = false, onNavigate = { openedPage = it }, onExitApp = {}
            )
        }
    }

    @Test
    fun `the pill opens the side menu, which stays open, and Settings opens`() {
        show { Menu(Screen.Home.route) }
        picture("pill-name")
        settle(60) // Down to its icon
        picture("pill")
        window().performTouchInput { click(Offset(30f, 46f)) }
        settle(20)
        assertTrue("open", shown("Settings"))
        picture("menu")
        tap("Settings")
        assertEquals(Screen.Settings.route, openedPage)
    }

    @Test
    fun `Android's Back swipe opens the side menu, which stays open`() {
        show { Menu(Screen.Home.route) }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(30)
        assertTrue(shown("Settings"))
    }

    @Test
    fun `a press and hold on a page in the menu opens its menu`() {
        show { Menu(Screen.Home.route) }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle(20)
        SidebarPageMenuRequest.close()
        hold("Library")
        assertEquals(SideMenuPages.LIBRARY, SidebarPageMenuRequest.page.value)
        assertEquals("not opened", null, openedPage)
        SidebarPageMenuRequest.close()
    }

    @Test
    fun `Search keeps the pill, clear of its box`() {
        show {
            Menu(Screen.Search.route) {
                Box(Modifier.fillMaxSize().padding(top = NuvioTheme.spacing.lg)) {
                    SearchInputField(
                        query = "", canMoveToResults = false, voiceFocusRequester = null, searchFocusRequester = remember { FocusRequester() },
                        onSearchFieldFocusChanged = {}, onVoiceFocusChanged = {}, onQueryChanged = { _, _ -> }, onSubmit = {}, showVoiceSearch = true,
                        isVoiceListening = false, voiceRmsLevel = 0f, onVoiceSearch = {}, onMoveToResults = {}, onOpenDiscover = {},
                        showDiscoverButton = true, placeholder = "Search movies and series", keyboardController = null, clearHistoryFocusRequester = null
                    )
                }
            }
        }
        picture("search")
        window().performTouchInput { click(Offset(27f, 40f)) }
        settle(20)
        assertTrue("open", shown("Library"))
    }

    private fun row(key: String, title: String, index: Int) = HeroCarouselRow(key, title, index, StableList(List(12) {
        val hero = HeroPreview("$title $it", null, null, null, yearText = null, imdbText = null, genres = StableList(), poster = null, backdrop = null, imageUrl = null)
        val progress = WatchProgress("$key$it", "series", "$title $it", null, null, null, "v$it", 1, 2, "Episode", 10, 100, 1)
        ModernCarouselItem("$key$it", "$title $it", null, null, hero, ModernPayload.ContinueWatching(ContinueWatchingItem.InProgress(progress)))
    }))
    private var openedTitle: String? = null

    private fun home(fullHero: Boolean) {
        val viewModel = mockk<HeroLandingViewModel>(relaxed = true)
        every { viewModel.enabled } returns MutableStateFlow(fullHero)
        every { viewModel.settled } returns MutableStateFlow(true)
        every { viewModel.slides } returns MutableStateFlow(List(3) { AmbientSlide("$it", "Title $it", "file:///none", null, listOf("Comedy"), itemId = "$it", apiType = "series", catalogName = "AI For You", year = "2019") })
        every { viewModel.landing } returns true
        every { viewModel.slideIndex } returns 0
        every { viewModel.peek } returns HeroPeek()
        val rows = StableList(listOf(row(MODERN_CONTINUE_WATCHING_ROW_KEY, "Continue Watching", 0), row(MODERN_UPCOMING_ROW_KEY, "Upcoming", 1), row(MODERN_YOUTUBE_ROW_KEY, "Videos", 2)))
        show {
            CompositionLocalProvider(LocalContentFocusRequester provides remember { FocusRequester() }) {
                HeroLandingHost(onOpen = { id, _ -> openedTitle = id }, scrollToTopTrigger = 0, viewModel = viewModel) {
                    ModernHomeContent(
                        uiState = HomeUiState(isLoading = false), modernPresentation = ModernHomePresentationState(rows = rows),
                        focusState = HomeScreenFocusState(), enrichingItemId = mutableStateOf(null), enrichedPreviews = mutableStateOf(emptyMap()),
                        failedEnrichmentIds = mutableStateOf(emptySet()), onNavigateToDetail = { _, _, _ -> }, onContinueWatchingClick = {},
                        onRequestTrailerPreview = { _, _, _, _ -> }, onLoadMoreCatalog = { _, _, _ -> }, onRemoveContinueWatching = { _, _, _, _ -> },
                        onSaveFocusState = { _, _, _, _, _, _, _, _ -> }
                    )
                }
            }
        }
        settle(20)
    }

    @Test
    fun `the full hero turns both ways by a swipe, opens by a tap and scrolls away with the rows`() {
        home(fullHero = true)
        assertTrue(shown("Title 0"))
        picture("full-hero")
        drag(Offset(800f, 250f), Offset(400f, 250f))
        assertTrue("left: the next", shown("Title 1"))
        drag(Offset(400f, 250f), Offset(800f, 250f))
        assertTrue("right: the one before", shown("Title 0"))
        drag(Offset(400f, 250f), Offset(800f, 250f))
        assertTrue("and round", shown("Title 2"))
        drag(Offset(800f, 250f), Offset(400f, 250f))
        val play = at("Play")
        val title = at("Continue Watching")
        tap("Play")
        assertEquals("0", openedTitle)
        openedTitle = null
        drag(Offset(700f, 500f), Offset(700f, 300f))
        val moved = title.y - at("Continue Watching").y
        assertTrue("the page moved: $moved", moved > 100f)
        assertEquals("the hero with it", moved, play.y - at("Play").y, 2f)
        picture("full-hero-scrolled")
        drag(Offset(700f, 700f), Offset(700f, 100f))
        picture("full-hero-gone")
        assertEquals("nothing opened by scrolling", null, openedTitle)
    }

    @Test
    fun `Home without the full hero scrolls as one page too`() {
        home(fullHero = false)
        picture("home")
        val title = at("Continue Watching")
        assertTrue("under the hero", title.y > 300f)
        drag(Offset(700f, 200f), Offset(700f, 20f))
        assertTrue("scrolled from the hero", at("Continue Watching").y < title.y - 100f)
        picture("home-scrolled")
    }

    /** A source card and the like: a TV card with no touch of its own. */
    @Test
    fun `a tap that slides a little or is slow to lift still counts, a drag or a resting thumb doesn't`() {
        var clicks = 0
        var holds = 0
        show {
            androidx.compose.foundation.layout.Column {
                androidx.tv.material3.Card(onClick = { clicks++ }, modifier = Modifier.padding(20.dp).size(400.dp, 200.dp)) {}
                androidx.tv.material3.Card(onClick = { clicks++ }, onLongClick = { holds++ }, modifier = Modifier.padding(20.dp).size(400.dp, 200.dp)) {}
            }
        }
        fun press(from: Offset, to: Offset, ms: Long) { window().performTouchInput { down(from); moveTo(to, ms / 2); advanceEventTime(ms / 2); up() }; settle() }
        val plain = Offset(200f, 120f)
        press(plain, plain, 100)
        assertEquals("still", 1, clicks)
        press(plain, plain + Offset(15f, 3f), 150)
        assertEquals("slid a little", 2, clicks)
        press(plain, plain, 700)
        assertEquals("slow", 3, clicks)
        press(plain, plain + Offset(120f, 0f), 200)
        assertEquals("a drag", 3, clicks)
        press(plain, plain, 3_000)
        assertEquals("a thumb at rest", 3, clicks)
        press(Offset(200f, 360f), Offset(200f, 360f), 900)
        assertEquals("holding a card with a hold action isn't a tap", 3, clicks)
        assertEquals(1, holds)
    }
}
