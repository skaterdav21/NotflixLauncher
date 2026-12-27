package com.nuvio.tv.music

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.MoodGenre
import com.music.bitchord.data.model.MoodGenreSection
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.music.bitchord.data.model.Song
import com.nuvio.tv.music.spotifyweb.SpotifyPlaylist
import com.nuvio.tv.ui.components.picture
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.AccountScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Every button, card and tile of Music's Home, New, Discover, mood, album, artist, playlist pages and the ListenBrainz card is in full view when highlighted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicPagesTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private val long = "The Long Way Home After Midnight, Live From the Old Harbour Hall"
    private fun song(i: Int) = Song("v$i", if (i % 3 == 0) long else "Song $i", "Artist $i", "https://a.invalid/$i")
    private fun album(i: Int) = ShelfItem(if (i % 3 == 0) long else "Album $i", "Artist $i", "https://a.invalid/$i", null, "MPRE$i")
    private fun track(i: Int) = ShelfItem(if (i % 3 == 0) long else "Track $i", "Artist $i", "https://a.invalid/$i", "t$i", null)
    private val albums = HomeShelf("New Albums", (0..7).map(::album), "For you")
    private val tracks = HomeShelf("Trending", (0..9).map(::track), layout = ShelfLayout.LIST)
    private val moods = (1..12).map { MoodGenre(if (it % 5 == 0) "Country & Americana Classics" else "Mood $it", "mood$it", null, "https://a.invalid/$it", null) }
    private val curation = MusicCuration(
        quickPicks = (1..6).map(::song),
        dailyMixes = (1..4).map { MusicCuratedMix("m$it", "Daily Mix $it", listOf("Artist $it", "The Satellites", "Harbour Lights"), listOf(song(it))) },
        discoverWeekly = MusicCuratedMix("dw", "Discover Weekly", listOf("Ivy Coast"), listOf(song(9))),
        releaseRadar = (1..6).map { MusicRelease("Release $it", "Artist $it", 2026, null, "MPRE$it", null) },
        fansAlsoLike = (1..6).map { MusicRelatedArtist("Artist $it", "UC$it", null) }
    )

    /** These pages read Music's own library and downloads. */
    @Before fun openMusic() {
        val opening = CoroutineScope(Dispatchers.Main).launch { MusicRuntime.attach(1, AccountScope.MUSIC) {} }
        repeat(100) { if (opening.isActive) { Thread.sleep(20); ShadowLooper.idleMainLooper() } }
        assertTrue(opening.isCompleted)
    }

    @After fun closeMusic() { MusicRuntime.current?.close(ApplicationProvider.getApplicationContext()) }

    private fun check(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent {
            NuvioTheme { MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote) { Box(Modifier.padding(top = 60.dp)) { content() } } } }
        }
        settle()
        compose.assertNothingCutOff { settle() }
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        Snapshot.sendApplyNotifications() // A change made by the test itself, seen at once
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    @Test
    fun home() = check {
        MusicHomeScreen(
            MusicHomeState(loading = false, shelves = listOf(albums, tracks), curation = curation),
            onShelfItemClick = { _, _ -> }, onHeroDetails = {}, onLoadMore = {}, onRetry = {},
            moods = moods, recentSongs = (20..27).map(::song)
        )
    }

    @Test
    fun `a row that refreshes keeps the highlight on the same place`() {
        asTelevision()
        var items by mutableStateOf(tracks.items)
        lateinit var focus: FocusManager
        compose.setContent {
            NuvioTheme { MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote) { focus = LocalFocusManager.current; MusicTallCardRow("Quick Picks", null, items) {} } } }
        }
        settle()
        compose.onAllNodes(hasClickAction())[0].performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        compose.runOnUiThread { focus.moveFocus(FocusDirection.Right) }
        settle()
        compose.onNode(isFocused()).assertTextContains("Artist 1")
        compose.runOnIdle { items = (32..39).map(::track) }
        compose.waitForIdle()
        settle()
        compose.onNode(isFocused()).assertTextContains("Artist 33")
    }

    @Test
    fun `home's moods and compact list`() = check {
        androidx.compose.foundation.layout.Column {
            MusicMoodRow(moods, {}, {})
            MusicLayoutShelf(tracks) {}
        }
    }

    @Test fun new() = check { MusicNewScreen(MusicExploreState(loading = false, releases = listOf(albums), charts = listOf(tracks)), {}, { _, _ -> }, {}) }
    @Test fun discover() = check { MusicDiscoverScreen(curation, false, {}, {}, {}, {}, remember { FocusRequester() }, "https://example.invalid/cover") }
    @Test fun `discover while it is still learning`() = check { MusicDiscoverScreen(MusicCuration(), false, {}, {}, {}, {}, remember { FocusRequester() }, null) }
    @Test fun moods() = check { MusicMoodBrowser(listOf(MoodGenreSection("Moods", moods), MoodGenreSection("Genres", moods)), {}) }

    private val songs = (1..5).map { song(it).copy(albumName = "Album $it", durationText = "3:0$it") }
    private fun detail(type: BrowseType): Unit = check {
        MusicDetailScreen(MusicDetailState(open = true, title = long, subtitle = "Artist 1", type = type, songs = songs, sections = listOf(albums)), {}, {}, {}, {}, { _, _ -> }, {})
    }

    @Test fun `an album`(): Unit = detail(BrowseType.ALBUM)
    @Test fun `an artist`(): Unit = detail(BrowseType.ARTIST)
    @Test fun `a playlist`(): Unit = check { MusicLocalPlaylistScreen(StoredPlaylist("p", long, songs.map { it.toStored() }), {}, {}, {}, {}) }

    @Test fun `a Spotify playlist while its songs are looked for`(): Unit = check {
        val rows = songs.mapIndexed { i, song -> when (i) { 0 -> song.copy(videoId = "sp-miss:$i"); 3 -> song.copy(videoId = "sp:$i"); else -> song } }
        MusicDetailScreen(
            MusicDetailState(open = true, browseId = SPOTIFY_PAGE_PREFIX + "p", title = long, subtitle = "Spotify · Artist 1", type = BrowseType.PLAYLIST, songs = rows),
            {}, {}, {}, {}, { _, _ -> }, {}
        )
    }

    private val spotify = listOf(SpotifyPlaylist("liked", "Liked Songs")) + (1..6).map { SpotifyPlaylist("p$it", if (it % 3 == 0) long else "Playlist $it", if (it == 6) long else "Artist $it") }

    @Test fun `home's playlists with Spotify's`() = check {
        MusicPlaylistsRow(3, {}, remember { FocusRequester() }, emptyList(), {}, listOf(MusicAccountPlaylist("a", long, null)), {}, spotify, {})
    }

    private fun librarySort(picture: String) {
        asTelevision()
        val songs = (1..6).map(::song)
        compose.setContent {
            NuvioTheme { MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote) { Box(Modifier.padding(top = 60.dp)) {
                MusicLibraryScreen(
                    liked = songs, recents = songs, playlists = (1..6).map { StoredPlaylist("p$it", "Playlist $it", songs.map { song -> song.toStored() }) }, accountName = null, accountLiked = emptyList(),
                    accountPlaylists = emptyList(), spotifyPlaylists = emptyList(), onOpenSpotifyPlaylist = {}, accountLoading = false, onRefreshAccount = {},
                    onOpenAccountPlaylist = {}, onCreatePlaylist = {}, onOpenPlaylist = {}, onOpenAlbum = {}, onOpenArtist = {}, onOpenLocal = {}, onPlay = { _, _ -> },
                )
            } } } }
        }
        settle()
        compose.onNodeWithText("Recent activity", ignoreCase = true).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.picture(picture)
    }

    @Test fun `the library's sort drops down from its button`() {
        librarySort("music sort")
        compose.onNode(isFocused() and hasText("Recent activity", substring = true, ignoreCase = true)).assertExists()
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `the library's sort on a tablet`() {
        com.nuvio.tv.mobile.MobileMode.touchscreen = true
        try { librarySort("music sort tablet"); compose.assertTapsFit() } finally { com.nuvio.tv.mobile.MobileMode.touchscreen = null }
    }

    @Test fun `the library with Spotify's playlists`() = check {
        MusicLibraryScreen(emptyList(), emptyList(), emptyList(), null, emptyList(), emptyList(), spotify, {}, false, {}, {}, {}, {}, {}, {}, {}, { _, _ -> })
    }

    private fun spotifySession(cookie: String?) {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("spotify", Context.MODE_PRIVATE)
        MusicSpotifyWebSession.javaClass.getDeclaredField("prefs").apply { isAccessible = true }.set(MusicSpotifyWebSession, prefs)
        if (cookie != null) MusicSpotifyWebSession.save(ApplicationProvider.getApplicationContext(), cookie)
    }

    @Test fun `the Spotify card, signed out`() { spotifySession(null); check { MusicSpotifyCard {} } }
    @Test fun `the Spotify card, linked`() { spotifySession("cookie"); MusicSpotifyWebSession.setName(long); check { MusicSpotifyCard {} } }

    @Test fun `the ListenBrainz card`() {
        // Its own file needs Android's key store, which there is none of here.
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("listenbrainz", Context.MODE_PRIVATE)
        MusicListenBrainz.javaClass.getDeclaredField("prefs").apply { isAccessible = true }.set(MusicListenBrainz, prefs)
        check { MusicListenBrainzCard {} }
    }

    @Test fun `now playing, with only the artist under the name`() {
        val field = MusicPlayerStore::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(MusicPlayer) as kotlinx.coroutines.flow.MutableStateFlow<MusicPlayerStore.State>).value =
            MusicPlayerStore.State(song = song(3).copy(albumId = "MPRE3", albumName = "The Album"), queue = (3..9).map(::song), index = 0, isPlaying = true, positionMs = 22_000, durationMs = 225_000)
        var shown by mutableStateOf(true)
        asTelevision()
        compose.setContent { NuvioTheme { if (shown) MusicTextTheme { CompositionLocalProvider(LocalInputModeManager provides remote) { MusicNowPlayingScreen(remember { NowPlayingPanels() }, {}, {}, null, { _, _ -> }, {}, {}) } } } }
        settle()
        compose.picture("tv now playing")
        assertEquals(0, compose.onAllNodes(hasText("The Album")).fetchSemanticsNodes().size)
        compose.onNodeWithText("Artist 3").assertExists()
        shown = false // It leaves the page before Music closes
        settle()
    }

    @Test
    fun `the hero takes its picks from the first shelves in turn, each once`() {
        val again = HomeShelf("Again", listOf(album(0), album(9)))
        val picks = musicHeroPicks(listOf(HomeShelf("Empty", emptyList()), albums, again, tracks))
        assertEquals(listOf("MPRE0", "t0", "MPRE1", "MPRE9", "t1"), picks.map { it.item.browseId ?: it.item.videoId })
    }
}
