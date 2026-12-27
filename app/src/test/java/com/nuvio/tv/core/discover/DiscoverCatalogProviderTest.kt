package com.nuvio.tv.core.discover

import android.content.Context
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.DiscoverBecause
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverPool
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.DiscoverSettings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test

class DiscoverCatalogProviderTest {
    private fun pick(id: Int, tv: Boolean = false, seed: String? = "Dune", genres: List<Int> = emptyList()) =
        DiscoverPick(id, tv, "P$id", poster = "p", backdrop = "b", released = "2020-01-01", seedName = seed, genres = genres)

    private val fullPool = DiscoverPool(
        builtAt = 1L,
        picked = listOf(pick(1), pick(2, tv = true)),
        because = listOf(DiscoverBecause("Dune", listOf(pick(3)))),
        gems = listOf(pick(4))
    )

    private fun provider(
        pool: DiscoverPool? = fullPool,
        profile: DiscoverProfile = DiscoverProfile(),
        hide: Set<String> = emptySet(),
        resolver: com.nuvio.tv.core.tmdb.TmdbCollectionSourceResolver = mockk()
    ): DiscoverCatalogProvider {
        val context = mockk<Context>(relaxed = true) {
            every { getString(any()) } returns "text"
            every { getString(any(), *anyVararg()) } returns "text"
        }
        val engine = mockk<DiscoverEngine> { every { this@mockk.pool } returns MutableStateFlow(pool) }
        val store = mockk<DiscoverStore> { every { this@mockk.profile } returns flowOf(profile) }
        val folders = mockk<DiscoverFolderSupport> {
            every { changes } returns kotlinx.coroutines.flow.emptyFlow()
            coEvery { withoutSeen(any()) } answers { firstArg<List<MetaPreview>>().filterNot { it.id in hide } }
        }
        return DiscoverCatalogProvider(artwork, context, engine, store, resolver, folders, mockk(relaxed = true), mockk(relaxed = true))
    }

    private fun startingProvider(pool: MutableStateFlow<DiscoverPool?>, saved: DiscoverPool?): DiscoverCatalogProvider {
        val context = mockk<Context>(relaxed = true) {
            every { getString(any()) } returns "text"
            every { getString(any(), *anyVararg()) } returns "text"
        }
        val engine = mockk<DiscoverEngine>(relaxed = true) {
            every { this@mockk.pool } returns pool
            coEvery { loadSaved() } answers { pool.value = saved }
        }
        val store = mockk<DiscoverStore> { every { this@mockk.profile } returns flowOf(DiscoverProfile()) }
        val folders = mockk<DiscoverFolderSupport> { every { changes } returns kotlinx.coroutines.flow.emptyFlow() }
        val sync = mockk<com.nuvio.tv.core.discover.sync.DiscoverRatingSync>(relaxed = true)
        return DiscoverCatalogProvider(artwork, context, engine, store, mockk(relaxed = true), folders, mockk(relaxed = true), dagger.Lazy { sync })
            .also { started += it }
    }

    private val started = mutableListOf<DiscoverCatalogProvider>()

    @After
    fun stopStarted() = started.forEach { it.stop() }

    @Test
    fun `the first list already holds the saved rows and an unchanged pool adds no second list`() = runBlocking {
        val pool = MutableStateFlow<DiscoverPool?>(null)
        val p = startingProvider(pool, fullPool)
        val seen = java.util.Collections.synchronizedList(mutableListOf<List<com.nuvio.tv.domain.model.Addon>>())
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { p.addonsFlow().collect { seen += it } }
        kotlinx.coroutines.delay(200)
        assertEquals(1, seen.size)
        assertEquals(
            listOf(DiscoverCatalogProvider.CATALOG_PICKED, DiscoverCatalogProvider.CATALOG_BECAUSE + 0, DiscoverCatalogProvider.CATALOG_GEMS),
            seen.first().flatMap { addon -> addon.catalogs.map { it.id } }
        )
        pool.value = fullPool.copy()
        kotlinx.coroutines.delay(200)
        assertEquals(1, seen.size)
        pool.value = fullPool.copy(gems = emptyList())
        kotlinx.coroutines.delay(200)
        assertEquals(2, seen.size)
        job.cancel()
    }

    @Test
    fun `with nothing saved the first list is empty as before`() = runBlocking {
        val p = startingProvider(MutableStateFlow(null), null)
        assertTrue(p.addonsFlow().first().isEmpty())
    }

    private val artwork = mockk<DiscoverArtwork> { coEvery { withPattern(any(), any()) } answers { firstArg() } }

