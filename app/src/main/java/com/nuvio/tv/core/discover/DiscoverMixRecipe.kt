package com.nuvio.tv.core.discover

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.TmdbCollectionFilters
import java.time.LocalDate

private const val COMEDY = "35"
private const val ANIMATION_GENRE = "16"
private const val CRIME_GENRE = "80"
private const val MYSTERY = "9648"
private const val SCI_FI_GENRE = "10765"
private const val DOCUMENTARY_GENRE = "99"
private const val FAMILY_GENRE = "10751"
private const val KIDS = "10762"
private const val ACTION = "10759"

/** Kinds of show where any episode works on its own, which is what a shuffle needs. */
private const val EPISODIC = "$COMEDY|$ANIMATION_GENRE|$CRIME_GENRE|$SCI_FI_GENRE|$MYSTERY|$ACTION|$FAMILY_GENRE|$KIDS"
private const val PEOPLE = "10763,10764,10766,10767"
private const val DRAMA = "18"
private const val SITCOM_WORDS = "193171|381587|210605"
private const val POLICE_WORDS = "268067|15167"
private const val POLICE_WORDS_WIDE = "268067|15167|6149|703"
private const val SPACE_WORDS = "281358|9882|3801"
private const val SPACE_ONLY_WORDS = "9882|3801"
private const val END_OF_WORLD_WORDS = "4565|4458"
private const val ADULT_CARTOON_WORDS = "161919|315444"
private const val RECIPE_PREFIX = "r"
private const val ANY = "x"

enum class DiscoverMixDecade(val code: String, @StringRes val labelRes: Int, val from: Int?, val to: Int?) {
    ANY("x", R.string.discover_premix_any, null, null),
    SEVENTIES("70", R.string.discover_premix_70s, 1970, 1979),
    EIGHTIES("80", R.string.discover_premix_80s, 1980, 1989),
    NINETIES("90", R.string.discover_premix_90s, 1990, 1999),
    NOUGHTIES("00", R.string.discover_premix_00s, 2000, 2009),
    TENS("10", R.string.discover_premix_2010s, 2010, 2019),
    TWENTIES("20", R.string.discover_premix_2020s, 2020, null)
}

/**
 * A TMDB genre tag says little on its own (Wednesday carries Comedy), so a kind can also ask for TMDB keywords.
 * When the keywords leave too few shows, the loose form drops them and leaves out the genres that mark a show as
 * something else.
 */
enum class DiscoverMixKind(
    val code: String,
    @StringRes val labelRes: Int,
    val genres: String?,
    val leaveOut: String? = null,
    val countries: String? = null,
    val keywords: String? = null,
    val looseKeywords: String? = null,
    val looseLeaveOut: String? = null,
    val leaveOutWords: String? = null,
    val classicKeywords: String? = null,
    val classicLeaveOutWords: String? = null
) {
    ANY("x", R.string.discover_premix_any, null),
    SITCOMS(
        "s", R.string.discover_premix_sitcoms, COMEDY, ANIMATION_GENRE, keywords = SITCOM_WORDS,
        looseLeaveOut = "$ANIMATION_GENRE,$DRAMA,$SCI_FI_GENRE,$ACTION,$CRIME_GENRE,$MYSTERY"
    ),
    CARTOONS("c", R.string.discover_premix_cartoons, ANIMATION_GENRE, countries = "US|GB|CA|AU|FR|IE", leaveOutWords = ADULT_CARTOON_WORDS),
    CRIME(
        "k", R.string.discover_premix_crime, CRIME_GENRE, "$ANIMATION_GENRE,$SCI_FI_GENRE", keywords = POLICE_WORDS,
        looseKeywords = POLICE_WORDS_WIDE
    ),
    SCI_FI(
        "f", R.string.discover_premix_scifi, SCI_FI_GENRE, ANIMATION_GENRE, keywords = SPACE_WORDS,
        classicKeywords = SPACE_ONLY_WORDS, classicLeaveOutWords = END_OF_WORLD_WORDS
    ),
    ANIME("a", R.string.discover_premix_anime, ANIMATION_GENRE, countries = "JP"),
    DOCS("d", R.string.discover_premix_docs, DOCUMENTARY_GENRE)
}

/** Moods a mix for the whole family does not offer, the same ones the Moods tab leaves out on Family night. */
internal val DISCOVER_NOT_FAMILY_FEELS = setOf(DiscoverMixFeel.EDGE, DiscoverMixFeel.WEIRD, DiscoverMixFeel.DARK)

