package com.nuvio.tv.core.discover

import com.nuvio.tv.core.image.DiscoverMixArt
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.DiscoverMix
import com.nuvio.tv.domain.model.DiscoverMixShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverMixCatalogTest {
    private val words = DiscoverMixHomeWords(
        kind = "Mix",
        shows = { "$it shows" },
        about = { "From ${it.joinToString(" + ")}" }
    )

    @Test
    fun `each mix is a dealt card with its shows across the hero`() {
        val mix = DiscoverMix(
            "m", "Sitcoms",
            listOf(
                DiscoverMixShow("a", "A", poster = "pa", genres = listOf("Comedy", "Drama")),
                DiscoverMixShow("b", "B", poster = "pb", backdrop = "bb", genres = listOf("Comedy"))
            )
        )
        val collection = discoverMixCollection("Mixes", listOf(mix), words)
        val folder = collection.folders.single()
        assertEquals(DiscoverMixCatalogProvider.COLLECTION_ID, collection.id)
        assertEquals("m", folder.id)
        assertEquals("Sitcoms", folder.title)
        assertEquals(PosterShape.LANDSCAPE, folder.tileShape)
        assertEquals("deck", DiscoverMixArt.kind(folder.coverImageUrl!!))
        assertEquals(listOf("l", "pa", "pa", "pb"), DiscoverMixArt.pictures(folder.coverImageUrl!!))
        assertEquals("hero", DiscoverMixArt.kind(folder.heroBackdropUrl!!))
        assertEquals(listOf("pa", "bb"), DiscoverMixArt.pictures(folder.heroBackdropUrl!!))
        val tile = folder.discoverMix!!
        assertEquals("Mix", tile.kind)
        assertEquals("2 shows", tile.shows)
        assertEquals("From A + B", tile.about)
        assertEquals("Comedy", tile.genre)
        assertEquals(listOf("r", "pa", "pa", "pb"), DiscoverMixArt.pictures(tile.deckMirrored!!))
    }

    @Test
    fun `more mixes deals from every mix and leaves out each mix's own lead picture`() {
        fun show(id: String) = DiscoverMixShow(id, id.uppercase(), poster = "p$id", backdrop = "b$id")
        val first = DiscoverMix("m1", "Sitcoms", listOf(show("a"), show("b"), show("c")))
        val second = DiscoverMix("m2", "Cop shows", listOf(show("d"), show("e")))
        assertEquals(listOf("e", "b", "c"), discoverMoreMixesShows(listOf(first, second)).map { it.id })
        val lone = DiscoverMix("m", "One", listOf(show("a")))
        assertEquals(listOf("a"), discoverMoreMixesShows(listOf(lone)).map { it.id })
    }

    @Test
    fun `the hero shows logos only when every show it names has one`() {
        val some = DiscoverMix("m", "M", listOf(DiscoverMixShow("a", "A", logo = "la"), DiscoverMixShow("b", "B")))
        val all = some.copy(shows = some.shows.map { it.copy(logo = "l" + it.id) })
        assertTrue(discoverMixCollection("Mixes", listOf(some), words).folders.single().discoverMix!!.logos.isEmpty())
        assertEquals(listOf("la", "lb"), discoverMixCollection("Mixes", listOf(all), words).folders.single().discoverMix!!.logos)
    }

    @Test
    fun `picture address keeps every url intact and holds four at most`() {
        val urls = listOf("https://x/a b.jpg?w=1&h=2", "https://y/%20z.png", "https://x/c", "https://x/d", "https://x/e")
        val address = DiscoverMixArt.url(urls)!!
        assertTrue(DiscoverMixArt.handles(address))
        assertFalse(DiscoverMixArt.handles(urls[0]))
        assertEquals(urls.take(4), DiscoverMixArt.pictures(address))
        assertEquals(urls.take(3), DiscoverMixArt.pictures(DiscoverMixArt.hero(urls)!!))
        assertEquals(listOf("l", "-") + urls.take(4), DiscoverMixArt.pictures(DiscoverMixArt.deck(null, urls, mirrored = false)!!))
    }

    @Test
    fun `no artwork gives no address, and repeats count once`() {
        assertNull(DiscoverMixArt.url(emptyList()))
        assertNull(DiscoverMixArt.url(listOf("")))
        assertNull(DiscoverMixArt.hero(emptyList()))
        assertNull(DiscoverMixArt.deck(null, emptyList(), mirrored = false))
        assertEquals(listOf("a"), DiscoverMixArt.pictures(DiscoverMixArt.url(listOf("a", "a"))!!))
    }

    @Test
    fun `an empty mix still shows a tile`() {
        val folder = discoverMixCollection("Mixes", listOf(DiscoverMix("m", "Empty")), words).folders.single()
        assertNull(folder.coverImageUrl)
        assertNull(folder.heroBackdropUrl)
        assertEquals("", folder.discoverMix!!.about)
    }
}