    @Test
    fun `saved rows follow the poster address too`() {
        runBlocking {
            provider().catalog(
                DiscoverCatalogProvider.BASE_URL, DiscoverCatalogProvider.ADDON_ID, "Discover",
                DiscoverCatalogProvider.CATALOG_SAVED + "mood_laugh", "Name", "discover", 1, emptyMap(), "https://art/{imdb_id}"
            )
        }
        coVerify { artwork.withPattern(any(), "https://art/{imdb_id}") }
    }

    private fun DiscoverCatalogProvider.row(id: String, skip: Int = 0) = runBlocking {
        catalog(DiscoverCatalogProvider.BASE_URL, DiscoverCatalogProvider.ADDON_ID, "Discover", id, "Name", "discover", skip, emptyMap(), "")
    }

    private fun DiscoverCatalogProvider.catalogIds(profile: DiscoverProfile, pool: DiscoverPool? = fullPool) =
        addonsFor(pool, profile).flatMap { addon -> addon.catalogs.map { it.id } }

    @Test
    fun `all rows show by default`() {
        assertEquals(
            listOf(DiscoverCatalogProvider.CATALOG_PICKED, DiscoverCatalogProvider.CATALOG_BECAUSE + 0, DiscoverCatalogProvider.CATALOG_GEMS),
            provider().catalogIds(DiscoverProfile())
        )
    }

    @Test
    fun `switches take rows away and none leaves no addon`() {
        val off = DiscoverSettings(pickedRow = false, becauseRow = false, gemsRow = false)
        assertTrue(provider().addonsFor(fullPool, DiscoverProfile(settings = off)).isEmpty())
    }

    @Test
    fun `no pool yet means no rows and an empty section never shows`() {
        assertTrue(provider().addonsFor(null, DiscoverProfile()).isEmpty())
        assertTrue(provider().addonsFor(DiscoverPool(), DiscoverProfile()).isEmpty())
    }

    @Test
    fun `saved slices become rows and unknown ones are ignored`() {
        val settings = DiscoverSettings(pickedRow = false, becauseRow = false, gemsRow = false, savedSlices = listOf("mood_laugh", "gone"))
        assertEquals(listOf(DiscoverCatalogProvider.CATALOG_SAVED + "mood_laugh"), provider().catalogIds(DiscoverProfile(settings = settings)))
    }

    @Test
    fun `a saved row whose whole subject is left out does not show`() {
        val settings = DiscoverSettings(
            pickedRow = false, becauseRow = false, gemsRow = false,
            savedSlices = listOf("language_ja", "genre_16", "mood_laugh"),
            leaveOutGenres = setOf(16), leaveOutLanguages = setOf("ja")
        )
        assertEquals(listOf(DiscoverCatalogProvider.CATALOG_SAVED + "mood_laugh"), provider().catalogIds(DiscoverProfile(settings = settings)))
    }

    @Test
    fun `a saved row left out after saving loads empty`() {
        val profile = DiscoverProfile(settings = DiscoverSettings(savedSlices = listOf("language_ja"), leaveOutLanguages = setOf("ja")))
        assertTrue(provider(profile = profile).row(DiscoverCatalogProvider.CATALOG_SAVED + "language_ja").items.isEmpty())
    }

    @Test
    fun `the Discover page offers no tile for a left out language`() {
        val provider = provider()
        val japanese = DiscoverSlices.byId("language_ja")!!
        assertTrue(provider.offered(japanese))
        provider.addonsFor(fullPool, DiscoverProfile(settings = DiscoverSettings(leaveOutLanguages = setOf("ja"))))
        assertFalse(provider.offered(japanese))
        assertTrue(provider.offered(DiscoverSlices.byId("language_ko")!!))
    }

    @Test
    fun `tile pages ask without the left out genres`() {
        val provider = provider()
        provider.addonsFor(fullPool, DiscoverProfile(settings = DiscoverSettings(leaveOutGenres = setOf(16))))
        val sources = provider.allSlicesCollection().folders.single { it.id == "mood_laugh" }.sources
            .filterIsInstance<com.nuvio.tv.domain.model.TmdbCollectionSource>()
        assertTrue(sources.isNotEmpty())
        assertTrue(sources.all { "16" in it.filters.withoutGenres.orEmpty().split(',') })
    }

    @Test
    fun `items open as films or series with a reason`() {
        val items = provider().row(DiscoverCatalogProvider.CATALOG_PICKED).items.associateBy { it.id }
        assertEquals("movie", items.getValue("tmdb:1").apiType)
        assertEquals("series", items.getValue("tmdb:2").apiType)
        assertEquals("text", items.getValue("tmdb:1").discoverReason)
    }

