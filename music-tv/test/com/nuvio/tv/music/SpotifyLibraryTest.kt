package com.nuvio.tv.music

import com.nuvio.tv.music.spotifyweb.Query
import com.nuvio.tv.music.spotifyweb.SpotifyPage
import com.nuvio.tv.music.spotifyweb.SpotifyToken
import com.nuvio.tv.music.spotifyweb.allPages
import com.nuvio.tv.music.spotifyweb.parseLiked
import com.nuvio.tv.music.spotifyweb.parsePlaylists
import com.nuvio.tv.music.spotifyweb.parseTracks
import com.nuvio.tv.music.spotifyweb.queryIdsIn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Reading what Spotify's web player is sent. The first two answers are BitChord Desktop Revived's own test data. */
class SpotifyLibraryTest {
    private fun json(text: String) = Json.parseToJsonElement(text.trimIndent()).jsonObject

    @Test
    fun `playlists keep their name, owner and widest cover, and folders are left out`() {
        val page = parsePlaylists(json("""
            {"data":{"me":{"libraryV3":{"totalCount":2,"items":[
              {"item":{"__typename":"PlaylistResponseWrapper","_uri":"spotify:playlist:abc","data":{
                "__typename":"Playlist","name":"Road","ownerV2":{"data":{"name":"Amit"}},
                "images":{"items":[{"sources":[{"url":"small","width":60},{"url":"large","width":640},{"url":"middle","width":300}]}]}}}},
              {"item":{"__typename":"LibraryFolderResponseWrapper","_uri":"spotify:folder:f","data":{"__typename":"Folder","name":"Old"}}}
            ]}}}}
        """))
        assertEquals(2, page.total)
        assertEquals(2, page.read)
        val playlist = page.items.single()
        assertEquals(listOf("abc", "Road", "Amit", "large"), listOf(playlist.id, playlist.name, playlist.owner, playlist.imageUrl))
    }

    @Test
    fun `a playlist's tracks are read, and its podcast episodes skipped`() {
        val page = parseTracks(json("""
            {"data":{"playlistV2":{"content":{"totalCount":2,"items":[
              {"itemV2":{"data":{"name":"Song","uri":"spotify:track:t1",
                "artists":{"items":[{"profile":{"name":"Artist"}},{"profile":{"name":"Guest"}}]},
                "albumOfTrack":{"name":"Album","coverArt":{"sources":[{"url":"https://img"}]}},
                "duration":{"totalMilliseconds":180000}}}},
              {"itemV2":{"data":{"name":"Talk","uri":"spotify:episode:e1"}}}
            ]}}}}
        """))
        val track = page.items.single()
        assertEquals(listOf<Any?>("t1", "Song", "Artist, Guest", "Album", 180000, "https://img"),
            listOf(track.id, track.title, track.artist, track.album, track.durationMs, track.imageUrl))
        assertEquals("3:00", track.toPendingSong().durationText)
    }

    @Test
    fun `Liked Songs are read`() {
        val page = parseLiked(json("""
            {"data":{"me":{"library":{"tracks":{"totalCount":412,"items":[
              {"track":{"_uri":"spotify:track:t2","data":{"name":"Loved","artists":{"items":[{"profile":{"name":"Artist"}}]},"trackDuration":{"totalMilliseconds":61000}}}}
            ]}}}}}
        """))
        assertEquals(412, page.total)
        assertEquals("t2", page.items.single().id)
        assertEquals(61000, page.items.single().durationMs)
    }

    @Test
    fun `every page is read, and an empty one ends it`() = runBlocking {
        val asked = ArrayList<Int>()
        val seen = ArrayList<Int>()
        val all = allPages(onPage = { seen += it.size }) { offset ->
            asked += offset
            // The second page holds something that isn't a song.
            SpotifyPage(if (offset == 100) List(99) { it } else List(minOf(100, 250 - offset)) { it }, 250, minOf(100, 250 - offset))
        }
        assertEquals(listOf(0, 100, 200), asked)
        assertEquals(listOf(100, 199, 249), seen)
        assertEquals(249, all.size)
        assertEquals(0, allPages { SpotifyPage(emptyList<Int>(), 10, 0) }.size)
    }

    @Test
    fun `a signed-out visitor's token isn't taken`() {
        assertNull(SpotifyToken.readAccessToken("""{"accessToken":"a","isAnonymous":true}""", 0))
        assertNull(SpotifyToken.readAccessToken("<html>", 0))
        assertEquals(Triple("a", 5000L, "c"),
            SpotifyToken.readAccessToken("""{"accessToken":"a","isAnonymous":false,"accessTokenExpirationTimestampMs":5000,"clientId":"c"}""", 1000))
    }

    @Test
    fun `the queries' new ids are found in the web player's script`() {
        val id = "0123456789abcdef".repeat(4)
        assertEquals(mapOf(Query.LIBRARY to id), queryIdsIn("""x=new e.l("libraryV3","query","$id",null),y=new e.l("other","query","$id",null)"""))
    }
}
