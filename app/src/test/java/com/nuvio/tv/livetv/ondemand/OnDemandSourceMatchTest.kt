package com.nuvio.tv.livetv.ondemand

import android.database.sqlite.SQLiteDatabase
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbFindResponse
import com.nuvio.tv.data.remote.api.TmdbFindResult
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import retrofit2.Response

/** Titles opened in Nuvio, looked up in a real catalog database (M3U entries, so nothing is fetched). */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class OnDemandSourceMatchTest {
    private lateinit var db: OnDemandDatabase
    private lateinit var repository: OnDemandRepository
    private val languages = mockk<OnDemandLanguages>()
    private val tmdb = mockk<TmdbService>()
    private val user = MutableStateFlow(LiveUserState())
    private val settings = MutableStateFlow(LiveTvSettings())
    private val fixes = MutableStateFlow("")

    @Before fun open() {
        RuntimeEnvironment.getApplication().deleteDatabase(FILE)
        start()
        coEvery { languages.names(any(), any()) } returns null
        coEvery { tmdb.ensureTmdbId(any(), any(), any()) } returns null
    }

    @After fun close() { db.close() }

    private fun start() {
        db = OnDemandDatabase(RuntimeEnvironment.getApplication())
        db.loadPrefixes()
        val prefs = mockk<LiveTvPreferences>()
        every { prefs.settings } returns settings
        every { prefs.userState } returns user
        every { prefs.titleMatchFixes } returns fixes
        every { prefs.playlists } returns MutableStateFlow(listOf("one", "two").map { PlaylistSource(it, it, "http://list.invalid/$it.m3u") })
        repository = OnDemandRepository(RuntimeEnvironment.getApplication(), db, prefs, mockk(), languages)
    }

    private fun movie(id: String, name: String, year: Int? = null, tmdbId: String? = null, group: String = "a", provider: String = "one") =
        VodItem(provider, VodKind.MOVIE, "m3u:http://host.invalid/movie/$id.mkv", name, null, group, "mkv", tmdbId, year, null, 0)

    private fun show(name: String, year: Int? = null, tmdbId: String? = null) =
        VodItem("one", VodKind.SERIES, "m3u:$name|a", name, null, "a", null, tmdbId, year, null, 0)

    private fun save(vararg items: VodItem, keys: Boolean = true) {
        items.groupBy { it.playlistId to it.kind }.forEach { (key, list) ->
            db.replace(key.first, key.second, list.map { it.categoryId }.distinct().map { it to "Group $it" }, list.asSequence())
        }
        val shows = items.filter { it.kind == VodKind.SERIES }
        if (shows.isNotEmpty()) db.replaceM3uEpisodes("one", shows.asSequence().flatMap { s ->
            val seasons = VodTitleKeys.namedSeason(s.name)?.let { listOf(it) } ?: listOf(1, 2)
            seasons.asSequence().map { n -> M3uEpisodeRow(s.id, n, 3, "Episode 3", "http://host.invalid/series/${s.name.hashCode()}-$n.mkv", null) }
        })
        if (keys) fill()
    }

    private fun fill() { while (db.fillTitleKeys(2) > 0) Unit }

    private fun movies(title: String, year: Int? = null, tmdbId: String? = null, videoId: String? = null) = runBlocking {
        repository.sourcesFor("movie", tmdbId, title, year, null, null, videoId).map { it.title }.toSet()
    }

    private fun episodes(title: String, year: Int? = 2011, tmdbId: String? = null, videoId: String? = null, season: Int = 1) = runBlocking {
        repository.sourcesFor("series", tmdbId, title, year, season, 3, videoId).map { it.title }.toSet()
    }

    @Test fun `every way a provider writes the name is found`() {
        val names = listOf("Game of Thrones", "Game of Thrones (Latino)", "Game of Thrones (Castellano)", "Game of Thrones S01")
        save(*names.map { show(it) }.toTypedArray(), show("Game of Thrones - Juego de Tronos", year = 2011), show("Vikings"))
        assertEquals(names.toSet(), episodes("Game of Thrones"))
        // Season 2 isn't in the copy listed as season 1.
        assertEquals(names.toSet() - "Game of Thrones S01", episodes("Game of Thrones", season = 2))
    }

    @Test fun `the part before a dash is used when nothing has the whole name`() {
        save(show("Game of Thrones - Juego de Tronos", year = 2011))
        assertEquals(setOf("Game of Thrones - Juego de Tronos"), episodes("Game of Thrones"))
        assertEquals(emptySet<String>(), episodes("Game of Thrones", year = 1990))
    }

    @Test fun `a title listed only under its translated name is found by its other names`() {
        save(show("Juego de Tronos"))
        assertEquals(emptySet<String>(), episodes("Game of Thrones"))
        coEvery { languages.names(VodKind.SERIES, 1399) } returns OnDemandLanguages.Names(listOf("Game of Thrones", "Juego de Tronos"), 2011)
        assertEquals(setOf("Juego de Tronos"), episodes("Game of Thrones", tmdbId = "1399"))
    }

    @Test fun `an Arabic film opened under its English name is found, before and after its keys`() {
        save(movie("1", "حدوتة 2026", 2026), movie("2", "حدوتة مصرية", 1982), keys = false)
        coEvery { languages.names(VodKind.MOVIE, 1658555) } returns OnDemandLanguages.Names(listOf("Hadoota", "حدوتة"), 2026)
        assertEquals(setOf("حدوتة 2026"), movies("Hadoota", 2026, tmdbId = "1658555"))
        fill()
        assertEquals(setOf("حدوتة 2026"), movies("Hadoota", 2026, tmdbId = "1658555"))
    }

    @Test fun `a saved Fix Match pick is offered with no remembered link, also after a refresh, unless hidden`() {
        val odd = movie("1", "حكاية")
        save(odd)
        fixes.value = org.json.JSONObject().put("vod:${odd.uid}",
            org.json.JSONObject().put("id", "tt43638234").put("im", "tt43638234").put("tm", 1658555).toString()).toString()
        assertEquals(setOf("حكاية"), movies("Hadoota", 2026, videoId = "tt43638234"))
        assertEquals(setOf("حكاية"), movies("Hadoota", 2026, tmdbId = "1658555", videoId = "tmdb:1658555"))
        assertEquals(emptySet<String>(), movies("Heat", 1995, videoId = "tt0113277"))
        save(odd, movie("2", "Heat", 1995))
        assertEquals(setOf("حكاية"), movies("Hadoota", 2026, videoId = "tt43638234"))
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:a"))
        assertEquals(emptySet<String>(), movies("Hadoota", 2026, videoId = "tt43638234"))
    }

    @Test fun `accents and ampersands are found from the index`() {
        save(movie("1", "Amélie"), movie("2", "Fast & Furious"))
        assertEquals(setOf("Amélie"), movies("Amelie"))
        assertEquals(setOf("Fast & Furious"), movies("Fast and Furious"))
        coVerify(exactly = 0) { languages.names(any(), any()) }
    }

    @Test fun `titles are found before their keys are worked out`() {
        save(movie("1", "Fast & Furious"), movie("2", "4K - You (Latino)"), keys = false)
        assertEquals(setOf("Fast & Furious"), movies("Fast and Furious"))
        assertEquals(setOf("4K - You (Latino)"), movies("You"))
    }

    @Test fun `a tvdb id finds the provider's TMDB id`() = runBlocking {
        val api = mockk<TmdbApi>()
        coEvery { api.findByExternalId("121361", any(), "tvdb_id") } returns Response.success(TmdbFindResponse(tvResults = listOf(TmdbFindResult(1399))))
        val id = TmdbService(api).tmdbIdFor("tvdb:121361:1:3", "series")
        assertEquals("1399", id)
        save(show("GOT HD", tmdbId = "1399"))
        assertEquals(setOf("GOT HD"), repository.sourcesFor("series", id, "Something Else", 2011, 1, 3, "tvdb:121361:1:3").map { it.title }.toSet())
    }

    @Test fun `a hidden copy never stands in for a visible one`() {
        save(movie("1", "Heat 4K", 1995, group = "hidden"), movie("2", "Heat (Latino)", 1995), movie("3", "Heat", 1995, provider = "two"))
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:hidden"), hiddenPlaylists = setOf("two"))
        assertEquals(setOf("Heat (Latino)"), movies("Heat", 1995))
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:hidden", "movie:one:a"), hiddenPlaylists = setOf("two"))
        assertEquals(emptySet<String>(), movies("Heat", 1995))
    }

    @Test fun `short titles aren't lost among names that contain them`() {
        save(*(1..200).map { movie("$it", "You $it") }.toTypedArray(), movie("you", "4K - You (Latino)", 2018))
        assertEquals(setOf("4K - You (Latino)"), movies("You", 2018))
    }

    @Test fun `remakes with different years stay apart, also from Continue Watching which has no year`() {
        save(movie("1", "Dune (1984)", 1984), movie("2", "Dune (2021)", 2021))
        assertEquals(setOf("Dune (2021)"), movies("Dune", 2021))
        coEvery { languages.names(VodKind.MOVIE, 438631) } returns OnDemandLanguages.Names(listOf("Dune"), 2021)
        assertEquals(setOf("Dune (2021)"), movies("Dune", tmdbId = "438631"))
    }

    @Test fun `a remembered copy is offered whatever it's called, unless hidden or locked`() = runBlocking {
        val odd = movie("1", "Pelicula 77")
        save(odd)
        repository.rememberCopy(odd, setOf("tt0113277"))
        assertEquals(setOf("Pelicula 77"), movies("Heat", 1995, videoId = "tt0113277"))
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:a"))
        assertEquals(emptySet<String>(), movies("Heat", 1995, videoId = "tt0113277"))
        user.value = LiveUserState(lockedGroups = setOf("vod:movie:one:a"))
        settings.value = LiveTvSettings(parentalPin = "1234")
        assertEquals(emptySet<String>(), movies("Heat", 1995, videoId = "tt0113277"))
        // The provider's own id names the copy, with the same limits.
        assertEquals(emptySet<String>(), movies("Heat", videoId = "nuviovod:${odd.uid}"))
        user.value = LiveUserState()
        assertEquals(setOf("Pelicula 77"), movies("Heat", videoId = "nuviovod:${odd.uid}"))
    }

    @Test fun `Find in On Demand lists the copies by any of the title's names, and a picked one is offered until reset`() = runBlocking {
        val film = movie("1", "حدوتة 2026", 2026)
        val odd = movie("2", "Pelicula 77")
        save(film, odd, movie("3", "Pelicula 78", group = "hidden"))
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:hidden"))
        coEvery { tmdb.ensureTmdbId(any(), any(), any()) } returns "1658555"
        coEvery { languages.names(VodKind.MOVIE, 1658555) } returns OnDemandLanguages.Names(listOf("Hadoota", "حدوتة"), 2026)
        val find = VodFindCopyViewModel(repository, repository.prefs, tmdb)
        val title = FindCopyTitle("tt43638234", "movie", "Hadoota", null, null)
        assertEquals(true, find.offered(title))
        assertEquals(false, find.offered(title.copy(videoId = "nuviovod:${film.uid}")))
        assertEquals(listOf("حدوتة 2026"), find.search(title, "Hadoota").map { it.name })
        // Typed words are looked for as they are, and hidden groups stay hidden.
        assertEquals(listOf("Pelicula 77"), find.search(title, "pelicula").map { it.name })
        assertEquals(emptyList<String>(), find.search(title, "nothing like it").map { it.name })
        find.pick(title, odd)
        assertEquals(setOf(odd.uid), find.current(title))
        assertEquals(true, "Pelicula 77" in movies("Hadoota", 2026, tmdbId = "1658555", videoId = "tt43638234"))
        find.reset(title)
        assertEquals(emptySet<String>(), find.current(title))
        assertEquals(setOf("حدوتة 2026"), movies("Hadoota", 2026, tmdbId = "1658555", videoId = "tt43638234"))
    }

    @Test fun `a copy moved to another title, or whose id was reused, is no longer offered for the first`() = runBlocking {
        val odd = movie("1", "Pelicula 77")
        save(odd)
        repository.rememberCopy(odd, setOf("tt1", "tmdb:1"))
        repository.rememberCopy(odd, setOf("tt2", "tmdb:2"))
        assertEquals(emptyList<LinkedCopy>(), db.linkedCopies(VodKind.MOVIE, setOf("tt1", "tmdb:1")))
        assertEquals(1, db.linkedCopies(VodKind.MOVIE, setOf("tt2")).size)
        save(odd.copy(name = "Another Film"))
        assertEquals(emptyList<LinkedCopy>(), db.linkedCopies(VodKind.MOVIE, setOf("tt2")))
    }

    @Test fun `links go with their playlist and stay while it is only switched off`() {
        val one = movie("1", "Pelicula 77")
        val two = one.copy(playlistId = "two")
        save(one, two)
        db.saveLink(one, setOf("tt1"), false)
        db.saveLink(two, setOf("tt1"), false)
        // Switched off: the catalog goes, the link waits for it.
        db.removeExcept(setOf("two"))
        db.removeLinksExcept(setOf("one", "two"))
        assertEquals(listOf("two"), db.linkedCopies(VodKind.MOVIE, setOf("tt1")).map { it.item.playlistId })
        save(one)
        assertEquals(2, db.linkedCopies(VodKind.MOVIE, setOf("tt1")).size)
        // Removed: gone, even if a playlist with that id came back.
        db.removeLinksExcept(setOf("two"))
        save(one)
        assertEquals(listOf("two"), db.linkedCopies(VodKind.MOVIE, setOf("tt1")).map { it.item.playlistId })
    }

    @Test fun `Continue Watching resumes the copy last played, not one only opened`() = runBlocking {
        val hd = movie("1", "Heat HD", 1995)
        val uhd = movie("2", "Heat 4K", 1995)
        save(hd, uhd)
        repository.rememberCopy(hd, setOf("tt0113277"))
        assertNull(repository.resumeItem(tmdb, "tt0113277", "movie", null))
        repository.notePlayed(tmdb, "tt0113277", "movie", uhd.uid)
        assertEquals(uhd.uid, repository.resumeItem(tmdb, "tt0113277", "movie", null)?.uid)
        repository.notePlayed(tmdb, "tt0113277", "movie", hd.uid)
        assertEquals(hd.uid, repository.resumeItem(tmdb, "tt0113277", "movie", null)?.uid)
        // Opened again from On Demand: still the one last played.
        repository.rememberCopy(hd, setOf("tt0113277"))
        assertEquals(hd.uid, repository.resumeItem(tmdb, "tt0113277", "movie", null)?.uid)
        user.value = LiveUserState(vodHiddenCategories = setOf("movie:one:a"))
        assertNull(repository.resumeItem(tmdb, "tt0113277", "movie", null))
        user.value = LiveUserState()
        // Then watched from an addon: the usual source list again.
        repository.notePlayed(tmdb, "tt0113277", "movie", null)
        assertNull(repository.resumeItem(tmdb, "tt0113277", "movie", null))
    }

    @Test fun `Continue Watching resumes by another id of the title, by its own id, and only the right season`() = runBlocking {
        val first = show("Game of Thrones S01")
        save(first)
        coEvery { tmdb.ensureTmdbId("tvdb:121361", any(), any()) } returns "1399"
        coEvery { tmdb.ensureTmdbId("tt0944947", any(), any()) } returns "1399"
        repository.notePlayed(tmdb, "tvdb:121361", "series", first.uid)
        assertEquals(first.uid, repository.resumeItem(tmdb, "tt0944947", "series", 1)?.uid)
        assertNull(repository.resumeItem(tmdb, "tt0944947", "series", 2))
        assertEquals(first.uid, repository.resumeItem(tmdb, "nuviovod:${first.uid}", "series", 1)?.uid)
    }

    @Test fun `new title tags work out the keys again`() {
        save(*(1..20).map { movie("$it", "my flix - Film number $it") }.toTypedArray())
        db.learnPrefixes("one")
        fill()
        assertEquals(setOf("my flix - Film number 7"), movies("Film number 7"))
    }

    @Test fun `a version 14 database is upgraded with everything kept`() {
        db.close()
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(FILE)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(FILE).apply { parentFile?.mkdirs() }, null).use { old ->
            VERSION_14.forEach { old.execSQL(it) }
            old.execSQL("INSERT INTO items (pl, kind, id, name, norm, cat, ext, year, added, h) VALUES ('one', 'movie', 'm3u:http://host.invalid/movie/9.mkv', 'Amélie (Latino)', 'amélielatino', 'a', 'mkv', 2001, 5, 77)")
            old.execSQL("INSERT INTO categories VALUES ('one', 'movie', 'a', 'Films', 0)")
            old.execSQL("INSERT INTO posters VALUES ('movie:one:9', 'http://poster.invalid/9.jpg', 1, 'Amelie')")
            old.execSQL("INSERT INTO poster_fix VALUES ('movie:one:9', 'Amelie', 2001)")
            old.execSQL("INSERT INTO prefixes VALUES ('one', 'my flix')")
            old.version = 14
        }
        start()
        assertEquals(16, db.readableDatabase.version)
        assertEquals(1, db.count("one", VodKind.MOVIE))
        assertEquals("Films", db.categoryName("one", VodKind.MOVIE, "a"))
        assertEquals("http://poster.invalid/9.jpg", db.cachedPoster("movie:one:9")?.first)
        assertEquals("Amelie" to 2001, db.posterFix("movie:one:9"))
        assertTrue("my flix" in OnDemandDatabase.knownPrefixes)
        assertEquals(1, db.fillTitleKeys(300))
        assertEquals(0, db.fillTitleKeys(300))
        assertEquals(setOf("Amélie (Latino)"), movies("Amelie", 2001))
        db.readableDatabase.rawQuery("SELECT h FROM items", null).use { c -> c.moveToFirst(); assertEquals(77L, c.getLong(0)) }
        assertEquals(emptyList<LinkedCopy>(), db.linkedCopies(VodKind.MOVIE, setOf("tt1")))
    }

    private companion object {
        const val FILE = "livetv_on_demand.db"

        /** The tables as version 14 created them. */
        val VERSION_14 = listOf(
            """CREATE TABLE items (pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, norm TEXT NOT NULL,
                icon TEXT, cat TEXT NOT NULL, ext TEXT, tmdb TEXT, year INTEGER, rating TEXT, added INTEGER NOT NULL DEFAULT 0,
                genre TEXT, h INTEGER, stalker_ref TEXT, stalker_variant TEXT, provider_plot TEXT, provider_duration INTEGER,
                fl INTEGER, tg INTEGER, tr INTEGER, ad INTEGER, PRIMARY KEY (pl, kind, id))""",
            "CREATE INDEX items_cat ON items(kind, pl, cat)",
            "CREATE INDEX items_norm ON items(kind, norm)",
            "CREATE INDEX items_tmdb ON items(kind, tmdb)",
            "CREATE INDEX items_added ON items(kind, added)",
            "CREATE TABLE tidy_genres (k TEXT NOT NULL, tmdb TEXT NOT NULL, norm TEXT, year INTEGER, bits INTEGER NOT NULL)",
            "CREATE TABLE posters (uid TEXT PRIMARY KEY, poster TEXT, checked INTEGER NOT NULL, title TEXT)",
            "CREATE TABLE prefixes (pl TEXT NOT NULL, prefix TEXT NOT NULL, PRIMARY KEY (pl, prefix))",
            "CREATE TABLE poster_fix (uid TEXT PRIMARY KEY, title TEXT NOT NULL, year INTEGER)",
            "CREATE TABLE m3u_episodes (pl TEXT NOT NULL, series TEXT NOT NULL, season INTEGER NOT NULL, episode INTEGER NOT NULL, title TEXT NOT NULL, url TEXT NOT NULL, image TEXT)",
            "CREATE TABLE matches (uid TEXT PRIMARY KEY, meta TEXT NOT NULL, detailed INTEGER NOT NULL DEFAULT 0)",
            "CREATE TABLE langs (k TEXT PRIMARY KEY, lang TEXT NOT NULL, checked INTEGER NOT NULL)",
            "CREATE TABLE categories (pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, position INTEGER NOT NULL, PRIMARY KEY (pl, kind, id))"
        )
    }
}
