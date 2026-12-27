package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverRatingEntry
import com.nuvio.tv.domain.model.DiscoverTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DiscoverReadyMixesTest {
    private val today = LocalDate.of(2026, 11, 12)

    @Test
    fun `a recipe survives being written down`() {
        val recipe = DiscoverMixRecipe(DiscoverMixDecade.NINETIES, DiscoverMixKind.SITCOMS, DiscoverMixFeel.LAUGH, DiscoverMixFrom.UK_IRELAND, DiscoverMixBlend.SURPRISE, family = true)
        assertEquals(recipe, DiscoverMixRecipe.decode(recipe.encode()))
        assertEquals(DiscoverMixRecipe(), DiscoverMixRecipe.decode(DiscoverMixRecipe().encode()))
    }

    @Test
    fun `damaged recipes are ignored`() {
        assertNull(DiscoverMixRecipe.decode(null))
        assertNull(DiscoverMixRecipe.decode("o.christmas.f"))
        assertNull(DiscoverMixRecipe.decode("r.99.x.x.x.b.x"))
    }

    @Test
    fun `a decade asks for shows that started in it`() {
        val f = DiscoverMixRecipe(decade = DiscoverMixDecade.NINETIES).filters("AU", today)
        assertEquals("1990-01-01", f.releaseDateGte)
        assertEquals("1999-12-31", f.releaseDateLte)
        assertTrue(f.withGenres!!.contains("35"))
        assertTrue(f.withoutGenres!!.split(',').containsAll(listOf("10763", "10764", "10766", "10767")))
    }

    @Test
    fun `a widened decade reaches its neighbours but not past today`() {
        val f = DiscoverMixRecipe(decade = DiscoverMixDecade.TWENTIES).filters("AU", today, years = 10)
        assertEquals("2010-01-01", f.releaseDateGte)
        assertEquals("2026-12-31", f.releaseDateLte)
    }

    @Test
    fun `sitcoms leave cartoons out and countries narrow the search`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.SITCOMS, from = DiscoverMixFrom.UK_IRELAND).filters("AU", today)
        assertEquals("35", f.withGenres)
        assertTrue(f.withoutGenres!!.split(',').contains("16"))
        assertEquals("GB|IE", f.withOriginCountry)
        assertEquals(20, f.voteCountGte)
    }

    @Test
    fun `sitcoms ask for the sitcom keyword, and without it leave out shows that are mainly something else`() {
        val strict = DiscoverMixRecipe(kind = DiscoverMixKind.SITCOMS).filters("AU", today)
        assertEquals("193171|381587|210605", strict.withKeywords)
        val loose = DiscoverMixRecipe(kind = DiscoverMixKind.SITCOMS).filters("AU", today, strict = false)
        assertNull(loose.withKeywords)
        assertTrue(loose.withoutGenres!!.split(',').containsAll(listOf("18", "10765", "10759", "80", "9648", "16")))
    }

    @Test
    fun `cop shows are crime with police keywords, not mystery or fantasy`() {
        val strict = DiscoverMixRecipe(kind = DiscoverMixKind.CRIME).filters("AU", today)
        assertEquals("80", strict.withGenres)
        assertEquals("268067|15167", strict.withKeywords)
        assertTrue(strict.withoutGenres!!.split(',').containsAll(listOf("16", "10765")))
        val loose = DiscoverMixRecipe(kind = DiscoverMixKind.CRIME).filters("AU", today, strict = false)
        assertEquals("268067|15167|6149|703", loose.withKeywords)
    }

    @Test
    fun `sci-fi asks for science fiction or space and leaves anime out`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.SCI_FI).filters("AU", today)
        assertEquals("281358|9882|3801", f.withKeywords)
        assertTrue(f.withoutGenres!!.split(',').contains("16"))
    }

    @Test
    fun `a decade's sci-fi is space adventures without end-of-the-world stories`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.SCI_FI).filters("AU", today, classic = true)
        assertEquals("9882|3801", f.withKeywords)
        assertEquals("4565|4458", f.withoutKeywords)
        assertNull(DiscoverMixRecipe(kind = DiscoverMixKind.SCI_FI).filters("AU", today).withoutKeywords)
    }

    @Test
    fun `family night fills the moods row with magical and action-packed`() {
        val family = DiscoverReadyMixes.tab(DiscoverReadyTab.MOODS, true, today, "AU").map { it.key }
        assertEquals(listOf("feel_good", "laugh", "magical", "action"), family)
        val everyone = DiscoverReadyMixes.tab(DiscoverReadyTab.MOODS, false, today, "AU").map { it.key }
        assertEquals(listOf("feel_good", "laugh", "edge", "weird"), everyone)
    }

    @Test
    fun `the family moods survive a saved recipe but stay out of mix your own`() {
        val recipe = DiscoverMixRecipe(feel = DiscoverMixFeel.MAGICAL, family = true)
        assertEquals(recipe, DiscoverMixRecipe.decode(recipe.encode()))
        assertFalse(DiscoverMixFeel.MAGICAL.own)
        assertFalse(DiscoverMixFeel.ACTION.own)
    }

    @Test
    fun `cartoons leave out cartoons made for adults`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.CARTOONS).filters("AU", today)
        assertEquals("161919|315444", f.withoutKeywords)
    }

    @Test
    fun `a mood's own keywords win over the kind's`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.SITCOMS, feel = DiscoverMixFeel.LAUGH).filters("AU", today)
        assertTrue(f.withKeywords != "193171|381587|210605")
    }

    @Test
    fun `a country mix keeps shows made only there`() {
        val local = (1..DISCOVER_REGION_FEWEST).map { pick(it, listOf("AU")) }
        val clickbait = pick(999, listOf("AU", "US"))
        val kept = discoverFromRegion(local + clickbait, DiscoverMixFrom.AUSTRALIA_NZ)
        assertEquals(DISCOVER_REGION_FEWEST, kept.size)
        assertFalse(clickbait in kept)
    }

    @Test
    fun `a country with few shows of its own lets in co-productions that name it first`() {
        val local = listOf(pick(1, listOf("CA")))
        val first = pick(2, listOf("CA", "US"))
        val second = pick(3, listOf("US", "CA"))
        assertEquals(listOf(local[0], first), discoverFromRegion(local + first + second, DiscoverMixFrom.CANADA))
    }

    @Test
    fun `anywhere keeps every show`() {
        val all = listOf(pick(1, listOf("AU", "US")), pick(2, listOf("KR")))
        assertEquals(all, discoverFromRegion(all, DiscoverMixFrom.ANYWHERE))
    }

    private fun pick(id: Int, origin: List<String>) = DiscoverPick(tmdbId = id, tv = true, name = "Show $id", origin = origin)

    @Test
    fun `anime is Japanese animation`() {
        val f = DiscoverMixRecipe(kind = DiscoverMixKind.ANIME).filters("AU", today)
        assertEquals("16", f.withGenres)
        assertEquals("JP", f.withOriginCountry)
    }

    @Test
    fun `family night asks for a family rating`() {
        val f = DiscoverMixRecipe(family = true).filters("AU", today)
        assertEquals("AU", f.certificationCountry)
        assertNotNull(f.certificationLte)
    }

    @Test
    fun `easter falls on the right sunday`() {
        assertEquals(LocalDate.of(2025, 4, 20), discoverEaster(2025))
        assertEquals(LocalDate.of(2026, 4, 5), discoverEaster(2026))
        assertEquals(LocalDate.of(2027, 3, 28), discoverEaster(2027))
    }

    @Test
    fun `christmas runs on to new year's day`() {
        assertTrue(DiscoverOccasion.CHRISTMAS.inSeason(LocalDate.of(2026, 12, 20)))
        assertTrue(DiscoverOccasion.CHRISTMAS.inSeason(LocalDate.of(2027, 1, 1)))
        assertFalse(DiscoverOccasion.CHRISTMAS.inSeason(LocalDate.of(2027, 1, 2)))
        assertEquals(LocalDate.of(2026, 12, 1), DiscoverOccasion.CHRISTMAS.nextStart(today))
        assertEquals(LocalDate.of(2027, 10, 1), DiscoverOccasion.HALLOWEEN.nextStart(today))
    }

    @Test
    fun `the occasion in season leads its tab`() {
        val tiles = DiscoverReadyMixes.tab(DiscoverReadyTab.YEAR, false, LocalDate.of(2026, 10, 15), "AU")
        assertEquals(DiscoverOccasion.HALLOWEEN, tiles.first().occasion)
        assertEquals(DiscoverOccasion.THANKSGIVING, tiles[1].occasion)
        assertEquals(DiscoverOccasion.HALLOWEEN, DiscoverReadyMixes.inSeason(LocalDate.of(2026, 10, 15))?.occasion)
        assertNull(DiscoverReadyMixes.inSeason(LocalDate.of(2026, 7, 1)))
    }

    @Test
    fun `the viewer's own country leads around the world, and family night hides the darker mixes`() {
        assertEquals(DiscoverMixFrom.AUSTRALIA_NZ, DiscoverReadyMixes.tab(DiscoverReadyTab.WORLD, false, today, "nz").first().recipe?.from)
        assertEquals(16, DiscoverReadyMixes.tab(DiscoverReadyTab.WORLD, false, today, "AU").size)
        assertTrue(DiscoverReadyMixes.tab(DiscoverReadyTab.CLASSIC, true, today, "AU").none { it.key == "cops" })
        assertTrue(DiscoverReadyMixes.tab(DiscoverReadyTab.CLASSIC, false, today, "AU").any { it.key == "cops" })
    }

    @Test
    fun `countries the profile watches lead around the world, then its own`() {
        val taste = discoverCountryWeights(
            listOf(
                DiscoverTasteTitle("a", countries = listOf("KR")),
                DiscoverTasteTitle("b", countries = listOf("KR", "KR")),
                DiscoverTasteTitle("c", countries = listOf("GB")),
                DiscoverTasteTitle("d", countries = listOf("JP"))
            ),
            mapOf("d" to DiscoverRatingEntry(DiscoverTitle("d", "series", "D", null), DiscoverRating.NOT_FOR_ME, 1L))
        )
        assertEquals(2.0 * discoverTasteWeight(null), taste["KR"] ?: 0.0, 1e-9)
        assertNull(taste["JP"])
        val order = DiscoverReadyMixes.tab(DiscoverReadyTab.WORLD, false, today, "AU", taste).map { it.recipe?.from }
        assertEquals(listOf(DiscoverMixFrom.KOREA, DiscoverMixFrom.UK_IRELAND, DiscoverMixFrom.AUSTRALIA_NZ, DiscoverMixFrom.US), order.take(4))
        assertEquals(16, order.size)
    }

    @Test
    fun `a ready-made mix is rebuilt each monday`() {
        val zone = ZoneOffset.UTC
        val sunday = LocalDate.of(2026, 11, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        val monday = LocalDate.of(2026, 11, 16)
        assertTrue(discoverReadyFresh(sunday, LocalDate.of(2026, 11, 15), zone))
        assertFalse(discoverReadyFresh(sunday, monday, zone))
        assertFalse(discoverReadyFresh(0L, monday, zone))
        assertEquals(discoverReadyWeekSeed(LocalDate.of(2026, 11, 17)), discoverReadyWeekSeed(LocalDate.of(2026, 11, 22)))
    }

    private fun episode(imdb: String, s: Int, e: Int, rating: String? = "TV-PG") =
        DiscoverOccasionEpisode(imdb, "Show $imdb", s, e, rating?.let { mapOf("US" to it) }.orEmpty(), null, null)

    @Test
    fun `no show takes over an occasion mix`() {
        val many = (1..30).map { episode("tt1", it, 1) } + episode("tt2", 1, 1)
        val chosen = discoverOccasionChoice(many, family = false, seed = 1L)
        assertEquals(4, chosen.getValue("tt1").size)
        assertEquals(1, chosen.getValue("tt2").size)
    }

    @Test
    fun `family night keeps only episodes rated for everyone`() {
        val list = listOf(episode("tt1", 1, 1, "TV-PG"), episode("tt2", 1, 1, "TV-MA"), episode("tt3", 1, 1, null))
        assertEquals(setOf("tt1"), discoverOccasionChoice(list, family = true, seed = 1L).keys)
        assertEquals(setOf("tt1", "tt2", "tt3"), discoverOccasionChoice(list, family = false, seed = 1L).keys)
    }

    @Test
    fun `the bundled list is read with its pictures`() {
        val text = """{"version":1,"occasions":{"christmas":{"episodes":[
            {"imdb":"tt0386676","name":"The Office","s":2,"e":10,"r":{"US":"TV-14"},"po":"/p.jpg","bd":"/b.jpg"},
            {"imdb":"","name":"Broken","s":1,"e":1},
            {"imdb":"tt1","name":"Special","s":0,"e":3}
        ]}}}"""
        val read = parseDiscoverOccasions(text).getValue("christmas")
        assertEquals(2, read.size)
        assertEquals("https://image.tmdb.org/t/p/w342/p.jpg", read[0].poster)
        assertEquals("TV-14", read[0].ratings["US"])
        assertEquals(0, read[1].season)
    }

    private fun pick(id: Int) = DiscoverPick(tmdbId = id, tv = true, name = "S$id")

    @Test
    fun `the blend chooses between taste, popularity and the less obvious`() {
        val byVotes = (1..14).map(::pick)
        val byTaste = listOf(5, 3, 1, 14, 2, 4, 6, 7, 8, 9, 10, 11, 12, 13).map(::pick)
        assertEquals(byTaste, discoverBlendOrder(byVotes, byTaste, DiscoverMixBlend.CLOSE, 1L))
        assertEquals(listOf(5, 1, 3, 2, 14, 4).map(::pick), discoverBlendOrder(byVotes, byTaste, DiscoverMixBlend.BALANCED, 1L).take(6))
        val surprise = discoverBlendOrder(byVotes, byTaste, DiscoverMixBlend.SURPRISE, 1L)
        assertEquals((11..14).toSet(), surprise.take(4).map { it.tmdbId }.toSet())
        assertEquals(14, surprise.size)
    }

    @Test
    fun `Thanksgiving leads in November only in the United States`() {
        val november = LocalDate.of(2026, 11, 14)
        assertEquals(DiscoverOccasion.THANKSGIVING, DiscoverReadyMixes.inSeason(november, "US")?.occasion)
        assertNull(DiscoverReadyMixes.inSeason(november, "AU"))
        assertNull(DiscoverReadyMixes.inSeason(november, ""))
        assertEquals(DiscoverOccasion.CHRISTMAS, DiscoverReadyMixes.inSeason(LocalDate.of(2026, 12, 2), "AU")?.occasion)
    }
}