    @Test
    fun `picks from popular have no reason`() {
        val pool = fullPool.copy(picked = listOf(pick(9, seed = null)))
        assertNull(provider(pool).row(DiscoverCatalogProvider.CATALOG_PICKED).items.single().discoverReason)
    }

    @Test
    fun `seen titles and left out genres leave at load`() {
        val pool = fullPool.copy(picked = listOf(pick(1), pick(2), pick(3, genres = listOf(27))))
        val profile = DiscoverProfile(settings = DiscoverSettings(leaveOutGenres = setOf(27)))
        val items = provider(pool, profile, hide = setOf("tmdb:2")).row(DiscoverCatalogProvider.CATALOG_PICKED).items
        assertEquals(listOf("tmdb:1"), items.map { it.id })
    }

    @Test
    fun `rows have no further pages`() {
        val row = provider().row(DiscoverCatalogProvider.CATALOG_GEMS)
        assertFalse(row.hasMore)
        assertTrue(provider().row(DiscoverCatalogProvider.CATALOG_GEMS, skip = 20).items.isEmpty())
    }

    @Test
    fun `because row index out of range is empty`() {
        assertTrue(provider().row(DiscoverCatalogProvider.CATALOG_BECAUSE + 7).items.isEmpty())
        assertEquals(listOf("tmdb:3"), provider().row(DiscoverCatalogProvider.CATALOG_BECAUSE + 0).items.map { it.id })
    }

    @Test
    fun `tiles start with surprise and end with more and can be switched off`() {
        val folders = provider().tilesFor(fullPool, DiscoverProfile(settings = DiscoverSettings(tilesRow = true))).single().folders
        assertEquals(DiscoverCatalogProvider.FOLDER_SURPRISE, folders.first().id)
        assertEquals(DiscoverCatalogProvider.FOLDER_MORE, folders.last().id)
        assertEquals(DiscoverSlices.homeTiles, folders.drop(1).dropLast(1).map { it.id })
        assertTrue(provider().tilesFor(fullPool, DiscoverProfile(settings = DiscoverSettings(tilesRow = false))).isEmpty())
    }

    @Test
    fun `the home tile row starts off`() {
        assertFalse(DiscoverSettings().tilesRow)
        assertTrue(provider().tilesFor(fullPool, DiscoverProfile()).isEmpty())
    }

    private fun titleWith(id: String, background: String) = MetaPreview(
        id = id, type = com.nuvio.tv.domain.model.ContentType.MOVIE, name = id, poster = null, posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
        background = background, logo = null, description = null, releaseInfo = "2020", imdbRating = null, genres = emptyList()
    )

    @Test
    fun `a home tile's big picture comes from its own list and skips what is excluded`() = runBlocking {
        val row = mockk<com.nuvio.tv.domain.model.CatalogRow> { every { items } returns listOf(titleWith("seen", "other"), titleWith("own", "own art")) }
        val resolver = mockk<com.nuvio.tv.core.tmdb.TmdbCollectionSourceResolver> {
            every { resolve(any(), any()) } returns flowOf(com.nuvio.tv.core.network.NetworkResult.Success(row))
        }
        val provider = provider(hide = setOf("seen"), resolver = resolver)
        val korea = DiscoverSlices.byId("country_KR")!!
        assertEquals("own art", provider.heroFor(korea))
        io.mockk.verify { resolver.resolve(match { it.filters.withOriginCountry == "KR" }, any()) }
        provider.tileHeroes.value = mapOf(korea.id to "own art")
        val folders = provider.tilesFor(fullPool, DiscoverProfile(settings = DiscoverSettings(tilesRow = true))).single().folders
        assertEquals("own art", folders.single { it.id == korea.id }.heroBackdropUrl)
        assertNull(folders.single { it.id == "mood_feel_good" }.heroBackdropUrl)
    }

    @Test
    fun `a folder page can open any slice and only for the discover collection`() {
        val collection = provider().collectionForFolders(DiscoverCatalogProvider.TILES_COLLECTION_ID)!!
        assertEquals(DiscoverSlices.all.size, collection.folders.size)
        assertTrue(collection.folders.filterNot { DiscoverSlices.byId(it.id)?.award != null }.all { it.sources.isNotEmpty() })
        assertNull(provider().collectionForFolders("other"))
    }

    @Test
    fun `address belongs to built-in rows`() {
        assertTrue(DiscoverCatalogProvider.BASE_URL.startsWith(com.nuvio.tv.core.catalog.BuiltInCatalogs.BASE_PREFIX))
        assertTrue(provider().handles(DiscoverCatalogProvider.BASE_URL))
        assertFalse(provider().handles("http://addon"))
    }

