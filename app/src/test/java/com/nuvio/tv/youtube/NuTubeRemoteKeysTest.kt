package com.nuvio.tv.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import android.speech.SpeechRecognizer
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** nuTube's page driven by the remote's keys: the top line, rows of cards, and a channel's page. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text heights: whether a row fits on the page depends on them
class NuTubeRemoteKeysTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val tablet = TabletPill()
    private var onTablet = false

    private lateinit var viewModel: YouTubeViewModel
    private val cardStyle = MutableStateFlow(ContinueWatchingCardStyle.CARD)
    private val posterWidth = MutableStateFlow(126)
    private var menuOpened = 0

    @Before
    fun setUp() {
        mockkObject(YouTubeAccountScopes)
        every { YouTubeAccountScopes.engine(any(), any()) } returns mockk(relaxed = true) { every { signInService.isSigned } returns true }
        val layout = mockk<LayoutPreferenceDataStore>(relaxed = true) {
            every { posterCardWidthDp } returns posterWidth
            every { continueWatchingCardStyle } returns cardStyle
        }
        val entryPoint = mockk<HomeCardSizeEntryPoint> { every { layoutPreferences() } returns layout }
        mockkStatic(EntryPointAccessors::class)
        every { EntryPointAccessors.fromApplication(any(), HomeCardSizeEntryPoint::class.java) } returns entryPoint
        viewModel = YouTubeViewModel(ApplicationProvider.getApplicationContext(), mockk(relaxed = true)).apply {
            feedRequested = true
            lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime().coerceAtLeast(1)
        }
    }

    @After
    fun tearDown() = unmockkAll()

    /** Tests start in touch mode, where cards can't take the highlight. */
    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun row(name: String, cards: Int = 8) = YtRow(name, List(cards) { i ->
        YtItem(
            kind = YtKind.VIDEO, videoId = "$name$i", title = "$name $i", author = "Author", meta = "1K views", thumbnail = null,
            badge = null, isLive = false, channelId = "me", percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
        )
    })

    private fun show(state: YtUiState) {
        viewModel._state.value = state.copy(loading = false, signedIn = true)
        val account = mockk<YouTubeAccountViewModel>(relaxed = true)
        every { account.state } returns MutableStateFlow(YouTubeAccountState(signedIn = true, checked = true, accountName = "Me"))
        val store = ViewModelStore()
        ViewModelStore::class.java.getMethod("put", String::class.java, ViewModel::class.java)
            .invoke(store, "androidx.lifecycle.ViewModelProvider.DefaultKey:" + YouTubeAccountViewModel::class.java.name, account)
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalInputModeManager provides remote) {
                    // As the side menu does: Left that has nowhere to go on the page opens it.
                    val focusManager = LocalFocusManager.current
                    val sideMenu = Modifier.onKeyEvent {
                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft) {
                            if (!focusManager.moveFocus(FocusDirection.Left)) menuOpened++
                            true
                        } else false
                    }
                    Box(Modifier.fillMaxSize().then(sideMenu).background(NuvioTheme.colors.Background)) {
                        val page = @androidx.compose.runtime.Composable { YouTubeScreen(onPlay = {}, onPlayId = { _, _, _ -> }, onDownloads = {}, viewModel = viewModel) }
                        if (onTablet) tablet.Page(page) else page()
                    }
                }
            }
        }
        settle(1500)
    }

    private fun settle(ms: Long = 700) {
        repeat((ms / 50).toInt()) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(50) }
        compose.waitForIdle()
    }

    private fun press(key: Key, times: Int = 1, settleMs: Long = 700) = repeat(times) {
        compose.onRoot().performKeyInput { pressKey(key) }
        settle(settleMs)
    }

    /** Holds [key] down long enough to run along the whole page. */
    private fun hold(key: Key) {
        compose.onRoot().performKeyInput { keyDown(key) }
        repeat(40) { compose.onRoot().performKeyInput { advanceEventTime(100) }; settle(50) }
        compose.onRoot().performKeyInput { keyUp(key) }
        settle()
    }

    /** The highlighted thing's name: a card's or tab's first text, or an icon's label. */
    private fun focused(): String {
        val config = compose.onNode(isFocused()).fetchSemanticsNode().config
        return config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull().orEmpty()
    }

    private fun focusedBounds(): Rect = compose.onNode(isFocused()).fetchSemanticsNode().boundsInRoot
    private fun screen(): Rect = compose.onRoot().fetchSemanticsNode().boundsInRoot

    @Test
    fun `on a TV with Modern Sidebar the top line stands beside the menu's pill`() {
        onTablet = true
        show(YtUiState(rows = listOf(row("A"), row("B"))))
        tablet.assertClear(compose, "tv-nutube", top = "Home")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `on a tablet the top line stands beside the menu's pill`() {
        tablet.touch()
        onTablet = true
        show(YtUiState(rows = listOf(row("A"), row("B"))))
        tablet.assertClear(compose, "nutube", top = "Home")
        viewModel._state.value = viewModel._state.value.copy(subTitle = "A playlist with a name")
        settle()
        tablet.assertClear(compose, "nutube-playlist", top = "A playlist with a name")
    }

    @Test
    fun `up and down always land on a row's first card`() {
        show(YtUiState(rows = listOf(row("A"), row("B"), row("C"), row("D"))))
        assertEquals("A 0", focused())
        press(Key.DirectionRight, times = 3)
        assertEquals("A 3", focused())
        press(Key.DirectionDown)
        assertEquals("B 0", focused())
        press(Key.DirectionRight, times = 4)
        assertEquals("B 4", focused())
        press(Key.DirectionUp) // back into a row left part-way along
        assertEquals("A 0", focused())
        press(Key.DirectionDown)
        assertEquals("B 0", focused())
    }

    @Test
    fun `fast presses land on first cards too`() {
        show(YtUiState(rows = List(8) { row("R$it") }))
        press(Key.DirectionRight, times = 2)
        press(Key.DirectionDown, times = 4, settleMs = 50)
        settle()
        assertEquals("R4 0", focused())
        press(Key.DirectionUp, times = 2, settleMs = 50)
        settle()
        assertEquals("R2 0", focused())
    }

    @Test
    fun `search comes first, then the tabs, then the profile`() {
        show(YtUiState(rows = listOf(row("A"))))
        press(Key.DirectionUp)
        val search = compose.onNode(hasContentDescription("Search")).fetchSemanticsNode().boundsInRoot
        val profile = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
            .fetchSemanticsNodes().maxBy { it.boundsInRoot.left }.boundsInRoot
        assertEquals("Home", focused())
        assertTrue(search.right <= focusedBounds().left)
        press(Key.DirectionLeft)
        assertEquals("Search", focused())
        press(Key.DirectionRight)
        assertEquals("Home", focused())
        val names = mutableListOf<String>()
        repeat(YtTab.entries.size) {
            press(Key.DirectionRight)
            names += focused()
        }
        assertEquals("every tab, then the profile: $names", profile, focusedBounds())
        assertEquals(YtTab.entries.size, names.distinct().size)
        // And back, through the tabs that had scrolled out of sight.
        press(Key.DirectionLeft, times = YtTab.entries.size + 1)
        assertEquals("Search", focused())
    }

    private fun showChannel() {
        val channel = NuTubeChannel("me", "ZFG", subscribers = "171K", subscribed = true)
        show(YtUiState(rows = listOf(row("Live Now", 1), row("Videos")), subTitle = "ZFG", channel = channel))
    }

    @Test
    fun `a channel's first row fits on the page under the header`() {
        showChannel()
        assertEquals("Play Most Recent", focused())
        press(Key.DirectionDown)
        assertEquals("Live Now 0", focused())
        assertTrue("${focusedBounds()} in ${screen()}", focusedBounds().bottom <= screen().bottom - 16)
        press(Key.DirectionUp)
        assertEquals("Play Most Recent", focused())
        press(Key.DirectionUp)
        assertEquals("Search", focused())
        press(Key.DirectionDown)
        assertEquals("Play Most Recent", focused())
        press(Key.DirectionDown)
        assertEquals("Live Now 0", focused())
    }

    @Test
    fun `it fits with Home's wide cards as well`() {
        cardStyle.value = ContinueWatchingCardStyle.WIDE
        showChannel()
        assertEquals("Play Most Recent", focused())
        press(Key.DirectionDown)
        assertEquals("Live Now 0", focused())
        assertTrue("${focusedBounds()} in ${screen()}", focusedBounds().bottom <= screen().bottom - 16)
        press(Key.DirectionUp)
        assertEquals("Play Most Recent", focused())
        assertTrue(focusedBounds().height >= 36)
    }

    @Test
    fun `the header stays and the pinned line goes further down the page`() {
        NuTubePinnedChannels.toggle(ApplicationProvider.getApplicationContext(), "UC1", "Pinned One")
        show(YtUiState(rows = List(4) { row("R$it") }))
        compose.onNodeWithText("Pinned One").assertExists()
        press(Key.DirectionDown, times = 2)
        assertEquals("R2 0", focused())
        compose.onNodeWithText("Pinned One").assertDoesNotExist()
        compose.onNode(hasContentDescription("Search")).assertIsDisplayed()
        compose.onNodeWithText("Subscriptions").assertIsDisplayed()
        press(Key.DirectionUp, times = 3)
        assertEquals("Pinned One", focused())
        press(Key.DirectionUp)
        assertEquals("Home", focused())
    }

    @Test
    fun `holding left stops at the first card and at search, and one more press opens the menu`() {
        show(YtUiState(rows = listOf(row("A"), row("B"))))
        press(Key.DirectionRight, times = 5)
        hold(Key.DirectionLeft)
        assertEquals("A 0", focused())
        assertEquals(0, menuOpened)
        press(Key.DirectionLeft)
        assertEquals(1, menuOpened)
        press(Key.DirectionUp)
        press(Key.DirectionRight, times = 4)
        hold(Key.DirectionLeft)
        assertEquals("Search", focused())
        assertEquals(1, menuOpened)
        press(Key.DirectionLeft)
        assertEquals(2, menuOpened)
    }

    @Test
    fun `down from the microphone goes to the page's first card, recent searches or not`() {
        mockkStatic(SpeechRecognizer::class)
        every { SpeechRecognizer.isRecognitionAvailable(any()) } returns true
        every { SpeechRecognizer.createSpeechRecognizer(any()) } returns mockk(relaxed = true)
        viewModel._suggestions.value = listOf("zelda", "mario")
        show(YtUiState(rows = listOf(row("A"), row("B"))))
        press(Key.DirectionUp)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        viewModel._suggestions.value = listOf("zelda", "mario")
        settle()
        press(Key.DirectionRight) // moves the text cursor, but tells the box an arrow was pressed
        compose.onNode(hasContentDescription("Voice Search") and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        assertEquals("Voice Search", focused())
        press(Key.DirectionDown)
        settle(1500)
        assertEquals("A 0", focused())
        compose.onNodeWithText("zelda").assertDoesNotExist()
    }

    private fun channel(name: String) = YtItem(
        kind = YtKind.CHANNEL, videoId = null, title = name, author = null, meta = null, thumbnail = null,
        badge = null, isLive = false, channelId = "UC$name", percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
    )

    private fun showSubscriptions() {
        val channels = List(5) { channel("Channel $it") }
        channels.forEach { viewModel.previews[it.title] = YouTubeViewModel.ChannelPreview(it.title, row(it.title).items) }
        show(YtUiState(tab = YtTab.SUBSCRIPTIONS, grid = row("New").items, subs = YtSubsPage(relevant = row("Relevant").items, channels = channels)))
    }

    /** The channel list shows names, not just pictures. */
    private fun listOpen() = compose.onAllNodesWithText("Channel 1").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `subscriptions open on the first video with the channel list closed, also from the header`() {
        showSubscriptions()
        assertEquals("Relevant 0", focused())
        assertFalse(listOpen())
        press(Key.DirectionUp)
        assertEquals("Subscriptions", focused())
        assertFalse(listOpen())
        press(Key.DirectionDown)
        assertEquals("Relevant 0", focused())
        press(Key.DirectionRight, times = 6)
        hold(Key.DirectionLeft)
        assertEquals("Relevant 0", focused())
        assertFalse(listOpen())
        press(Key.DirectionRight, times = 6)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        assertEquals("the row goes back to its start", "Relevant 0", focused())
    }

    @Test
    fun `moving down the subscriptions list shows each channel's videos, and ok opens its page`() {
        showSubscriptions()
        press(Key.DirectionLeft)
        assertTrue(listOpen())
        press(Key.DirectionDown, times = 2)
        assertEquals("Channel 1", focused())
        compose.onNodeWithText("Channel 1 0").assertExists()
        press(Key.DirectionRight)
        assertFalse(listOpen())
        press(Key.DirectionLeft)
        assertEquals("Channel 1", focused())
        press(Key.DirectionCenter)
        assertEquals("Channel 1", viewModel.state.value.subTitle)
        viewModel.loadJob?.cancel()
        compose.runOnUiThread { viewModel.back() }
        settle()
        assertEquals("back on the channel", "Channel 1", focused())
    }

    @Test
    fun `picking the subscriptions tab goes to its first video, and its rows and grid fill the page`() {
        show(YtUiState(rows = listOf(row("A"))))
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        assertEquals("Subscriptions", focused())
        val channels = List(5) { channel("Channel $it") }
        viewModel._state.value = YtUiState(tab = YtTab.SUBSCRIPTIONS, loading = true, signedIn = true)
        settle(300)
        viewModel._state.value = YtUiState(tab = YtTab.SUBSCRIPTIONS, loading = false, signedIn = true, grid = row("New").items, subs = YtSubsPage(relevant = row("Relevant").items, channels = channels))
        settle(1500)
        assertEquals("Relevant 0", focused())
        assertFalse(listOpen())
        fun right(name: String) = compose.onAllNodesWithText(name).fetchSemanticsNodes().maxOf { it.boundsInRoot.right }
        val edge = screen().right
        assertTrue("a card runs off under the row's fade", compose.onAllNodesWithText("Relevant 3").fetchSemanticsNodes().isNotEmpty())
        press(Key.DirectionDown)
        assertEquals("New 0", focused())
        val first = focusedBounds()
        press(Key.DirectionRight, times = 3)
        assertEquals("New 3", focused())
        assertEquals("one line", first.top, focusedBounds().top, 1f)
        assertTrue("${focusedBounds()} $edge ${right("New 3")}", edge - focusedBounds().right <= 60f)
    }
}