/**
 * The moods a mix can take, each the same as the mood tab of the same name. The last two fill the Moods tab on Family
 * night only and are not offered in Mix your own.
 */
enum class DiscoverMixFeel(val code: String, val mood: DiscoverMood?, val own: Boolean = true) {
    ANY("x", null),
    FEEL_GOOD("g", DiscoverMood.FEEL_GOOD),
    LAUGH("l", DiscoverMood.LAUGH),
    EDGE("e", DiscoverMood.EDGE),
    WEIRD("w", DiscoverMood.WEIRD),
    DARK("d", DiscoverMood.DARK),
    MAGICAL("m", DiscoverMood.MAGICAL, own = false),
    ACTION("a", DiscoverMood.ACTION, own = false);

    @get:StringRes
    val labelRes: Int get() = mood?.labelRes ?: R.string.discover_premix_any
}

/** Small neighbours share a tile: alone they have too few shows for a mix. */
enum class DiscoverMixFrom(val code: String, @StringRes val labelRes: Int, val countries: String?) {
    ANYWHERE("x", R.string.discover_premix_anywhere, null),
    US("us", R.string.discover_premix_from_us, "US"),
    UK_IRELAND("uk", R.string.discover_premix_from_uk, "GB|IE"),
    CANADA("ca", R.string.discover_premix_from_canada, "CA"),
    AUSTRALIA_NZ("au", R.string.discover_premix_from_australia, "AU|NZ"),
    KOREA("kr", R.string.discover_premix_from_korea, "KR"),
    JAPAN("jp", R.string.discover_premix_from_japan, "JP"),
    CHINESE("zh", R.string.discover_premix_from_chinese, "CN|TW|HK"),
    SPAIN("es", R.string.discover_premix_from_spain, "ES"),
    FRANCE("fr", R.string.discover_premix_from_france, "FR"),
    GERMANY("de", R.string.discover_premix_from_germany, "DE"),
    ITALY("it", R.string.discover_premix_from_italy, "IT"),
    NORDIC("no", R.string.discover_premix_from_nordic, "DK|SE|NO|FI|IS"),
    LATIN_AMERICA("la", R.string.discover_premix_from_latin, "MX|CO|AR|CL|BR"),
    TURKEY("tr", R.string.discover_premix_from_turkey, "TR"),
    INDIA("in", R.string.discover_premix_from_india, "IN"),
    THAILAND("th", R.string.discover_premix_from_thailand, "TH")
}

enum class DiscoverMixBlend(val code: String, @StringRes val labelRes: Int) {
    CLOSE("c", R.string.discover_premix_blend_close),
    BALANCED("b", R.string.discover_premix_blend_balanced),
    SURPRISE("s", R.string.discover_premix_blend_surprise)
}

/** The choices behind a mix Discover fills by itself. */
data class DiscoverMixRecipe(
    val decade: DiscoverMixDecade = DiscoverMixDecade.ANY,
    val kind: DiscoverMixKind = DiscoverMixKind.ANY,
    val feel: DiscoverMixFeel = DiscoverMixFeel.ANY,
    val from: DiscoverMixFrom = DiscoverMixFrom.ANYWHERE,
    val blend: DiscoverMixBlend = DiscoverMixBlend.BALANCED,
    val family: Boolean = false
) {
    fun encode(): String = listOf(RECIPE_PREFIX, decade.code, kind.code, feel.code, from.code, blend.code, if (family) "f" else ANY)
        .joinToString(".")

    companion object {
        fun decode(raw: String?): DiscoverMixRecipe? {
            val parts = raw?.split('.') ?: return null
            if (parts.size != 7 || parts[0] != RECIPE_PREFIX) return null
            return DiscoverMixRecipe(
                decade = DiscoverMixDecade.entries.firstOrNull { it.code == parts[1] } ?: return null,
                kind = DiscoverMixKind.entries.firstOrNull { it.code == parts[2] } ?: return null,
                feel = DiscoverMixFeel.entries.firstOrNull { it.code == parts[3] } ?: return null,
                from = DiscoverMixFrom.entries.firstOrNull { it.code == parts[4] } ?: return null,
                blend = DiscoverMixBlend.entries.firstOrNull { it.code == parts[5] } ?: return null,
                family = parts[6] == "f"
            )
        }
    }
}

