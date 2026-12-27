package com.nuvio.tv.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.allowHardware
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.AccountScope
import com.nuvio.tv.youtube.NuTubeChannel
import com.nuvio.tv.youtube.NuTubeChannelPictures
import com.nuvio.tv.youtube.NuTubePinnedChannels
import com.nuvio.tv.youtube.NuTubeQueue
import com.nuvio.tv.youtube.YouTubeAccountScopes
import com.nuvio.tv.youtube.YouTubeAccountState
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import com.nuvio.tv.youtube.YouTubeScreen
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtItem
import com.nuvio.tv.youtube.YtKind
import com.nuvio.tv.youtube.YtRow
import com.nuvio.tv.youtube.YtSearch
import com.nuvio.tv.youtube.YtSubsPage
import com.nuvio.tv.youtube.YtTab
import com.nuvio.tv.youtube.YtUiState
import dagger.hilt.android.EntryPointAccessors
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** nuTube on an upright phone: one large video under the other, as the YouTube app has them. */
@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class MobileNuTubeTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val touch = TabletPill(byFinger = true)

    private lateinit var viewModel: YouTubeViewModel
    private var played: String? = null
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val pictures = listOf(0xFF35607A, 0xFF7A4B35, 0xFF3F7A35, 0xFF6A357A).map { colour ->
        val file = File.createTempFile("art", ".png")
        Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply { eraseColor(colour.toInt()) }.let { bmp -> file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) } }
        "file://${file.path}"
    }

    @Before
    fun setUp() {
        touch.touch()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).allowHardware(false).coroutineContext(Dispatchers.Main.immediate).build())
        mockkObject(YouTubeAccountScopes)
        every { YouTubeAccountScopes.engine(any(), any<AccountScope>()) } returns mockk(relaxed = true) { every { signInService.isSigned } returns true }
        val layout = mockk<LayoutPreferenceDataStore>(relaxed = true) {
            every { posterCardWidthDp } returns MutableStateFlow(126)
            every { continueWatchingCardStyle } returns MutableStateFlow(ContinueWatchingCardStyle.CARD)
        }
        mockkStatic(EntryPointAccessors::class)
        every { EntryPointAccessors.fromApplication(any(), HomeCardSizeEntryPoint::class.java) } returns mockk { every { layoutPreferences() } returns layout }
        viewModel = YouTubeViewModel(context, mockk(relaxed = true)).apply {
            feedRequested = true
            lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime().coerceAtLeast(1)
        }
        NuTubeChannelPictures.put(context, "The Workshop", "UCw", pictures[1])
    }

    @After
    fun tearDown() {
        NuTubeQueue.items.value.forEach { NuTubeQueue.remove(it.videoId) }
        unmockkAll()
    }

    private val names = listOf("Building a Very Small Boat", "We Restored a Hundred Year Old Clock That Nobody Else Would Touch, and Then It Rang", "Rain", "The Longest Train Journey in the World, From the First Station to the Last")

    private fun videos(name: String, count: Int = 8) = List(count) { i ->
        YtItem(
            kind = YtKind.VIDEO, videoId = "$name$i", title = "$name $i: ${names[i % 4]}", author = if (i % 2 == 0) "The Workshop" else "A Channel With Quite a Long Name for a Phone",
            meta = "316K views · 1 day ago", thumbnail = pictures[i % 4], badge = if (i == 2) "12:00:00" else "46:26", isLive = i == 3, channelId = "UC$i",
            percentWatched = if (i == 0) 40 else 0, source = mockk<MediaItem>(relaxed = true)
        )
    }

    private fun shorts() = videos("Short", 5).map { it.copy(isShorts = true, badge = null, isLive = false, percentWatched = 0) }
    private fun channels() = videos("Channel", 8).mapIndexed { i, it -> it.copy(kind = YtKind.CHANNEL, videoId = null, author = null, meta = "1.2M subscribers", hasNew = i == 1, percentWatched = 0) }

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
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background).mobileSemanticTap()) {
                        YouTubeScreen(onPlay = { played = it.videoId }, onPlayId = { _, _, _ -> }, onDownloads = {}, viewModel = viewModel)
                    }
                }
            }
        }
        settle()
    }

    private fun settle(times: Int = 12) = repeat(times) { compose.mainClock.advanceTimeBy(100); Thread.sleep(10); compose.waitForIdle() }

    private fun swipeUp(by: Float = 900f) {
        compose.onRoot().performTouchInput { down(Offset(width / 2f, height * 0.8f)); repeat(10) { moveBy(Offset(0f, -by / 10), 40) }; advanceEventTime(300); up() }
        settle()
    }

    /** Pictures of the page as it is scrolled, and everything on it that takes a tap fits. */
    private fun look(name: String, pages: Int = 2) {
        var n = 0
        touch.picture(compose, "$name-0")
        compose.assertTapsFit { if (n < pages) { swipeUp(); n++; touch.picture(compose, "$name-$n"); true } else false }
    }

    private fun home() = YtUiState(
        rows = listOf(YtRow("Recommended", videos("Video")), YtRow("Recently Uploaded", videos("New")), YtRow("Shorts", shorts()))
    )

    @Test
    fun `Home is one large video under the other, from edge to edge`() {
        show(home())
        val first = compose.onNodeWithText("Video 0", substring = true).getUnclippedBoundsInRoot()
        assertEquals(0.dp, first.left)
        assertEquals(411f, first.right.value, 1f)
        assertTrue(compose.onNodeWithText("Video 1", substring = true).getUnclippedBoundsInRoot().top >= first.bottom)
        look("home", 3)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `Home on a small phone`() { show(home()); look("home-small") }

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-xhdpi")
    fun `a tablet held upright has two videos across`() {
        show(home())
        assertEquals(compose.onNodeWithText("Video 0", substring = true).getUnclippedBoundsInRoot().top, compose.onNodeWithText("Video 1", substring = true).getUnclippedBoundsInRoot().top)
        look("home-tablet")
    }

    @Test
    fun `a tap plays, and the dots open the menu`() {
        show(home())
        compose.onAllNodesWithContentDescription("Options").onFirst().performClick()
        settle()
        assertEquals("Video0", viewModel.menu.value?.item?.videoId)
        touch.picture(compose, "menu")
        assertEquals(null, played)
    }

    @Test
    fun `the search box opens over the tabs`() {
        show(home())
        compose.onNodeWithText("Subscriptions").assertIsDisplayed()
        viewModel._suggestions.value = listOf("zelda", "a longer search from the other day")
        compose.onNodeWithContentDescription("Search").performClick()
        settle()
        touch.picture(compose, "searching")
        compose.onNodeWithText("Subscriptions").assertDoesNotExist()
    }

    @Test
    fun `with the queue and pinned channels`() {
        videos("Queued", 3).forEach(NuTubeQueue::add)
        NuTubePinnedChannels.toggle(context, "UC1", "The Workshop")
        NuTubePinnedChannels.toggle(context, "UC2", "A Channel With Quite a Long Name for a Phone")
        show(home())
        look("queue", 1)
    }

    @Test
    fun subscriptions() {
        show(YtUiState(tab = YtTab.SUBSCRIPTIONS, grid = videos("Latest"), subs = YtSubsPage(relevant = videos("Relevant", 3), shorts = shorts(), channels = channels())))
        look("subscriptions", 5)
    }

    @Test
    fun `other pages have a heading and the first videos of each row`() {
        show(YtUiState(tab = YtTab.GAMING, rows = listOf(YtRow("Live now", videos("Live")), YtRow("Shorts", shorts()), YtRow("Popular", videos("Popular", 3)))))
        look("gaming", 4)
    }

    @Test
    fun search() {
        show(YtUiState(subTitle = "Results for clocks", search = YtSearch("clocks"), rows = listOf(YtRow("Videos", videos("Found")), YtRow("Channels", channels()), YtRow("Shorts", shorts()))))
        look("search")
    }

    @Test
    fun `a channel's page`() {
        show(
            YtUiState(
                subTitle = "The Workshop", channel = NuTubeChannel("UCw", "The Workshop", avatar = pictures[2], subscribers = "1.2M", subscribed = false),
                rows = listOf(YtRow("Videos", videos("Upload")), YtRow("Playlists", videos("List", 2).map { it.copy(kind = YtKind.PLAYLIST) }))
            )
        )
        look("channel", 1)
    }

    @Test fun history() { show(YtUiState(subTitle = "History", yours = com.nuvio.tv.youtube.YtYours.HISTORY, grid = videos("Watched", 12))); look("history", 1) }

    @Test fun `the Shorts page has two across`() { show(YtUiState(tab = YtTab.SHORTS, grid = shorts())); look("shorts", 0) }

    @Test
    fun `Back from a page returns to the same place`() {
        show(home())
        swipeUp(1500f)
        val name = "Video 2"
        val before = compose.onNodeWithText(name, substring = true).getUnclippedBoundsInRoot().top
        val page = viewModel._state.value
        viewModel.backStack.addLast(YouTubeViewModel.Page(page, null, true))
        viewModel._state.value = page.copy(subTitle = "A Playlist", isPlaylist = true, rows = emptyList(), grid = videos("Listed", 12))
        settle()
        touch.picture(compose, "playlist")
        compose.onNodeWithText("Listed 0", substring = true).assertIsDisplayed()
        viewModel.backStack.removeLast()
        viewModel._state.value = page
        settle()
        assertEquals(before, compose.onNodeWithText(name, substring = true).getUnclippedBoundsInRoot().top)
    }
}
