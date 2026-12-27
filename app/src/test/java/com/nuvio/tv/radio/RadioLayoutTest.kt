package com.nuvio.tv.radio

import com.nuvio.tv.music.MusicBarButtons
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.livetv.mui.MuiChrome
import com.nuvio.tv.livetv.mui.NavChrome
import com.nuvio.tv.music.MusicHomePins
import com.nuvio.tv.music.MusicPlayerStore
import com.nuvio.tv.music.MusicTab
import com.nuvio.tv.music.MusicTextTheme
import com.nuvio.tv.music.MusicTopNavigation
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.coEvery
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Every button of Radio, its menus and Music's top bar (which Radio made one tab longer) is in full view when highlighted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RadioLayoutTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val station = RadioStation(
        "s1", "Radio Nacional de España Clásica Internacional", "https://a.invalid/1", null, "Spain", "ES",
        listOf("classical", "news", "talk"), "MP3", 128, "https://a.invalid"
    )
    private val stations = listOf(station) + (2..9).map { RadioStation("s$it", "Station $it", "https://a.invalid/$it", null, "Netherlands", "NL", listOf("pop")) }

    @Before
    fun prepare() {
        prepareRadio(context)
        MusicHomePins.init(context)
    }

    /** Cards only take the highlight from a remote, not in touch mode. */
    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun check(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent { NuvioTheme { MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote, content = content) } } }
        settle()
        compose.assertNothingCutOff { settle() }
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun topBar(playing: Boolean, pillEnd: Int) {
        MuiChrome.reserveNavPill = pillEnd > 0
        NavChrome.pillEndPx.intValue = pillEnd
        val state = if (playing) MusicPlayerStore.State(song = station.toSong(), isPlaying = true) else MusicPlayerStore.State()
        try {
            check { MusicTopNavigation(MusicTab.RADIO, {}, state, "Someone", null, false, {}, {}, {}, {}, {}, {}, MusicBarButtons(), FocusRequester()) }
        } finally {
            MuiChrome.reserveNavPill = false
            NavChrome.pillEndPx.intValue = 0
        }
    }

    @Test fun `music's tabs`() = topBar(playing = false, pillEnd = 0)
    @Test fun `music's tabs while a song plays`() = topBar(playing = true, pillEnd = 0)
    @Test fun `music's tabs beside the floating menu`() = topBar(playing = false, pillEnd = 340)
    @Test fun `music's tabs beside the floating menu while a song plays`() = topBar(playing = true, pillEnd = 340)

    @Test
    fun `the bar over the stations`() = check { Box(Modifier.padding(top = 20.dp)) { RadioActionBar("GB", station, {}) } }

    @Test
    fun `station rows and the A to Z list`() = check {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(top = 22.dp)) {
            item { RadioShelf("Popular in United Kingdom", stations, emptyMap(), {}) }
            radioStationList("a", { "All Stations in United Kingdom, A to Z" }, stations, {})
        }
    }

    @Test
    fun `the whole page`() {
        val country = stations.mapIndexed { i, one -> one.copy(id = "c$i", tags = listOf("Contemporary Christian Music", "classical", "news", "pop", "rock", "jazz", "talk", "dance", "oldies", "country")) }
        mockkObject(RadioBrowserApi)
        try {
            coEvery { RadioBrowserApi.popular(any()) } returns stations
            coEvery { RadioBrowserApi.allInCountry(any()) } returns country
            coEvery { RadioBrowserApi.topCountries(any()) } returns listOf(RadioCategory("GB", "The United Kingdom Of Great Britain And Northern Ireland", 5))
            RadioLibrary.setCountry("GB")
            RadioLibrary.toggleFavorite(station)
            stations.forEach(RadioLibrary::recordPlayed)
            check { RadioTab() }
        } finally {
            RadioLibrary.toggleFavorite(station)
            unmockkObject(RadioBrowserApi)
        }
    }

    @Test fun `a station's menu`() = check { RadioStationMenu(station, {}, {}) }

    @Test
    fun `the collections menu`() {
        RadioCollections.create("A Collection With Quite A Long Name For A Row", station)
        check { RadioCollectionsMenu(station, {}) }
    }

    @Test fun `naming a collection`() = check { RadioCollectionNameDialog(null, station, {}) }

    @Test
    fun `picking a country`() = check {
        RadioCountryPicker(listOf("GB", "US", "NL", "BO", "VC", "GS").map { RadioCategory(it, it, 5) }, "GB", {}, {})
    }
}
