package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.ondemand.WantedTitle.Fit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodTitleKeysTest {
    private fun item(name: String, kind: VodKind = VodKind.SERIES, year: Int? = null, tmdb: String? = null) =
        VodItem("one", kind, name, name, null, "a", null, tmdb, year, null, 0)

    private fun fit(name: String, wanted: List<String>, kind: VodKind = VodKind.SERIES, year: Int? = null, itemYear: Int? = null,
                    tmdb: String? = null, itemTmdb: String? = null) =
        WantedTitle(kind, tmdb, wanted, year).fit(item(name, kind, itemYear, itemTmdb))

    @Test fun `audio languages and seasons make no difference`() {
        for (name in listOf("Game of Thrones (Latino)", "Game of Thrones (Castellano)", "Game of Thrones S01", "EN - Game of Thrones (Latino) S01", "Game of Thrones Season 1"))
            assertEquals(name, Fit.WHOLE, fit(name, listOf("Game of Thrones"), year = 2011))
    }

    @Test fun `translated names match once they are known`() {
        assertEquals(Fit.NONE, fit("Juego de Tronos", listOf("Game of Thrones"), year = 2011))
        assertEquals(Fit.WHOLE, fit("Juego de Tronos", listOf("Game of Thrones", "Juego de Tronos"), year = 2011))
        assertEquals(Fit.PART, fit("Game of Thrones - Juego de Tronos", listOf("Game of Thrones", "Juego de Tronos"), year = 2011))
        assertEquals(Fit.PART, fit("Game of Thrones - Juego de Tronos", listOf("Game of Thrones"), year = 2011, itemYear = 2011))
    }

    @Test fun `accents and ampersands make no difference`() {
        val movie = VodKind.MOVIE
        assertEquals(Fit.WHOLE, fit("Amélie", listOf("Amelie"), movie))
        assertEquals(Fit.WHOLE, fit("Amelie", listOf("Amélie"), movie))
        assertEquals(Fit.WHOLE, fit("Fast & Furious", listOf("Fast and Furious"), movie))
        assertEquals(Fit.WHOLE, fit("Fast and Furious", listOf("Fast & Furious"), movie))
    }

    @Test fun `part of a name needs the same year`() {
        val movie = VodKind.MOVIE
        assertEquals(Fit.NONE, fit("Mission: Impossible - Fallout", listOf("Mission: Impossible"), movie, year = 1996, itemYear = 2018))
        assertEquals(Fit.NONE, fit("Mission: Impossible - Fallout", listOf("Mission: Impossible"), movie, year = 1996))
        assertEquals(Fit.NONE, fit("Dune (Part Two)", listOf("Dune"), movie, year = 2021))
    }

    @Test fun `remakes stay apart by year, or by TMDB id without one`() {
        val movie = VodKind.MOVIE
        assertEquals(Fit.NONE, fit("Dune (1984)", listOf("Dune"), movie, year = 2021))
        assertEquals(Fit.WHOLE, fit("Dune (2021)", listOf("Dune"), movie, year = 2021))
        assertEquals(Fit.NONE, fit("Dune", listOf("Dune"), movie, tmdb = "438631", itemTmdb = "841"))
    }

    @Test fun `a number in the name is not the release year`() {
        val movie = VodKind.MOVIE
        assertEquals(Fit.WHOLE, fit("Wonder Woman 1984", listOf("Wonder Woman 1984"), movie, year = 2020))
        assertEquals(Fit.NONE, fit("Blade Runner 2049", listOf("Blade Runner"), movie, year = 1982))
        assertEquals(Fit.WHOLE, fit("Big Brother UK 2023", listOf("Big Brother"), year = 2023))
    }

    @Test fun `a title listed by season only gives that season`() {
        assertEquals(1, VodTitleKeys.namedSeason("Game of Thrones S01"))
        assertNull(VodTitleKeys.namedSeason("Game of Thrones S01-S08"))
        assertNull(VodTitleKeys.namedSeason("Game of Thrones"))
        val episodes = listOf(VodEpisode(1, 3, "3", "mkv", "Three", null, null, "http://fixture.invalid/3"))
        assertNull(VodTitleKeys.episodeOf(item("Game of Thrones S01"), episodes, 2, 3))
        // A season listed on its own is often numbered 1 by the provider.
        assertEquals("3", VodTitleKeys.episodeOf(item("Game of Thrones S02"), episodes, 2, 3)?.id)
        assertTrue(VodTitleKeys.hasSeason(item("Game of Thrones"), 5))
        assertFalse(VodTitleKeys.hasSeason(item("Game of Thrones S01"), 5))
    }

    @Test fun `an Arabic film is found by its original name, however it is written`() {
        val names = listOf("Hadoota", "حدوتة")
        for (name in listOf("حدوتة 2026", "حدوتة", "حدوته (2026)", "حــدوتة ٢٠٢٦", "حَدّوتة 2026", "\u200Fحدوتة 2026\u200F", "AR - حدوتة 2026",
            "|AR| حدوتة (2026) 1080p", "فيلم حدوتة 2026", "حدوتة 2026 مترجم", "حدوتة (مدبلج)", "4K حدوتة 2026"))
            assertEquals(name, Fit.WHOLE, fit(name, names, VodKind.MOVIE, year = 2026))
        assertEquals(Fit.NONE, fit("حدوتة 2026", listOf("Hadoota"), VodKind.MOVIE, year = 2026))
        assertEquals(Fit.NONE, fit("حدوتة مصرية 1982", names, VodKind.MOVIE, year = 2026))
        assertEquals(Fit.NONE, fit("حدوتة 1990", names, VodKind.MOVIE, year = 2026))
    }

    @Test fun `a film named in both scripts is found by either`() {
        for (name in listOf("حدوتة - Hadoota 2026", "حدوتة Hadoota 2026", "Hadoota حدوتة 2026", "Hadoota - حدوتة"))
            for (known in listOf(listOf("Hadoota", "حدوتة"), listOf("Hadoota")))
                assertTrue(name, fit(name, known, VodKind.MOVIE, year = 2026, itemYear = 2026) != Fit.NONE)
    }

    @Test fun `one Arabic word before a dash is the name, not a tag`() {
        assertEquals("الاختيار - الجزء الثاني", OnDemandDatabase.displayTitle("الاختيار - الجزء الثاني"))
        assertEquals("حدوتة", OnDemandDatabase.displayTitle("AR - حدوتة"))
        assertEquals("Honeymoonish", OnDemandDatabase.displayTitle("Honeymoonish شهر زي العسل"))
    }

    @Test fun `Arabic seasons are read like English ones`() {
        for (name in listOf("باب الحارة الجزء الثاني", "مسلسل باب الحارة الموسم 2", "باب الحارة - الموسم الثانى 2007", "باب الحارة (الموسم ٢) مترجم")) {
            assertEquals(name, 2, VodTitleKeys.namedSeason(name))
            assertEquals(name, Fit.WHOLE, fit(name, listOf("Bab Al-Hara", "باب الحارة"), year = 2006))
        }
        assertEquals("باب الحارة", VodTitleKeys.plainName("مسلسل باب الحارة الجزء الثاني", VodKind.SERIES))
        assertNull(VodTitleKeys.namedSeason("باب الحارة الموسم الثاني عشر"))
        assertNull(VodTitleKeys.namedSeason("باب الحارة"))
        // A film's second part is another film.
        assertEquals(Fit.NONE, fit("الفيل الأزرق الجزء الثاني", listOf("الفيل الأزرق"), VodKind.MOVIE, year = 2014))
        // A later season has its own year; a remake doesn't pass for one.
        assertEquals(Fit.WHOLE, fit("باب الحارة الموسم 5 2010", listOf("باب الحارة"), year = 2006, itemYear = 2010))
        assertEquals(Fit.NONE, fit("باب الحارة", listOf("باب الحارة"), year = 2006, itemYear = 2020))
        assertEquals(2, VodTitleKeys.namedSeason("Loki S02 2023"))
    }

    @Test fun `ids are remembered without their episode`() {
        assertEquals(setOf("tt0944947", "tmdb:1399"), VodTitleIds.of("tt0944947:1:2", "1399"))
        assertEquals(setOf("tvdb:121361"), VodTitleIds.of("tvdb:121361:1:2", null))
        assertEquals("series:one:7", VodTitleIds.copyUid("nuviovod:series:one:7:1:2", 1, 2))
        assertNull(VodTitleIds.copyUid("tt0944947:1:2", 1, 2))
    }
}
