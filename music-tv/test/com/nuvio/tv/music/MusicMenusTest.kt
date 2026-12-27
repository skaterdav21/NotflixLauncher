package com.nuvio.tv.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.radio.RadioActionBar
import com.nuvio.tv.radio.RadioBrowserApi
import com.nuvio.tv.radio.RadioCategory
import com.nuvio.tv.radio.RadioLibrary
import com.nuvio.tv.radio.RadioSongLike
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.radio.RadioTab
import com.nuvio.tv.radio.prepareRadio
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.MenuPage
import com.nuvio.tv.youtube.AccountScope
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

private const val TV = "w960dp-h540dp-land-television-xhdpi"

/** The menus that drop down from a button on Radio and Now Playing, each on its own page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TV, application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
open class MusicMenusTest {
    @get:Rule val compose = createComposeRule()
    private val page by lazy { MenuPage(compose) }
    protected open val language = "en"

    private val app get() = RuntimeEnvironment.getApplication()
    private val long = "The Long Way Home After Midnight, Live From the Old Harbour Hall"
    private val station = RadioStation("s1", "Radio Nacional de España Clásica Internacional", "https://a.invalid/1", null, "Spain", "ES", listOf("news"), "MP3", 128, "https://a.invalid")
    private val stations = listOf(station) + (2..9).map { RadioStation("s$it", "Station $it", "https://a.invalid/$it", null, "Netherlands", "NL", listOf("pop")) }

    @Before fun openMusic() {
        val opening = CoroutineScope(Dispatchers.Main).launch { MusicRuntime.attach(1, AccountScope.MUSIC) {} }
        repeat(100) { if (opening.isActive) { Thread.sleep(20); ShadowLooper.idleMainLooper() } }
        assertTrue(opening.isCompleted)
        prepareRadio(app)
        MusicHomePins.init(app)
        listOf("Road Trip", long, "Last One").forEach { MusicLibrary.createPlaylist(it) }
    }

    @After fun closeMusic() { MusicRuntime.current?.close(ApplicationProvider.getApplicationContext()) }

    private fun playing(song: Song) {
        val field = MusicPlayerStore::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(MusicPlayer) as MutableStateFlow<MusicPlayerStore.State>).value = MusicPlayerStore.State(song = song, queue = listOf(song), index = 0, isPlaying = true)
    }

    private fun radio(check: () -> Unit) {
        mockkObject(RadioBrowserApi)
        try {
            coEvery { RadioBrowserApi.popular(any()) } returns stations
            coEvery { RadioBrowserApi.allInCountry(any()) } returns stations
            coEvery { RadioBrowserApi.topCountries(any()) } returns listOf("GB", "US", "NL", "ES", "BO", "VC", "GS").map { RadioCategory(it, it, 5) }
            RadioLibrary.setCountry("GB")
            page.show { MusicTextTheme { Box(Modifier.fillMaxSize().padding(top = 60.dp)) { RadioTab() } } }
            check()
        } finally {
            unmockkObject(RadioBrowserApi)
        }
    }

    @Test
    fun `radio's country`() = radio { page.check(app.getString(R.string.radio_country_button, ""), "$language radio country") }

    @Test
    fun `radio's Add to Playlist`() {
        val song = station.toSong()
        playing(song)
        RadioSongLike.noteOnAir(song.videoId, "The Satellites - $long")
        page.show { MusicTextTheme { Box(Modifier.padding(top = 80.dp)) { RadioActionBar("GB", station, {}) } } }
        page.check(app.getString(R.string.music_p2_add_to_playlist), "$language radio playlist")
    }

    @Test
    fun `quick settings, round the top buttons`() {
        var open by mutableStateOf(false)
        page.show { MusicTextTheme { Box(Modifier.padding(8.dp)) {
            MusicTopNavigation(
                MusicTab.HOME, {}, MusicPlayerStore.State(), "Someone", null, false, {}, {}, {}, { open = true }, {}, {}, MusicBarButtons(),
                remember { FocusRequester() }, settings = if (open) { { bar -> MusicSettingsScreen(bar, { open = false }, {}) } } else null
            )
        } } }
        page.check(app.getString(R.string.music_settings_content_description), "$language music settings")
    }

    @Test
    fun `now playing's playlist`() {
        playing(Song("v1", long, "Artist 1", null))
        var shown by mutableStateOf(true)
        page.show { if (shown) MusicTextTheme { MusicNowPlayingScreen(remember { NowPlayingPanels() }, {}, {}, null, { _, _ -> }, {}, {}) } }
        page.check(app.getString(R.string.music_screen_playlist), "$language now playing playlist")
        shown = false // It leaves the page before Music closes
        page.settle()
    }
}

/** The same in a language with long names. */
@Config(sdk = [34], qualifiers = "de-$TV", application = LayoutTestApp::class)
class MusicMenusGermanTest : MusicMenusTest() {
    override val language = "de"
}
