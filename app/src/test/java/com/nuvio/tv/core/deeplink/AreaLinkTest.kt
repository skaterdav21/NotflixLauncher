package com.nuvio.tv.core.deeplink

import com.nuvio.tv.core.deeplink.AreaLink.Area
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AreaLinkTest {
    @Test
    fun readsWhatToPlay() {
        assertEquals(AreaLink.MusicPlaylist("Road Trip"), AreaLink.parse("nuvio://music/playlist/Road%20Trip"))
        assertEquals(AreaLink.MusicPlaylist("Rock/Pop + More"), AreaLink.parse("nuvio://music/playlist/Rock/Pop + More"))
        assertEquals(AreaLink.MusicSong("navidrome:a1b2"), AreaLink.parse("nuvio://music/song/navidrome:a1b2"))
        assertEquals(AreaLink.NuTubeVideo("dQw4w9WgXcQ"), AreaLink.parse("nuvio://nutube/video/dQw4w9WgXcQ"))
        assertEquals(AreaLink.NuTubePlaylist("PLabc-_1"), AreaLink.parse("nuvio://nutube/playlist/PLabc-_1"))
        assertEquals(AreaLink.NuTubeChannel("UCabc"), AreaLink.parse("nuvio://nutube/channel/UCabc"))
        assertEquals(AreaLink.LiveTv("nuvio://livetv/channel/BBC%20One"), AreaLink.parse("nuvio://livetv/channel/BBC One"))
        assertEquals(AreaLink.MusicPlay(""), AreaLink.parse("nuvio://music/play"))
    }

    @Test
    fun readsSearches() {
        assertEquals(AreaLink.Search(Area.MAIN, "the office"), AreaLink.parse("nuvio://search?q=the+office"))
        assertEquals(AreaLink.Search(Area.MUSIC, "daft punk"), AreaLink.parse("nuvio://music/search?q=daft punk"))
        assertEquals(AreaLink.Search(Area.NUTUBE, "r&b"), AreaLink.parse("nuvio://nutube/search?q=r%26b"))
        assertEquals(AreaLink.Search(Area.LIVE_TV, "cnn"), AreaLink.parse("nuvio://livetv/search?q=cnn"))
        assertNull(AreaLink.parse("nuvio://search?q="))
    }

    @Test
    fun leavesOtherLinksAlone() {
        assertNull(AreaLink.parse("nuvio://tv/tt0944947"))
        assertNull(AreaLink.parse("nuvio://tmdb/movie/603"))
        assertNull(AreaLink.parse("nuvio://music.example.com/manifest.json"))
        assertNull(AreaLink.parse("stremio://search?q=x"))
        assertNull(AreaLink.parse("nuvio://music/playlist"))
    }
}