/**
 * The TMDB search for a recipe's shows. A mood brings its own genres and keywords, as on the mood tabs; the kind then
 * narrows to its first genre, since TMDB cannot ask for "this and (that or that)".
 * [years] widens the decade by that many years each side, [votes] lowers the vote floor, when too few shows fit.
 */
internal fun DiscoverMixRecipe.filters(
    country: String,
    today: LocalDate = LocalDate.now(),
    years: Int = 0,
    votes: Int = 50,
    strict: Boolean = true,
    classic: Boolean = false
): TmdbCollectionFilters {
    val mood = feel.mood
    var f = if (mood != null) {
        DiscoverAnswers(DiscoverWatch.SERIES, mood, DiscoverTime.ANY, family).slice(today, country).tv ?: TmdbCollectionFilters()
    } else if (family) {
        DiscoverAnswers(DiscoverWatch.SERIES, null, DiscoverTime.ANY, true).slice(today, country).tv ?: TmdbCollectionFilters()
    } else TmdbCollectionFilters()
    val genres = kind.genres
    f = when {
        genres == null && f.withGenres == null && f.withKeywords == null -> f.copy(withGenres = EPISODIC)
        genres == null -> f
        f.withGenres == null -> f.copy(withGenres = genres)
        else -> f.copy(withGenres = discoverAllGenres(genres.substringBefore('|'), f.withGenres))
    }
    val words = when {
        classic && kind.classicKeywords != null -> kind.classicKeywords
        strict -> kind.keywords
        else -> kind.looseKeywords
    }
    if (words != null && f.withKeywords == null) f = f.copy(withKeywords = words)
    val kindLeaveOut = if (strict) kind.leaveOut else kind.looseLeaveOut ?: kind.leaveOut
    val leaveOut = listOfNotNull(f.withoutGenres, kindLeaveOut, PEOPLE).flatMap { it.split(',') }
        .filter { it.isNotBlank() && it !in f.withGenres.orEmpty().split(',', '|') }.distinct()
    f = f.copy(withoutGenres = leaveOut.joinToString(",").ifBlank { null })
    val leaveOutWords = listOfNotNull(kind.leaveOutWords, kind.classicLeaveOutWords?.takeIf { classic })
    if (leaveOutWords.isNotEmpty()) f = f.copy(withoutKeywords = (listOfNotNull(f.withoutKeywords) + leaveOutWords).joinToString("|"))
    decade.from?.let { f = f.copy(releaseDateGte = "${it - years}-01-01") }
    if (decade.from != null) {
        f = f.copy(releaseDateLte = "${minOf((decade.to ?: today.year) + years, today.year)}-12-31")
    }
    val countries = from.countries ?: kind.countries
    if (countries != null) f = f.copy(withOriginCountry = countries)
    val floor = if (from.countries != null || decade == DiscoverMixDecade.SEVENTIES) minOf(votes, SMALL_FLOOR) else votes
    return f.copy(voteCountGte = minOf(f.voteCountGte ?: floor, floor))
}

private const val SMALL_FLOOR = 20

/**
 * The kinds where any episode works on its own: a decade or a country with no kind chosen is built from these. Their
 * sci-fi part is space adventures only, as broad "science fiction" and end-of-the-world stories run season-long.
 */
internal val DISCOVER_CLASSIC_KINDS = listOf(DiscoverMixKind.SITCOMS, DiscoverMixKind.CRIME, DiscoverMixKind.CARTOONS, DiscoverMixKind.SCI_FI)

/** Fewer than this from those kinds (Korea, Latin America) and the mix keeps the broad search for that place. */
internal const val DISCOVER_CLASSIC_FEWEST = 40

/** Below this many region-only shows, co-productions that list the region first are let back in. */
internal const val DISCOVER_REGION_FEWEST = 30

/**
 * Shows made in the region only, so Clickbait (Australia and the US) stays out of Australian and NZ. A region with
 * few of those is topped up with co-productions that name it first.
 */
internal fun discoverFromRegion(picks: List<DiscoverPick>, from: DiscoverMixFrom): List<DiscoverPick> {
    val codes = from.countries?.split('|')?.toSet() ?: return picks
    val only = picks.filter { pick -> pick.origin.all { it in codes } }
    if (only.size >= DISCOVER_REGION_FEWEST) return only
    return only + picks.filter { pick -> pick !in only && pick.origin.firstOrNull() in codes }
}
