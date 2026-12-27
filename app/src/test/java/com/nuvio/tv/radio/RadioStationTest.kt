package com.nuvio.tv.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading Radio Browser's station list, and a station's trip through Music's player and back. */
class RadioStationTest {

    private val sample = """
        [
          {"stationuuid":"a1b2","name":" Radio One ","url":"http://example.com/raw","url_resolved":"https://example.com/live.mp3",
           "favicon":"https://example.com/logo.png","country":"Netherlands","countrycode":"NL","tags":"pop, rock,,news",
           "codec":"MP3","bitrate":128},
          {"stationuuid":"c3d4","name":"Fallback FM","url":"http://example.com/stream","url_resolved":"","favicon":"","tags":""},
          {"stationuuid":"a1b2","name":"Repeat","url_resolved":"https://example.com/other"},
          {"stationuuid":"","name":"No id","url_resolved":"https://example.com/x"},
          {"stationuuid":"e5f6","name":"Not a stream","url_resolved":"rtmp://example.com/x"}
        ]
    """.trimIndent()

    @Test
    fun `reads usable stations and drops broken ones and repeats`() {
        val stations = RadioStation.listFromJson(sample)
        assertEquals(listOf("a1b2", "c3d4"), stations.map { it.id })
        val first = stations[0]
        assertEquals("Radio One", first.name)
        assertEquals("https://example.com/live.mp3", first.streamUrl)
        assertEquals(listOf("pop", "rock", "news"), first.tags)
        assertEquals("Netherlands · pop · rock", first.subtitle)
        assertEquals(128, first.bitrate)
    }

    @Test
    fun `falls back to the plain url and keeps no blank logo`() {
        val second = RadioStation.listFromJson(sample)[1]
        assertEquals("http://example.com/stream", second.streamUrl)
        assertNull(second.logoUrl)
        assertEquals("", second.subtitle)
    }

    @Test
    fun `a stored station reads back the same`() {
        val station = RadioStation.listFromJson(sample)[0]
        assertEquals(station, RadioStation.fromJson(station.toJson()))
    }

    @Test
    fun `garbage gives no stations`() {
        assertTrue(RadioStation.listFromJson("not json").isEmpty())
    }

    @Test
    fun `a station plays as a radio song`() {
        val song = RadioStation.listFromJson(sample)[0].toSong()
        assertTrue(RadioStation.isRadio(song))
        assertEquals("https://example.com/live.mp3", song.localUri)
        assertFalse(RadioStation.isRadio(song.copy(videoId = "dQw4w9WgXcQ")))
        assertFalse(RadioStation.isRadio(null))
    }

    @Test
    fun `a music note tile kept with a pinned station is not its logo`() {
        val station = RadioStation("tile-test", "A", "https://a.example/s", "android.resource://com.nuvio.tv/drawable/radio_logo_placeholder")
        assertEquals("https://a.example/logo.png", RadioLogos.logoFor(station, mapOf("tile-test" to "https://a.example/logo.png")))
        assertEquals("", RadioLogos.logoFor(station, emptyMap())) // the tile itself needs a Context
    }

    @Test
    fun `a sharp logo comes first, then the blurry one, then the tile`() {
        val sharp = "https://a.example/apple-touch-icon.png"
        val blurry = RadioStation("s", "A", "https://a.example/s", "https://a.example/favicon.ico")
        assertEquals(sharp, RadioLogos.logoFor(blurry, mapOf("s" to sharp)))
        assertEquals(blurry.logoUrl, RadioLogos.logoFor(blurry, mapOf("s" to "")))
        // A logo the check couldn't read gives way to the site's, but is still tried before the tile.
        val unread = blurry.copy(logoUrl = "https://a.example/logo.svg")
        val check = RadioLogos.OWN + "s" to RadioLogos.UNREADABLE
        assertEquals(sharp, RadioLogos.logoFor(unread, mapOf(check, "s" to sharp)))
        assertEquals(unread.logoUrl, RadioLogos.logoFor(unread, mapOf(check, "s" to "")))
        // A blank dot is no logo.
        assertEquals("", RadioLogos.logoFor(unread, mapOf(RadioLogos.OWN + "s" to RadioLogos.DOT)))
    }
}
