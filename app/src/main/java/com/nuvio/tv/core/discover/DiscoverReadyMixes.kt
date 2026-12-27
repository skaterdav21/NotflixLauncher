package com.nuvio.tv.core.discover

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverMixes
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class DiscoverReadyTab(@StringRes val labelRes: Int) {
    DECADES(R.string.discover_premix_tab_decades),
    CLASSIC(R.string.discover_premix_tab_classic),
    MOODS(R.string.discover_premix_tab_moods),
    WORLD(R.string.discover_premix_tab_world),
    YEAR(R.string.discover_premix_tab_year)
}

/** Occasions with enough themed episodes to fill a mix; each can be played all year and leads in its own season. */
enum class DiscoverOccasion(
    val code: String,
    @StringRes val nameRes: Int,
    @StringRes val whyRes: Int,
    /** Countries where it leads in season; null for everywhere. */
    private val countries: Set<String>? = null
) {
    CHRISTMAS("christmas", R.string.discover_premix_christmas, R.string.discover_premix_why_christmas),
    HALLOWEEN("halloween", R.string.discover_premix_halloween, R.string.discover_premix_why_halloween),
    VALENTINES("valentines", R.string.discover_premix_valentines, R.string.discover_premix_why_valentines),
    THANKSGIVING("thanksgiving", R.string.discover_premix_thanksgiving, R.string.discover_premix_why_thanksgiving, setOf("US")),
    EASTER("easter", R.string.discover_premix_easter, R.string.discover_premix_why_easter);

    /** The days it leads, around [today]'s year. Christmas runs on to New Year's Day. */
    fun season(year: Int): ClosedRange<LocalDate> = when (this) {
        CHRISTMAS -> LocalDate.of(year, 12, 1)..LocalDate.of(year + 1, 1, 1)
        HALLOWEEN -> LocalDate.of(year, 10, 1)..LocalDate.of(year, 10, 31)
        VALENTINES -> LocalDate.of(year, 2, 1)..LocalDate.of(year, 2, 14)
        THANKSGIVING -> LocalDate.of(year, 11, 1)..LocalDate.of(year, 11, 30)
        EASTER -> discoverEaster(year).let { it.minusDays(21)..it.plusDays(1) }
    }

    fun inSeason(today: LocalDate, country: String = discoverRegion()): Boolean =
        (countries == null || country.uppercase() in countries) &&
            (today in season(today.year) || (this == CHRISTMAS && today in season(today.year - 1)))

    /** Names this year's season, so a tile hidden for it comes back the next time round. */
    fun seasonKey(today: LocalDate): String = "$code:" + (if (today in season(today.year)) today.year else today.year - 1)

    /** When its season next starts, for "Best in October". */
    fun nextStart(today: LocalDate): LocalDate {
        val now = season(today.year).start
        return if (now >= today) now else season(today.year + 1).start
    }
}

/** Easter Sunday, by the Gregorian computus. */
internal fun discoverEaster(year: Int): LocalDate {
    val a = year % 19
    val b = year / 100
    val c = year % 100
    val d = b / 4
    val e = b % 4
    val f = (b + 8) / 25
    val g = (b - f + 1) / 3
    val h = (19 * a + b - d - g + 15) % 30
    val i = c / 4
    val k = c % 4
    val l = (32 + 2 * e + 2 * i - h - k) % 7
    val m = (a + 11 * h + 22 * l) / 451
    val month = (h + l - 7 * m + 114) / 31
    val day = (h + l - 7 * m + 114) % 31 + 1
    return LocalDate.of(year, month, day)
}

/** One tile on the ready-made page. A recipe mix is filled by Discover; an occasion mix comes from the bundled list. */
data class DiscoverReadyMix(
    val key: String,
    val tab: DiscoverReadyTab,
    @StringRes val nameRes: Int,
    @StringRes val whyRes: Int,
    val recipe: DiscoverMixRecipe? = null,
    val occasion: DiscoverOccasion? = null,
    /** A wider span than the recipe's decade, for mixes that cross two. */
    val years: IntRange? = null,
    val familyOnly: Boolean = false,
    val notForFamily: Boolean = false
) {
    val id: String get() = DiscoverMixes.READY_PREFIX + key
}

object DiscoverReadyMixes {
    private fun decade(key: String, decade: DiscoverMixDecade, name: Int, why: Int) =
        DiscoverReadyMix(key, DiscoverReadyTab.DECADES, name, why, DiscoverMixRecipe(decade = decade))

    private fun world(from: DiscoverMixFrom) =
        DiscoverReadyMix("world_${from.code}", DiscoverReadyTab.WORLD, from.labelRes, R.string.discover_premix_why_world, DiscoverMixRecipe(from = from))

    private fun mood(key: String, feel: DiscoverMixFeel, why: Int, notForFamily: Boolean = false, familyOnly: Boolean = false) =
        DiscoverReadyMix(key, DiscoverReadyTab.MOODS, feel.labelRes, why, DiscoverMixRecipe(feel = feel), notForFamily = notForFamily, familyOnly = familyOnly)

