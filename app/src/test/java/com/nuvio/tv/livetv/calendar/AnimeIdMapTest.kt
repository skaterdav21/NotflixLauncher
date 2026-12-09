package com.nuvio.tv.livetv.calendar

import android.app.Application
import kotlinx.coroutines.runBlocking
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AnimeIdMapTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var map: AnimeIdMap

    @Before
    fun setUp() {
        // The network is never used here: the index is written straight from the fixture.
        map = AnimeIdMap(folder.root)
        map.writeIndex(Buffer().writeUtf8(FRIBB_FIXTURE))
    }

    @Test
    fun `a Kitsu id finds its TV entry and so its TMDB show`() = runBlocking {
        val rows = map.entriesFor(null, null, "kitsu:265:3")
        assertEquals(1, rows.size)
        assertEquals(26209, rows[0].tmdbTv)
        assertEquals("tt0286390", rows[0].imdb)
    }

    @Test
    fun `an AniList id finds its movie`() = runBlocking {
        val rows = map.entriesFor(null, null, "anilist:2000")
        assertEquals(777, rows.single().tmdbMovie)
    }

    @Test
    fun `a MyAnimeList id gives the TMDB show and its season`() = runBlocking {
        assertEquals(26209 to 1, map.tmdbForMal(290))
    }

    @Test
    fun `an IMDb id is found under each of its ids`() = runBlocking {
        val rows = map.entriesFor(null, "tt0000001", "tt0000001")
        assertEquals(1, rows.size)
        assertEquals(12, rows[0].offset)
    }

    @Test
    fun `an unknown show finds nothing`() = runBlocking {
        assertTrue(map.entriesFor(null, null, "kitsu:123456").isEmpty())
    }

    @Test
    fun `a new index replaces the old one`() = runBlocking {
        map.writeIndex(Buffer().writeUtf8("[{\"anilist_id\":5,\"themoviedb_id\":{\"tv\":42}}]"))
        assertEquals(emptyList<AnimeMapRow>(), map.entriesFor(null, null, "kitsu:265"))
        assertEquals(42, map.entriesFor(null, null, "anilist:5").single().tmdbTv)
    }
}