    private val tastePool = fullPool.copy(
        tasteRows = listOf(
            com.nuvio.tv.domain.model.DiscoverTasteRow("35_en", picks = listOf(pick(11))),
            com.nuvio.tv.domain.model.DiscoverTasteRow("53_ko", picks = listOf(pick(12)))
        )
    )

    private fun key(id: String) = com.nuvio.tv.domain.model.catalogRowLegacyKey(DiscoverCatalogProvider.ADDON_ID, "discover", id)

    @Test
    fun `genre rows take numbered places and the genre stays in the title`() {
        val provider = provider(tastePool)
        val ids = provider.catalogIds(DiscoverProfile(), tastePool)
        assertEquals(listOf("taste_slot1", "taste_slot2"), ids.filter { it.startsWith(DiscoverCatalogProvider.CATALOG_TASTE) })
        assertEquals(listOf("tmdb:12"), provider.row("taste_slot2").items.map { it.id })
        assertTrue(provider.row("taste_slot3").items.isEmpty())
        assertTrue(provider.row("taste_53_ko").items.isEmpty())
    }

    @Test
    fun `slot ids round trip and stay within the row limit`() {
        assertEquals(listOf("slot1", "slot2", "slot3"), List(DISCOVER_ROWS_MAX) { discoverTasteSlotId(it) })
        assertEquals(listOf(0, 1, 2), listOf("slot1", "slot2", "slot3").map { discoverTasteSlotIndex(it) })
        assertNull(discoverTasteSlotIndex("slot0"))
        assertNull(discoverTasteSlotIndex("slot${DISCOVER_ROWS_MAX + 1}"))
        assertNull(discoverTasteSlotIndex("35_en"))
    }

    @Test
    fun `the first home keys do not change with the day's genres`() {
        assertEquals(provider(fullPool).defaultFirstKeys, provider(tastePool).defaultFirstKeys)
        assertTrue(key("taste_slot3") in provider(null).defaultFirstKeys)
    }

    @Test
    fun `genre rows have their own switch apart from picked for you`() {
        val noGenres = provider(tastePool).catalogIds(DiscoverProfile(settings = DiscoverSettings(genreRows = false)), tastePool)
        assertTrue(DiscoverCatalogProvider.CATALOG_PICKED in noGenres)
        assertTrue(noGenres.none { it.startsWith(DiscoverCatalogProvider.CATALOG_TASTE) })
        val onlyGenres = provider(tastePool).catalogIds(DiscoverProfile(settings = DiscoverSettings(pickedRow = false)), tastePool)
        assertFalse(DiscoverCatalogProvider.CATALOG_PICKED in onlyGenres)
        assertEquals(2, onlyGenres.count { it.startsWith(DiscoverCatalogProvider.CATALOG_TASTE) })
        assertTrue(DiscoverSettings().genreRows)
    }

    @Test
    fun `a new genre place goes next to the discover rows the user placed`() {
        val catalogs = com.nuvio.tv.core.catalog.BuiltInCatalogs(setOf(provider(tastePool)))
        val saved = listOf("a", key("picked"), "b", key("taste_slot1"), "c")
        val order = catalogs.withDefaultFirst(saved)
        assertEquals(listOf(key("taste_slot1"), key("taste_slot2"), key("taste_slot3"), "c"), order.takeLast(4))
        assertEquals(listOf("a", key("picked"), "b"), order.dropWhile { it != "a" }.take(3))

        val fresh = catalogs.withDefaultFirst(listOf("a", key("picked"), "b"))
        assertEquals(listOf(key("picked"), key("taste_slot1"), key("taste_slot2"), key("taste_slot3"), "b"), fresh.takeLast(5))
    }

    @Test
    fun `genre places take over where the old genre rows were saved`() {
        val catalogs = com.nuvio.tv.core.catalog.BuiltInCatalogs(setOf(provider(tastePool)))
        val order = catalogs.withDefaultFirst(listOf(key("picked"), "a", key("taste_35_en"), key("taste_18_en"), "b"))
        val at = order.indexOf(key("taste_35_en"))
        assertEquals(listOf(key("taste_slot1"), key("taste_slot2"), key("taste_slot3")), order.subList(at + 1, at + 4))
    }

    @Test
    fun `with nothing saved the genre places start at the top in discover order`() {
        val order = com.nuvio.tv.core.catalog.BuiltInCatalogs(setOf(provider(tastePool))).withDefaultFirst(emptyList())
        assertEquals(provider(tastePool).defaultFirstKeys, order)
    }
}
