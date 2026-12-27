package com.nuvio.tv.core.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class DiscoverRegionTest {
    private val today = LocalDate.of(2026, 11, 14)
    private val english = Locale.forLanguageTag("en-US")

    @Test
    fun `the box's region wins over the app language, which only stands in when the box has none`() {
        assertEquals("ES", discoverRegion(discoverBoxRegion(Locale.forLanguageTag("es-ES")), english))
        assertEquals("PT", discoverRegion(discoverBoxRegion(Locale.forLanguageTag("pt-PT")), Locale.forLanguageTag("pt-BR")))
        assertEquals("AU", discoverRegion(null, Locale.forLanguageTag("en-AU")))
        assertEquals("", discoverRegion(null, Locale.forLanguageTag("en")))
    }

    @Test
    fun `a Spanish box with the app in English reads Spanish ratings`() {
        val ratings = mapOf("ES" to "12", "US" to "PG-13")
        assertEquals("12", discoverCertification(discoverRegion("ES", english), ratings::get))
        assertEquals("PG-13", discoverCertification(discoverRegion(null, english), ratings::get))
        assertEquals("PG-13", discoverCertification(discoverRegion(null, Locale.forLanguageTag("en")), ratings::get))
        assertEquals("PG-13", discoverCertification(discoverRegion("FR", english), ratings::get))
        assertNull(discoverCertification("FR", mapOf("DE" to "6")::get))
    }

    @Test
    fun `family night rates by the box's region and falls back as before`() {
        assertEquals("DE" to "6", discoverFamilyRating(DiscoverSide.MOVIE, discoverRegion("DE", english)))
        assertEquals("GB" to "PG", discoverFamilyRating(DiscoverSide.SERIES, discoverRegion(null, Locale.forLanguageTag("en-GB"))))
        assertEquals("US" to "PG", discoverFamilyRating(DiscoverSide.MOVIE, discoverRegion(null, Locale.forLanguageTag("en"))))
        val movie = DiscoverAnswers(family = true).slice(today, discoverRegion("DE", english)).movie
        assertEquals("DE", movie?.certificationCountry)
        assertEquals("6", movie?.certificationLte)
    }

    @Test
    fun `From country follows the box's region and is named in the app's language`() {
        val tune = DiscoverAnswers(tunes = setOf(DiscoverTune.FROM_COUNTRY))
        assertEquals("ES", tune.slice(today, discoverRegion("ES", english)).movie?.withOriginCountry)
        assertEquals("Spain", discoverRegionName("ES", english))
        assertEquals("España", discoverRegionName("ES", Locale.forLanguageTag("es-ES")))
        assertEquals("Portugal", discoverRegionName(discoverRegion("PT", Locale.forLanguageTag("pt-BR")), english))
    }

    @Test
    fun `with no box region the old country from the app language is kept`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("en-AU"))
            assertEquals("AU", DiscoverAnswers(tunes = setOf(DiscoverTune.FROM_COUNTRY)).slice(today).movie?.withOriginCountry)
            assertEquals("AU", discoverRegion())
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `ready-made mixes follow the box's region`() {
        assertEquals(DiscoverOccasion.THANKSGIVING, DiscoverReadyMixes.inSeason(today, discoverRegion("US", Locale.forLanguageTag("en-AU")))?.occasion)
        assertNull(DiscoverReadyMixes.inSeason(today, discoverRegion("AU", english)))
        val world = DiscoverReadyMixes.tab(DiscoverReadyTab.WORLD, false, today, discoverRegion("NZ", english))
        assertEquals(DiscoverMixFrom.AUSTRALIA_NZ, world.first().recipe?.from)
    }

    @Test
    fun `the box's own country leads the choices and is listed once`() {
        val choices = discoverCountryChoices("GB", Locale.ENGLISH)
        assertEquals(listOf("GB", "AR", "AU"), choices.take(3))
        assertEquals(1, choices.count { it == "GB" })
        assertEquals("a country with no listings still leads", "MT", discoverCountryChoices("MT", Locale.ENGLISH).first())
    }
}