    val all: List<DiscoverReadyMix> = buildList {
        add(decade("d70", DiscoverMixDecade.SEVENTIES, R.string.discover_premix_70s, R.string.discover_premix_why_decade))
        add(decade("d80", DiscoverMixDecade.EIGHTIES, R.string.discover_premix_80s, R.string.discover_premix_why_decade))
        add(decade("d90", DiscoverMixDecade.NINETIES, R.string.discover_premix_90s, R.string.discover_premix_why_decade))
        add(decade("d00", DiscoverMixDecade.NOUGHTIES, R.string.discover_premix_00s, R.string.discover_premix_why_decade))
        add(decade("d10", DiscoverMixDecade.TENS, R.string.discover_premix_2010s, R.string.discover_premix_why_decade))
        add(decade("d20", DiscoverMixDecade.TWENTIES, R.string.discover_premix_2020s, R.string.discover_premix_why_decade))
        add(DiscoverReadyMix("sitcoms", DiscoverReadyTab.CLASSIC, R.string.discover_premix_sitcoms, R.string.discover_premix_why_sitcoms, DiscoverMixRecipe(kind = DiscoverMixKind.SITCOMS)))
        add(
            DiscoverReadyMix(
                "saturday", DiscoverReadyTab.CLASSIC, R.string.discover_premix_saturday, R.string.discover_premix_why_saturday,
                DiscoverMixRecipe(decade = DiscoverMixDecade.EIGHTIES, kind = DiscoverMixKind.CARTOONS, from = DiscoverMixFrom.US),
                years = 1980..1999
            )
        )
        add(DiscoverReadyMix("cops", DiscoverReadyTab.CLASSIC, R.string.discover_premix_cops, R.string.discover_premix_why_cops, DiscoverMixRecipe(kind = DiscoverMixKind.CRIME), notForFamily = true))
        add(DiscoverReadyMix("scifi", DiscoverReadyTab.CLASSIC, R.string.discover_premix_scifi, R.string.discover_premix_why_scifi, DiscoverMixRecipe(kind = DiscoverMixKind.SCI_FI)))
        add(mood("feel_good", DiscoverMixFeel.FEEL_GOOD, R.string.discover_premix_why_feel_good))
        add(mood("laugh", DiscoverMixFeel.LAUGH, R.string.discover_premix_why_laugh))
        add(mood("edge", DiscoverMixFeel.EDGE, R.string.discover_premix_why_edge, notForFamily = true))
        add(mood("weird", DiscoverMixFeel.WEIRD, R.string.discover_premix_why_weird, notForFamily = true))
        add(mood("magical", DiscoverMixFeel.MAGICAL, R.string.discover_premix_why_magical, familyOnly = true))
        add(mood("action", DiscoverMixFeel.ACTION, R.string.discover_premix_why_action, familyOnly = true))
        DiscoverMixFrom.entries.filter { it != DiscoverMixFrom.ANYWHERE }.forEach { add(world(it)) }
        DiscoverOccasion.entries.forEach { occasion ->
            add(DiscoverReadyMix("year_${occasion.code}", DiscoverReadyTab.YEAR, occasion.nameRes, occasion.whyRes, occasion = occasion))
        }
    }

    fun byId(id: String): DiscoverReadyMix? = all.firstOrNull { it.id == id }

    /**
     * The tiles a tab shows: occasions in season lead, then the next to come. On World the countries the profile
     * watches most lead, then the viewer's own country, then the rest in their usual order.
     */
    fun tab(
        tab: DiscoverReadyTab,
        family: Boolean,
        today: LocalDate,
        country: String,
        taste: Map<String, Double> = emptyMap()
    ): List<DiscoverReadyMix> {
        val shown = all.filter { it.tab == tab && !(family && it.notForFamily) && !(it.familyOnly && !family) }
        return when (tab) {
            DiscoverReadyTab.YEAR -> shown.sortedWith(
                compareByDescending<DiscoverReadyMix> { it.occasion?.inSeason(today, country) == true }
                    .thenBy { it.occasion?.nextStart(today) }
            )
            DiscoverReadyTab.WORLD -> {
                val own = country.uppercase()
                fun codes(mix: DiscoverReadyMix) = mix.recipe?.from?.countries?.split('|').orEmpty()
                shown.sortedWith(
                    compareByDescending<DiscoverReadyMix> { mix -> codes(mix).sumOf { taste[it] ?: 0.0 } }
                        .thenByDescending { mix -> own in codes(mix) }
                )
            }
            else -> shown
        }
    }

    /** The occasion that leads today, if any: the one Home shows. */
    fun inSeason(today: LocalDate, country: String = discoverRegion()): DiscoverReadyMix? =
        all.firstOrNull { it.occasion?.inSeason(today, country) == true }
}

/** A ready-made mix is rebuilt once a week, from Monday. */
internal fun discoverReadyFresh(builtAt: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
    if (builtAt <= 0L) return false
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant().toEpochMilli()
    return builtAt >= monday
}

/** The same shuffle all week, a new one each Monday. */
internal fun discoverReadyWeekSeed(today: LocalDate = LocalDate.now()): Long =
    today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
