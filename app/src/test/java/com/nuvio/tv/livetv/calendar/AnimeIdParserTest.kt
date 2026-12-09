package com.nuvio.tv.livetv.calendar

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fribb-shaped fixture: a full TV entry, a TV entry with an episode offset and a list of IMDb ids, a movie, a Kitsu-only entry, and one with no ids. */
internal const val FRIBB_FIXTURE = """
[
 {"type":"TV","anidb_id":1,"anilist_id":290,"mal_id":290,"kitsu_id":265,"simkl_id":36462,
  "imdb_id":["tt0286390"],"themoviedb_id":{"tv":26209},"tvdb_id":72025,"season":{"tvdb":1,"tmdb":1}},
 {"type":"TV","anidb_id":2,"anilist_id":1000,"mal_id":1000,"kitsu_id":null,
  "imdb_id":"tt0000001","themoviedb_id":{"tv":5555},"season":{"tvdb":2,"tmdb":null},
  "episode_offset":{"tvdb":0,"tmdb":12}},
 {"type":"MOVIE","anidb_id":3,"anilist_id":2000,"imdb_id":["tt0000002"],"themoviedb_id":{"movie":777},
  "season":{"tvdb":null}},
 {"type":"TV","anidb_id":4,"anilist_id":null,"kitsu_id":99,"mal_id":null,"imdb_id":null,
  "themoviedb_id":{"tv":8888}},
 {"type":"TV","anidb_id":null,"anilist_id":null,"mal_id":null,"kitsu_id":null,"imdb_id":null,"themoviedb_id":null}
]
"""

class AnimeIdParserTest {

    private fun parse(json: String): List<AnimeMapRow> {
        val rows = ArrayList<AnimeMapRow>()
        parseFribbList(Buffer().writeUtf8(json)) { rows += it }
        return rows
    }

    @Test
    fun `reads each entry and drops the one with no ids`() {
        val rows = parse(FRIBB_FIXTURE)
        assertEquals(4, rows.size)
    }

    @Test
    fun `a full TV entry carries its ids and TMDB numbering`() {
        val row = parse(FRIBB_FIXTURE)[0]
        assertEquals(290L, row.anilist)
        assertEquals(290L, row.mal)
        assertEquals(265L, row.kitsu)
        assertEquals(1L, row.anidb)
        assertEquals(26209, row.tmdbTv)
        assertEquals(listOf("tt0286390"), row.imdbIds)
        assertEquals(1, row.season)
        assertEquals(0, row.offset)
    }

    @Test
    fun `a single IMDb string is read as a one-item list, and TheTVDB season and TMDB offset are used when TMDB has none`() {
        val row = parse(FRIBB_FIXTURE)[1]
        assertEquals(listOf("tt0000001"), row.imdbIds)
        assertEquals(2, row.season)
        assertEquals(12, row.offset)
    }

    @Test
    fun `a movie keeps its TMDB movie id, not a TV one`() {
        val row = parse(FRIBB_FIXTURE)[2]
        assertEquals(777, row.tmdbMovie)
        assertNull(row.tmdbTv)
        assertTrue("v:777" in row.keys())
    }

    @Test
    fun `an entry with no AniList id is kept for its Kitsu and TMDB ids`() {
        val row = parse(FRIBB_FIXTURE)[3]
        assertNull(row.anilist)
        assertEquals(99L, row.kitsu)
        assertEquals(8888, row.tmdbTv)
    }

    @Test
    fun `a full entry is indexed under every key it can be found by`() {
        val keys = parse(FRIBB_FIXTURE)[0].keys()
        listOf("a:290", "m:290", "k:265", "d:1", "t:26209", "i:tt0286390").forEach { assertTrue("$it missing", it in keys) }
    }

    @Test
    fun `a Calendar show is looked up by its TMDB id, its IMDb id and its anime-addon id`() {
        assertEquals(listOf("t:26209", "i:tt0286390", "k:265"), animeLookupKeys(26209, "tt0286390", "kitsu:265:3"))
    }

    @Test
    fun `a content id from another source adds no key`() {
        assertEquals(emptyList<String>(), animeLookupKeys(null, null, "tmdb:123"))
    }

    @Test
    fun `anime addon ids map to their index letter, and the episode after the id is ignored`() {
        assertEquals("k:265", animeAddonKey("kitsu:265"))
        assertEquals("k:265", animeAddonKey("kitsu:265:3"))
        assertEquals("m:290", animeAddonKey("mal:290"))
        assertEquals("a:290", animeAddonKey("anilist:290"))
        assertEquals("d:1", animeAddonKey("anidb:1"))
        assertNull(animeAddonKey("tt0286390"))
        assertNull(animeAddonKey("kitsu:abc"))
    }

    @Test
    fun `an index row reads back exactly as it was written`() {
        val original = parse(FRIBB_FIXTURE)[0]
        val buffer = Buffer()
        writeIndexRow(buffer, original)
        val read = readIndexRow(com.squareup.moshi.JsonReader.of(buffer))
        assertEquals(original, read)
    }

    @Test
    fun `an IMDb id from a series is not treated as an anime id`() {
        assertTrue(!isAnimeContentId("tt0286390"))
        assertTrue(isAnimeContentId("kitsu:265"))
    }
}
