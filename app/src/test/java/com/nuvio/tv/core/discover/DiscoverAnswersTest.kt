package com.nuvio.tv.core.discover

import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DiscoverAnswersTest {
    private val today = LocalDate.of(2026, 11, 5)
    private fun DiscoverAnswers.at(country: String = "AU") = slice(today, country)

    private fun all(): List<DiscoverAnswers> = DiscoverWatch.entries.flatMap { w ->
        (DiscoverMood.choicesFor(w) + null).flatMap { m ->
            DiscoverTime.choicesFor(w).flatMap { t ->
                listOf(false, true).filter { !it || m != DiscoverMood.SCARY }.map { f -> DiscoverAnswers(w, m, t, f) }
            }
        }
    }

    @Test
    fun `pressing the chip that is on takes it back`() {
        val a = DiscoverAnswers().pressWatch(DiscoverWatch.SERIES).pressMood(DiscoverMood.EPIC).pressTime(DiscoverTime.QUICK_EPISODES)
        assertEquals(DiscoverWatch.ANYTHING, a.pressWatch(DiscoverWatch.SERIES).watch)
        assertNull(a.pressMood(DiscoverMood.EPIC).mood)
        assertEquals(DiscoverTime.ANY, a.pressTime(DiscoverTime.QUICK_EPISODES).time)
    }

    @Test
    fun `changing type keeps only answers the new type offers`() {
        val a = DiscoverAnswers().pressWatch(DiscoverWatch.SERIES).pressMood(DiscoverMood.EPIC).pressTime(DiscoverTime.COMPLETE)
        val anime = a.pressWatch(DiscoverWatch.ANIME)
        assertNull(anime.mood)
        assertEquals(DiscoverTime.COMPLETE, anime.time)
        val movie = a.pressWatch(DiscoverWatch.MOVIE)
        assertEquals(DiscoverMood.EPIC, movie.mood)
        assertEquals(DiscoverTime.ANY, movie.time)
        assertNull(a.pressWatch(DiscoverWatch.DOCUMENTARY).mood)
    }

    @Test
    fun `every type offers the choices agreed`() {
        assertEquals(12, DiscoverMood.choicesFor(DiscoverWatch.ANYTHING).size)
        assertEquals(DiscoverMood.choicesFor(DiscoverWatch.ANYTHING), DiscoverMood.choicesFor(DiscoverWatch.MOVIE))
        assertEquals(DiscoverMood.choicesFor(DiscoverWatch.ANYTHING), DiscoverMood.choicesFor(DiscoverWatch.SERIES))
        assertTrue(DiscoverMood.ISEKAI in DiscoverMood.choicesFor(DiscoverWatch.ANIME))
        assertTrue(DiscoverMood.TRUE_CRIME in DiscoverMood.choicesFor(DiscoverWatch.DOCUMENTARY))
        assertFalse(DiscoverMood.FEEL_GOOD in DiscoverMood.choicesFor(DiscoverWatch.DOCUMENTARY))
        DiscoverWatch.entries.forEach { assertEquals(DiscoverTime.ANY, DiscoverTime.choicesFor(it).first()) }
        assertTrue(DiscoverTime.WEEKEND in DiscoverTime.choicesFor(DiscoverWatch.SERIES))
        assertFalse(DiscoverTime.WEEKEND in DiscoverTime.choicesFor(DiscoverWatch.MOVIE))
    }

    @Test
    fun `scary goes away with family night and takes the answer with it`() {
        assertFalse(DiscoverMood.SCARY in DiscoverMood.choicesFor(DiscoverWatch.ANYTHING, family = true))
        val a = DiscoverAnswers(mood = DiscoverMood.SCARY).pressFamily(true)
        assertNull(a.mood)
        assertTrue(a.family)
    }

    @Test
    fun `opposite tunes cancel each other, others stack`() {
        val a = DiscoverAnswers().pressTune(DiscoverTune.NEWER).pressTune(DiscoverTune.LIGHTER).pressTune(DiscoverTune.OLDER)
        assertEquals(setOf(DiscoverTune.OLDER, DiscoverTune.LIGHTER), a.tunes)
        assertEquals(setOf(DiscoverTune.LIGHTER), a.pressTune(DiscoverTune.OLDER).tunes)
        assertEquals(setOf(DiscoverTune.OLDER, DiscoverTune.DARKER), a.pressTune(DiscoverTune.DARKER).tunes)
        val country = DiscoverAnswers().pressTune(DiscoverTune.INTERNATIONAL).pressTune(DiscoverTune.FROM_COUNTRY)
        assertEquals(setOf(DiscoverTune.FROM_COUNTRY), country.tunes)
    }

    @Test
    fun `changing an answer drops the tuning`() {
        val tuned = DiscoverAnswers(mood = DiscoverMood.EPIC).pressTune(DiscoverTune.NEWER)
        assertTrue(tuned.pressMood(DiscoverMood.TEARS).tunes.isEmpty())
        assertTrue(tuned.pressFamily(true).tunes.isEmpty())
        assertTrue(tuned.pressWatch(DiscoverWatch.MOVIE).tunes.isEmpty())
        assertTrue(tuned.pressTime(DiscoverTime.SHORT).tunes.isEmpty())
    }

    @Test
    fun `answers survive being saved as a row id`() {
        val list = all().map { it.copy(tunes = setOf(DiscoverTune.INTERNATIONAL, DiscoverTune.NEWER)) }
        list.forEach { assertEquals(it, DiscoverAnswers.decode(it.encode())) }
        assertFalse(list.any { ',' in it.encode() })
        assertEquals(list.size, list.map { it.encode() }.toSet().size)
    }

    @Test
    fun `mood and tune and time codes are all different`() {
        assertEquals(DiscoverMood.entries.size, DiscoverMood.entries.map { it.code }.toSet().size)
        assertEquals(DiscoverTime.entries.size, DiscoverTime.entries.map { it.code }.toSet().size)
        assertEquals(DiscoverTune.entries.size, DiscoverTune.entries.map { it.code }.toSet().size)
    }

    @Test
    fun `unknown ids are not answers`() {
        listOf("", "mood_feel_good", "q.a.x.a", "q.z.x.a.x.", "q.a.zz.a.x.", "q.a.x.z.x.", "q.a.x.a.x.Z").forEach {
            assertNull(it, DiscoverAnswers.decode(it))
        }
    }

    @Test
    fun `saved answers resolve through the slice lookup, ordinary slices still win`() {
        val id = DiscoverAnswers(mood = DiscoverMood.FEEL_GOOD, watch = DiscoverWatch.SERIES).encode()
        assertEquals(id, DiscoverSlices.byId(id)?.id)
        assertEquals("mood_tears", DiscoverSlices.byId("mood_tears")?.id)
        assertNull(DiscoverSlices.byId("nope"))
    }

    @Test
    fun `every general mood has a slice with both sides, cosy is gone`() {
        DiscoverMood.choicesFor(DiscoverWatch.ANYTHING).forEach { mood ->
            val slice = DiscoverSlices.byId(mood.sliceId!!)
            assertEquals(mood.name, DiscoverSliceGroup.MOOD, slice?.group)
            assertTrue(mood.name, slice?.movie != null && slice.tv != null)
        }
        assertNull(DiscoverSlices.byId("mood_cosy"))
    }

    @Test
    fun `complete series asks for ended shows only and no films`() {
        val s = DiscoverAnswers(watch = DiscoverWatch.SERIES, time = DiscoverTime.COMPLETE).at()
        assertNull(s.movie)
        assertEquals("3", s.tv?.withStatus)
    }

    @Test
    fun `finish in a weekend means real miniseries`() {
        val s = DiscoverAnswers(watch = DiscoverWatch.SERIES, time = DiscoverTime.WEEKEND).at()
        assertNull(s.movie)
        assertEquals("2", s.tv?.withType)
    }

    @Test
    fun `lengths limit only the side they fit`() {
        val quick = DiscoverAnswers(watch = DiscoverWatch.SERIES, time = DiscoverTime.QUICK_EPISODES).at()
        assertNull(quick.movie)
        assertEquals(30, quick.tv?.withRuntimeLte)
        val film = DiscoverAnswers(watch = DiscoverWatch.MOVIE, time = DiscoverTime.UNDER_120).at()
        assertNull(film.tv)
        assertEquals(120, film.movie?.withRuntimeLte)
        val short = DiscoverAnswers(time = DiscoverTime.SHORT).at()
        assertEquals(90, short.movie?.withRuntimeLte)
        assertEquals(30, short.tv?.withRuntimeLte)
        val long = DiscoverAnswers(time = DiscoverTime.LONG).at()
        assertEquals(150, long.movie?.withRuntimeGte)
        assertEquals(40, long.tv?.withRuntimeGte)
    }

    @Test
    fun `family night leaves out horror and uses a rating for both sides`() {
        val s = DiscoverAnswers(family = true).at("AU")
        assertEquals("AU", s.movie?.certificationCountry)
        assertEquals("PG", s.movie?.certificationLte)
        assertEquals("AU", s.tv?.certificationCountry)
        assertEquals("PG", s.tv?.certificationLte)
        assertTrue(s.movie?.withoutGenres.orEmpty().split(',').contains("27"))
        assertTrue(s.tv?.withoutGenres.orEmpty().split(',').contains("27"))
    }

    @Test
    fun `countries whose ratings were not sensible fall back to the US rating`() {
        listOf("FR", "CA", "BR", "IT", "", "XX").forEach { country ->
            val s = DiscoverAnswers(family = true).at(country)
            assertEquals(country, "US", s.movie?.certificationCountry)
            assertEquals(country, "PG", s.movie?.certificationLte)
            assertEquals(country, "TV-PG", s.tv?.certificationLte)
        }
        assertEquals("DE" to "6", discoverFamilyRating(DiscoverSide.MOVIE, "de"))
        assertEquals("US" to "TV-PG", discoverFamilyRating(DiscoverSide.SERIES, "IE"))
        assertEquals("IE" to "PG", discoverFamilyRating(DiscoverSide.MOVIE, "IE"))
    }

    @Test
    fun `anime is japanese animation, documentaries are documentaries`() {
        val isekai = DiscoverAnswers(watch = DiscoverWatch.ANIME, mood = DiscoverMood.ISEKAI).at()
        assertEquals("16", isekai.tv?.withGenres)
        assertEquals("237451", isekai.tv?.withKeywords)
        assertEquals("JP", isekai.movie?.withOriginCountry)
        val comedy = DiscoverAnswers(watch = DiscoverWatch.ANIME, mood = DiscoverMood.LAUGH).at()
        assertEquals("16,35", comedy.movie?.withGenres)
        val crime = DiscoverAnswers(watch = DiscoverWatch.DOCUMENTARY, mood = DiscoverMood.TRUE_CRIME).at()
        assertEquals("99", crime.tv?.withGenres)
        assertEquals("33722", crime.tv?.withKeywords)
        assertEquals("99,18,10749", discoverAllGenres("99", "18,10749"))
        assertEquals("16", discoverAllGenres("16", "16"))
    }

    @Test
    fun `lighter never leaves out a genre the mood asks for`() {
        val dark = DiscoverAnswers(mood = DiscoverMood.DARK).pressTune(DiscoverTune.LIGHTER).at()
        val without = dark.movie?.withoutGenres.orEmpty().split(',')
        assertFalse(without.contains("80"))
        assertTrue(without.contains("27"))
    }

    @Test
    fun `date tunes follow today`() {
        assertEquals("2021-11-05", DiscoverAnswers().pressTune(DiscoverTune.NEWER).at().movie?.releaseDateGte)
        assertEquals("2006-11-05", DiscoverAnswers().pressTune(DiscoverTune.OLDER).at().tv?.releaseDateLte)
    }

    @Test
    fun `international leaves out america and keeps a country already set`() {
        assertEquals("JP", DiscoverAnswers(watch = DiscoverWatch.ANIME).pressTune(DiscoverTune.INTERNATIONAL).at().tv?.withOriginCountry)
        val other = DiscoverAnswers().pressTune(DiscoverTune.INTERNATIONAL).at().movie?.withOriginCountry.orEmpty().split('|')
        assertTrue(other.contains("GB"))
        assertTrue(other.contains("IN"))
        assertFalse(other.contains("US"))
    }

    @Test
    fun `from my country follows the box, with lower limits`() {
        val tuned = DiscoverAnswers().pressTune(DiscoverTune.FROM_COUNTRY)
        val india = tuned.at("IN")
        assertEquals("IN", india.movie?.withOriginCountry)
        assertNull(india.movie?.withOriginalLanguage)
        assertEquals(20, india.movie?.voteCountGte)
        assertEquals(5, india.tv?.voteCountGte)
        val france = tuned.at("fr")
        assertEquals("FR", france.movie?.withOriginCountry)
        assertEquals("fr", france.movie?.withOriginalLanguage)
        assertEquals("AU", tuned.at("AU").tv?.withOriginCountry)
        assertNull(tuned.at("AU").tv?.withOriginalLanguage)
    }

    @Test
    fun `from my country is not offered for anime, which has its own`() {
        assertFalse(DiscoverAnswers(watch = DiscoverWatch.ANIME).offersFromCountry)
        assertEquals("JP", DiscoverAnswers(watch = DiscoverWatch.ANIME, tunes = setOf(DiscoverTune.FROM_COUNTRY)).at("AU").tv?.withOriginCountry)
    }

    @Test
    fun `darker and hidden gems and better rated do what they say`() {
        assertEquals("53|80|27", DiscoverAnswers().pressTune(DiscoverTune.DARKER).at().movie?.withGenres)
        val gems = DiscoverAnswers().pressTune(DiscoverTune.HIDDEN_GEMS).at()
        assertEquals(DISCOVER_GEM_MAX_VOTES, gems.movie?.voteCountLte)
        assertTrue((gems.movie?.voteAverageGte ?: 0.0) >= 7.5)
        assertTrue((DiscoverAnswers().pressTune(DiscoverTune.BETTER_RATED).at().tv?.voteAverageGte ?: 0.0) >= 7.8)
    }

    @Test
    fun `talk, news, reality and soaps stay out of series`() {
        DiscoverMood.choicesFor(DiscoverWatch.ANYTHING).forEach { mood ->
            val without = DiscoverAnswers(mood = mood).at().tv?.withoutGenres.orEmpty().split(',')
            assertTrue(mood.name, without.containsAll(listOf("10763", "10764", "10766", "10767")))
        }
    }

    @Test
    fun `each mood asks for what it says on series`() {
        val feelGood = DiscoverAnswers(mood = DiscoverMood.FEEL_GOOD).at().tv!!
        assertEquals("35|10751", feelGood.withGenres)
        val scary = DiscoverAnswers(mood = DiscoverMood.SCARY).at().tv!!
        assertFalse(scary.withKeywords.orEmpty().split('|').contains("162846"))
        assertEquals("4565", scary.withoutKeywords)
        val romantic = DiscoverAnswers(mood = DiscoverMood.ROMANTIC).at().tv!!
        assertTrue(romantic.withoutGenres.orEmpty().split(',').containsAll(listOf("80", "9648")))
        val epic = DiscoverAnswers(mood = DiscoverMood.EPIC).at().tv!!
        assertTrue(epic.withoutGenres.orEmpty().split(',').contains("9648"))
        assertFalse(epic.withKeywords.isNullOrBlank())
    }

    @Test
    fun `mind-bending keeps horror and crime out and has no plain time travel`() {
        val s = DiscoverAnswers(mood = DiscoverMood.MIND).at()
        assertTrue(s.movie!!.withoutGenres.orEmpty().split(',').contains("27"))
        assertTrue(s.tv!!.withoutGenres.orEmpty().split(',').contains("80"))
        listOf("4379", "4565", "12565").forEach { assertFalse(it, s.movie!!.withKeywords.orEmpty().split('|').contains(it)) }
    }

    @Test
    fun `documentaries leave out comedy`() {
        val plain = DiscoverAnswers(watch = DiscoverWatch.DOCUMENTARY).at()
        assertTrue(plain.movie!!.withoutGenres.orEmpty().split(',').contains("35"))
        assertTrue(plain.tv!!.withoutGenres.orEmpty().split(',').contains("35"))
        assertTrue(DiscoverSlices.byId("genre_99")!!.movie!!.withoutGenres.orEmpty().split(',').contains("35"))
    }

    @Test
    fun `darker on a mood with no genre left stays a clean filter`() {
        val f = DiscoverAnswers(mood = DiscoverMood.ROMANTIC).pressTune(DiscoverTune.DARKER).at().tv!!
        assertNull(f.withGenres)
    }

    @Test
    fun `no combination leaves the filters impossible`() {
        all().forEach { base ->
            DiscoverTune.entries.forEach { tune ->
                val a = base.pressTune(tune)
                val s = a.at()
                listOfNotNull(s.movie, s.tv).forEach { f ->
                    val genres = f.withGenres.orEmpty().split(',', '|').filter(String::isNotBlank)
                    val without = f.withoutGenres.orEmpty().split(',')
                    assertTrue(a.encode(), genres.none { it in without })
                    assertTrue(a.encode(), (f.withRuntimeGte ?: 0) < (f.withRuntimeLte ?: Int.MAX_VALUE))
                    assertTrue(a.encode(), (f.voteCountGte ?: 0) < (f.voteCountLte ?: Int.MAX_VALUE))
                }
                assertTrue(a.encode(), s.movie != null || s.tv != null)
                assertTrue(a.titleParts().isNotEmpty())
            }
        }
    }

    @Test
    fun `relaxing loosens thresholds and keeps the answers`() {
        val f = DiscoverAnswers(mood = DiscoverMood.EPIC, family = true).at().movie!!
        val r = f.discoverRelaxed()
        assertTrue(r.voteCountGte!! < f.voteCountGte!!)
        assertTrue(r.voteAverageGte!! <= 6.0)
        assertEquals(f.certificationLte, r.certificationLte)
        assertEquals(f.withGenres, r.withGenres)
    }

    @Test
    fun `regions and the two added countries are in the picker`() {
        val regions = DiscoverSlices.inGroup(DiscoverSliceGroup.REGION)
        assertEquals(10, regions.size)
        assertEquals("IN|PK|BD|LK|NP|BT|MV|AF", DiscoverSlices.byId("region_south_asia")?.movie?.withOriginCountry)
        regions.forEach { slice ->
            assertTrue(slice.id, slice.titleRes != 0)
            assertEquals(slice.id, slice.movie?.withOriginCountry, slice.tv?.withOriginCountry)
            assertFalse(slice.id, slice.movie?.withOriginCountry.orEmpty().split('|').contains("US"))
        }
        assertEquals("GB|IE", DiscoverSlices.byId("region_uk_ireland")?.movie?.withOriginCountry)
        assertEquals("CA", DiscoverSlices.byId("country_CA")?.tv?.withOriginCountry)
        val hongKong = DiscoverSlices.byId("country_HK")
        assertEquals("HK", hongKong?.movie?.withOriginCountry)
        assertEquals(R.string.discover_country_hong_kong, hongKong?.titleRes)
    }

    @Test
    fun `the two new slices are in the picker`() {
        assertEquals(DiscoverSliceGroup.MOOD, DiscoverSlices.byId("family_night")?.group)
        assertEquals(DiscoverSliceGroup.LENGTH, DiscoverSlices.byId("complete_series")?.group)
        assertEquals("3", DiscoverSlices.byId("complete_series")?.tv?.withStatus)
        assertEquals(DiscoverSlices.all.size, DiscoverSlices.all.map { it.id }.toSet().size)
    }

    @Test
    fun `genres are slices for Your taste but not a picker group`() {
        assertFalse(DiscoverSliceGroup.GENRE.inPicker)
        assertEquals("10765", DiscoverSlices.byId("genre_878")?.tv?.withGenres)
        assertNull(DiscoverSlices.byId("genre_27")?.tv)
        assertEquals(878, discoverCanonicalGenre(10765))
        assertEquals(28, discoverCanonicalGenre(10759))
        assertEquals(18, discoverCanonicalGenre(18))
        assertEquals(setOf(878, 10765), discoverGenreLeaveOutIds(878))
    }

    @Test
    fun `a profile with a rating limit gets no moods made for grown-ups`() {
        val grownUp = setOf(DiscoverMood.EDGE, DiscoverMood.DARK, DiscoverMood.SCARY, DiscoverMood.ROMANTIC, DiscoverMood.SLOW)
        val kids = DiscoverMood.choicesFor(DiscoverWatch.ANYTHING, kids = true)
        assertTrue(kids.none { it in grownUp })
        assertTrue(DiscoverMood.MAGICAL in kids && DiscoverMood.LAUGH in kids && DiscoverMood.FEEL_GOOD in kids)
        assertFalse(DiscoverMood.DARK_FANTASY in DiscoverMood.choicesFor(DiscoverWatch.ANIME, kids = true))
        assertFalse(DiscoverMood.TRUE_CRIME in DiscoverMood.choicesFor(DiscoverWatch.DOCUMENTARY, kids = true))
        assertEquals(12, DiscoverMood.choicesFor(DiscoverWatch.ANYTHING).size)
    }
}
