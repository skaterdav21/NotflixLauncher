package com.nuvio.tv.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.DisplayCutoutCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.request.allowHardware
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.model.Song
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.radio.prepareRadio
import com.nuvio.tv.ui.components.MenuBar
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.AccountScope
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Music on an upright phone: Now Playing as a phone's player, and a list's page with one line at the top. */
@OptIn(DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = LayoutTestApp::class)
open class MusicUprightTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val touch = TabletPill(byFinger = true)
    protected open val size = "phone"

    private val long = "Flower In A Hurricane [From GTAVI: Original Score] (feat. Everyone Who Was There)"
    private var closed = 0
    private var shown by mutableStateOf(true)

    private fun art(from: Long, to: Long): String {
        val file = File.createTempFile("art", ".png")
        val picture = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        Canvas(picture).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 600f, 600f, from.toInt(), to.toInt(), Shader.TileMode.CLAMP) })
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return "file://${file.path}"
    }
    private val arts by lazy { listOf(art(0xFF6A357A, 0xFFE0903A), art(0xFF35607A, 0xFF1B2B3A), art(0xFF7A3535, 0xFF2A1010)) }
    private fun song(i: Int) = Song(
        "v$i", if (i % 3 == 0) long else "Let It Happen $i", if (i % 3 == 0) "Justice, Tame Impala, SZA, and a Whole Orchestra" else "Tame Impala", arts[i % 3],
        durationText = "7:4$i", albumId = "MPRE$i", albumName = if (i % 3 == 0) long else "Currents"
    )

    @Before fun openMusic() {
        touch.touch()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext<android.content.Context>()).allowHardware(false).coroutineContext(Dispatchers.Main.immediate).build())
        val opening = CoroutineScope(Dispatchers.Main).launch { MusicRuntime.attach(1, AccountScope.MUSIC) {} }
        repeat(100) { if (opening.isActive) { Thread.sleep(20); ShadowLooper.idleMainLooper() } }
        assertTrue(opening.isCompleted)
        prepareRadio(ApplicationProvider.getApplicationContext())
        mockkObject(MusicLyricsRepository)
        coEvery { MusicLyricsRepository.lyrics(any()) } returns MusicLyricsRepository.Lyrics("LRCLIB", List(30) { LyricLine(it * 4000L, if (it % 4 == 1) "All this running around, I can't fight it much longer, something's trying to get out" else "It's always around me, all this noise $it") })
    }

    @After fun closeMusic() {
        shown = false // It leaves the page before Music closes
        settle(3)
        MusicRuntime.current?.close(ApplicationProvider.getApplicationContext())
        unmockkAll()
    }

    private fun playing(song: Song, change: MusicPlayerStore.State.() -> MusicPlayerStore.State = { this }) {
        val field = MusicPlayerStore::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(MusicPlayer) as MutableStateFlow<MusicPlayerStore.State>).value = MusicPlayerStore.State(
            song = song, queue = listOf(song) + (4..14).map(::song), index = 0, isPlaying = true, positionMs = 22_000, durationMs = 225_000,
            videoAvailable = true, videoSong = song(2)
        ).change()
    }

    private fun settle(times: Int = 10) = repeat(times) { compose.mainClock.advanceTimeBy(100); Thread.sleep(10); compose.waitForIdle() }

    private fun show(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { if (shown) content() } }
        settle()
    }

    /** Now Playing as Music opens it, in a window of its own, under a status bar with the camera's hole in it. */
    private fun nowPlaying() {
        show {
            MusicNowPlayingDialog(onClose = { closed++ }) { panels ->
                var settings by remember { mutableStateOf(false) }
                MusicNowPlayingScreen(
                    panels, { closed++ }, { settings = true },
                    if (settings) { { bar: MenuBar -> MusicSettingsScreen(bar, { settings = false }, {}) } } else null, { _, _ -> }, {}, {}
                )
            }
        }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0)).setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
            .setDisplayCutout(DisplayCutoutCompat(Rect(0, STATUS_BAR, 0, 0), listOf(Rect(380, 10, 440, 70)))).build()
        compose.runOnUiThread { roots().forEach { ViewCompat.dispatchApplyWindowInsets(it, insets) } }
        settle()
    }

    private fun roots(): List<View> = compose.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }

    private fun look(name: String) {
        touch.picture(compose, "$size $name")
        compose.assertTapsFit()
    }

    private fun tap(label: String) { compose.onNodeWithContentDescription(label).performClick(); settle() }
    private fun SemanticsNodeInteraction.place() = getUnclippedBoundsInRoot()

    @Test fun `the player is clear of the camera, with its buttons at the bottom`() {
        playing(song(1))
        nowPlaying()
        playing(song(1)) // The video looked up for it is there now
        settle()
        look("player")
        compose.onNodeWithContentDescription("Music Video").assertExists()
        val screen = compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().size
        assertTrue(compose.onNodeWithContentDescription("Close").place().top >= (STATUS_BAR / 2).dp)
        assertTrue(compose.onNodeWithText("PLAYING FROM YOUTUBE").place().top >= (STATUS_BAR / 2).dp)
        val play = compose.onNodeWithContentDescription("Pause").place()
        assertEquals("Play is in the middle", screen.width / 4f, (play.left + play.right).value / 2, 1.5f)
        assertTrue("Play is in the lower part", play.top.value > screen.height / 2 * 0.6f)
        tap("Close")
        assertEquals(1, closed)
    }

    @Config(qualifiers = "w924dp-h411dp-land-xhdpi")
    @Test fun `held sideways, the player's top buttons are clear of the clock`() {
        playing(song(1))
        nowPlaying()
        look("sideways")
        assertTrue(compose.onNodeWithContentDescription("Close").place().top >= (STATUS_BAR / 2).dp)
    }

    @Test fun `a long name, paused, without a video`() {
        playing(song(3)) { copy(isPlaying = false, videoAvailable = false, shuffle = true, repeatMode = RepeatMode.ONE) }
        nowPlaying()
        look("long name")
    }

    @Test fun `a song that can't be played says so`() {
        playing(song(1)) { copy(error = "This track can't be played right now. Check your connection and try again.") }
        nowPlaying()
        look("error")
    }

    @Test fun `lyrics, Up Next and Info take the artwork's place`() {
        playing(song(1))
        nowPlaying()
        tap("Lyrics")
        look("lyrics")
        tap("Up Next")
        look("up next")
        tap("Up Next")
        assertEquals(0, compose.onAllNodesWithText("Justice, Tame Impala, SZA, and a Whole Orchestra").fetchSemanticsNodes().size)
    }

    @Test fun `More has the rest`() {
        playing(song(1))
        nowPlaying()
        tap("More")
        settle()
        touch.picture(compose, "$size more") // The dimmed page behind it takes a tap too, everywhere
        compose.onNodeWithText("Canvas Lyrics").performClick()
        settle(15)
        look("canvas")
        tap("Close") // Back to the player first
        assertEquals(0, closed)
        tap("More")
        settle()
        compose.onNodeWithText("Info").performClick()
        settle(15)
        look("info")
    }

    @Test fun `quick settings open round More`() {
        playing(song(1))
        nowPlaying()
        tap("More")
        settle()
        compose.onNodeWithText("Music Settings").performClick()
        settle(15)
        touch.picture(compose, "$size settings")
        assertTrue(compose.onAllNodesWithText("All Settings", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `Add to Playlist opens over the page`() {
        listOf("Road Trip", long, "Last One").forEach { MusicLibrary.createPlaylist(it) }
        playing(song(1))
        nowPlaying()
        tap("Add to Playlist")
        touch.picture(compose, "$size playlist")
        assertTrue(compose.onNodeWithText("Last One").place().bottom.value <= compose.onAllNodes(isRoot()).fetchSemanticsNodes().last().size.height / 2f)
    }

    @Test fun `a radio station`() {
        playing(RadioStation("s1", "Radio Nacional de España Clásica Internacional", "https://a.invalid/1", arts[1], "Spain", "ES", listOf("news"), "MP3", 128, "https://a.invalid").toSong()) { copy(videoAvailable = false) }
        nowPlaying()
        look("radio")
        tap("More")
        settle()
        touch.picture(compose, "$size radio more")
    }

    private fun page(back: Boolean = true, content: @Composable (MusicPageArt) -> Unit) = show {
        MusicTextTheme {
            val art = remember { MusicPageArt() }
            val state = MusicPlayer.state.value
            Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
                MusicPageBackdrop(art)
                Column(Modifier.fillMaxSize().padding(top = 40.dp)) {
                    MusicTopNavigation(MusicTab.LIBRARY, {}, state, "Someone", null, false, {}, {}, {}, {}, {}, {}, MusicBarButtons(), remember { FocusRequester() }, onBack = art.back.takeIf { back })
                    Box(Modifier.weight(1f)) { content(art) }
                    MusicMiniPlayer(state, {}, {})
                }
            }
        }
    }

    @Test fun `Liked Songs has Back in the top line and what plays at the bottom`() {
        playing(song(1))
        page { MusicLikedSongsScreen((1..9).map(::song), listOf(song(2)), { closed++ }, { _, _ -> }, it) }
        look("liked")
        assertEquals(1, compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().size)
        tap("Back")
        assertEquals(1, closed)
    }

    @Test fun `an album and the tabs of a page that isn't left with Back`() {
        playing(song(3)) { copy(isPlaying = false) }
        page(back = false) { MusicDetailScreen(MusicDetailState(open = true, title = long, subtitle = "Artist 1", type = com.music.bitchord.data.model.BrowseType.ALBUM, songs = (1..9).map(::song)), {}, {}, {}, {}, { _, _ -> }, {}, pageArt = it) }
        look("album")
    }

    private companion object { const val STATUS_BAR = 104 }
}

/** The same on a small phone. */
@Config(sdk = [34], qualifiers = "w360dp-h640dp-port-xhdpi", application = LayoutTestApp::class)
class MusicUprightSmallTest : MusicUprightTest() { override val size = "small" }

/** The same on a tablet held upright. */
@Config(sdk = [34], qualifiers = "w800dp-h1280dp-port-xhdpi", application = LayoutTestApp::class)
class MusicUprightTabletTest : MusicUprightTest() { override val size = "tablet" }
