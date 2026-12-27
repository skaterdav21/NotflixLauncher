package com.nuvio.tv.core.discover

import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.TmdbCollectionFilters
import java.time.LocalDate
import java.util.Locale

enum class DiscoverSide { MOVIE, SERIES }

enum class DiscoverWatch(val code: String, @StringRes val labelRes: Int, @StringRes val titleRes: Int) {
    ANYTHING("a", R.string.library_type_all, R.string.library_type_all),
    MOVIE("m", R.string.discover_title_movies, R.string.discover_title_movies),
    SERIES("s", R.string.discover_watch_series, R.string.discover_title_series),
    ANIME("n", R.string.discover_watch_anime, R.string.discover_watch_anime),
    DOCUMENTARY("d", R.string.discover_watch_documentary, R.string.discover_title_documentaries)
}

/** Keywords mark the choices made only for anime or documentaries, which have no slice of their own. */
enum class DiscoverMood(
    val code: String,
    @StringRes val labelRes: Int,
    @StringRes val whyRes: Int = 0,
    val sliceId: String? = null,
    val keywords: String? = null
) {
    FEEL_GOOD("fg", R.string.discover_slice_feel_good, R.string.discover_why_feel_good, "mood_feel_good"),
    LAUGH("la", R.string.discover_slice_laugh, R.string.discover_why_laugh, "mood_laugh"),
    ACTION("ac", R.string.discover_slice_action, R.string.discover_why_action, "mood_action"),
    EDGE("ed", R.string.discover_slice_edge, R.string.discover_why_edge, "mood_edge"),
    MIND("mi", R.string.discover_slice_mind, R.string.discover_why_mind, "mood_mind"),
    DARK("da", R.string.discover_slice_dark, R.string.discover_why_dark, "mood_dark"),
    SCARY("sc", R.string.discover_slice_scary, R.string.discover_why_scary, "mood_scary"),
    ROMANTIC("ro", R.string.discover_slice_romantic, R.string.discover_why_romantic, "mood_romantic"),
    EPIC("ep", R.string.discover_slice_epic, R.string.discover_why_epic, "mood_epic"),
    TEARS("te", R.string.discover_slice_tears, R.string.discover_why_tears, "mood_tears"),
    SLOW("sl", R.string.discover_slice_slow, R.string.discover_why_slow, "mood_slow"),
    WEIRD("we", R.string.discover_slice_weird, R.string.discover_why_weird, "mood_weird"),
    SHOUNEN("as", R.string.discover_anime_shounen, keywords = "207826"),
    ISEKAI("ai", R.string.discover_anime_isekai, keywords = "237451"),
    SLICE_OF_LIFE("al", R.string.discover_anime_slice_of_life, keywords = "9914"),
    MECHA("am", R.string.discover_anime_mecha, keywords = "10046"),
    PSYCHOLOGICAL("ap", R.string.discover_anime_psychological, keywords = "272553|12565"),
    MAGICAL_GIRL("ag", R.string.discover_anime_magical_girl, keywords = "292887"),
    SPORT_ANIME("ab", R.string.discover_topic_sport, keywords = "6075"),
    DARK_FANTASY("ad", R.string.discover_anime_dark_fantasy, keywords = "177895"),
    SAMURAI("au", R.string.discover_anime_samurai, keywords = "1462"),
    TRUE_CRIME("dc", R.string.discover_topic_true_crime, keywords = "33722"),
    NATURE("dn", R.string.discover_topic_nature, keywords = "18330|221355|9902"),
    HISTORY("dh", R.string.discover_topic_history, keywords = "282633|5565"),
    SPACE("ds", R.string.discover_topic_space, keywords = "9882|3801"),
    FOOD("df", R.string.discover_topic_food, keywords = "10637"),
    MUSIC("dm", R.string.discover_topic_music, keywords = "283297"),
    SPORT("dp", R.string.discover_topic_sport, keywords = "333328"),
    WAR("dw", R.string.discover_topic_war, keywords = "273967"),
    SCIENCE("dx", R.string.discover_topic_science, keywords = "287067|1576"),
    TRAVEL("dt", R.string.discover_topic_travel, keywords = "9935"),
    ART("dr", R.string.discover_topic_art, keywords = "14893"),
    POLITICS("dl", R.string.discover_topic_politics, keywords = "6078"),
    MAGICAL("fm", R.string.discover_family_magical, keywords = "2343");

    companion object {
        private val GENERAL = listOf(FEEL_GOOD, LAUGH, ACTION, EDGE, MIND, DARK, SCARY, ROMANTIC, EPIC, TEARS, SLOW, WEIRD)
        private val FAMILY = listOf(FEEL_GOOD, LAUGH, ACTION, EDGE, MIND, DARK, MAGICAL, ROMANTIC, EPIC, TEARS, SLOW, WEIRD)
        private val ANIME = listOf(
            FEEL_GOOD, LAUGH, SHOUNEN, ISEKAI, SLICE_OF_LIFE, MECHA, PSYCHOLOGICAL, ROMANTIC, MAGICAL_GIRL, SPORT_ANIME, DARK_FANTASY, SAMURAI
        )
        private val TOPICS = listOf(TRUE_CRIME, NATURE, HISTORY, SPACE, FOOD, MUSIC, SPORT, WAR, SCIENCE, TRAVEL, ART, POLITICS)
        private val NOT_FOR_KIDS = setOf(EDGE, DARK, SCARY, ROMANTIC, SLOW, PSYCHOLOGICAL, DARK_FANTASY, SAMURAI, TRUE_CRIME, WAR, POLITICS)

        /** A profile with a rating limit gets the family moods without the ones made for grown-ups. */
        fun choicesFor(watch: DiscoverWatch, family: Boolean = false, kids: Boolean = false): List<DiscoverMood> {
            val all = when (watch) {
                DiscoverWatch.ANIME -> ANIME
                DiscoverWatch.DOCUMENTARY -> TOPICS
                else -> if (family || kids) FAMILY else GENERAL
            }
            return if (kids) all.filterNot { it in NOT_FOR_KIDS } else all
        }
    }
}

enum class DiscoverTime(val code: String, @StringRes val labelRes: Int, @StringRes val titleRes: Int, val only: DiscoverSide? = null) {
    ANY("a", R.string.discover_time_any, R.string.discover_time_any),
    SHORT("s", R.string.discover_time_short, R.string.discover_time_short),
    LONG("l", R.string.discover_time_long, R.string.discover_time_long),
    UNDER_90("u", R.string.discover_time_under_90, R.string.discover_slice_under_90, DiscoverSide.MOVIE),
    UNDER_120("v", R.string.discover_slice_under_120, R.string.discover_slice_under_120, DiscoverSide.MOVIE),
    LONG_FILM("g", R.string.discover_time_long_film, R.string.discover_slice_long_film, DiscoverSide.MOVIE),
    QUICK_EPISODES("q", R.string.discover_slice_quick_episode, R.string.discover_slice_quick_episode, DiscoverSide.SERIES),
    ABOUT_AN_HOUR("h", R.string.discover_time_hour, R.string.discover_time_hour, DiscoverSide.SERIES),
    WEEKEND("w", R.string.discover_time_weekend, R.string.discover_time_weekend, DiscoverSide.SERIES),
    COMPLETE("c", R.string.discover_complete_series, R.string.discover_complete_series, DiscoverSide.SERIES),
    ANIME_SERIES("n", R.string.discover_time_anime_series, R.string.discover_time_anime_series, DiscoverSide.SERIES),
    ANIME_FILM("f", R.string.discover_time_anime_film, R.string.discover_time_anime_film, DiscoverSide.MOVIE),
    SHORT_SERIES("r", R.string.discover_time_short_series, R.string.discover_time_short_series, DiscoverSide.SERIES),
    FEATURE("t", R.string.discover_time_feature, R.string.discover_time_feature, DiscoverSide.MOVIE),
    DOC_SERIES("d", R.string.discover_time_doc_series, R.string.discover_time_doc_series, DiscoverSide.SERIES),
    MINISERIES("m", R.string.discover_slice_miniseries, R.string.discover_slice_miniseries, DiscoverSide.SERIES);

    companion object {
        fun choicesFor(watch: DiscoverWatch): List<DiscoverTime> = when (watch) {
            DiscoverWatch.ANYTHING -> listOf(ANY, SHORT, LONG)
            DiscoverWatch.MOVIE -> listOf(ANY, UNDER_90, UNDER_120, LONG_FILM)
            DiscoverWatch.SERIES -> listOf(ANY, QUICK_EPISODES, ABOUT_AN_HOUR, WEEKEND, COMPLETE)
            DiscoverWatch.ANIME -> listOf(ANY, ANIME_SERIES, ANIME_FILM, SHORT_SERIES, COMPLETE)
            DiscoverWatch.DOCUMENTARY -> listOf(ANY, UNDER_90, FEATURE, DOC_SERIES, MINISERIES)
        }
    }
}

enum class DiscoverTune(val code: String, @StringRes val labelRes: Int) {
    LIGHTER("l", R.string.discover_tune_lighter),
    DARKER("r", R.string.discover_tune_darker),
    NEWER("n", R.string.discover_tune_newer),
    OLDER("o", R.string.discover_tune_older),
    BETTER_RATED("b", R.string.discover_tune_better_rated),
    HIDDEN_GEMS("k", R.string.discover_row_gems),
    INTERNATIONAL("a", R.string.discover_tune_international),
    FROM_COUNTRY("c", R.string.discover_tune_from_country_row)
}

private const val SERIES_PEOPLE_MEAN = "10763,10764,10766,10767"
private const val HORROR = "27"
private const val LIGHTER_MOVIE = "27,53,80,10752"
private const val LIGHTER_SERIES = "80,9648,10768"
private const val DARKER_MOVIE = "53|80|27"
private const val DARKER_SERIES = "80|9648"
private const val NOT_DARK_GENRES = "35,10751,16"
private const val ANIMATION = "16"
private const val DOCUMENTARY = "99"
private const val JAPAN = "JP"
private const val ENDED = "3"
private const val MINISERIES = "2"
private const val INTERNATIONAL_COUNTRIES = "GB|AU|CA|IE|NZ|FR|DE|IT|ES|SE|DK|NO|NL|BE|KR|JP|IN|MX|BR|CN|HK|TR"
private const val NEWER_YEARS = 5L
private const val OLDER_YEARS = 20L
private const val ANSWERS_PREFIX = "q"

/** The rating that counts as PG, only where TMDB's list for that country was checked to be sensible. */
private val FAMILY_FILM = mapOf("US" to "PG", "AU" to "PG", "GB" to "PG", "DE" to "6", "NL" to "9", "IE" to "PG")
private val FAMILY_SERIES = mapOf("US" to "TV-PG", "AU" to "PG", "GB" to "PG", "DE" to "6", "NL" to "9")

/** Co-productions carry a country's flag too; requiring the language keeps its own films, where it has one main language. */
private val COUNTRY_LANGUAGE = mapOf(
    "FR" to "fr", "DE" to "de", "IT" to "it", "ES" to "es", "JP" to "ja", "KR" to "ko", "BR" to "pt", "PT" to "pt",
    "TR" to "tr", "SE" to "sv", "NO" to "no", "DK" to "da", "FI" to "fi", "NL" to "nl", "PL" to "pl", "RU" to "ru",
    "GR" to "el", "TH" to "th", "ID" to "id", "CN" to "zh"
)

internal fun discoverFamilyRating(side: DiscoverSide, country: String): Pair<String, String> {
    val table = if (side == DiscoverSide.MOVIE) FAMILY_FILM else FAMILY_SERIES
    val code = country.uppercase(Locale.ROOT)
    return table[code]?.let { code to it } ?: ("US" to table.getValue("US"))
}

/** A box's own country has few votes on TMDB if it is small, so its list has lower limits than the rest. */
internal fun TmdbCollectionFilters.discoverFromCountry(country: String, movie: Boolean): TmdbCollectionFilters {
    val code = country.uppercase(Locale.ROOT)
    return copy(
        withOriginCountry = code,
        withOriginalLanguage = COUNTRY_LANGUAGE[code] ?: withOriginalLanguage,
        voteCountGte = minOf(voteCountGte ?: Int.MAX_VALUE, if (movie) 20 else 5),
        voteAverageGte = minOf(voteAverageGte ?: 6.0, 6.0)
    )
}

data class DiscoverAnswers(
    val watch: DiscoverWatch = DiscoverWatch.ANYTHING,
    val mood: DiscoverMood? = null,
    val time: DiscoverTime = DiscoverTime.ANY,
    val family: Boolean = false,
    val tunes: Set<DiscoverTune> = emptySet()
) {
    val isUnset: Boolean get() = this == DiscoverAnswers()

    val offersFromCountry: Boolean get() = watch != DiscoverWatch.ANIME

    /** Pressing the chip that is on takes it back. A type keeps only the answers it offers too. */
    fun pressWatch(next: DiscoverWatch): DiscoverAnswers {
        val chosen = if (watch == next) DiscoverWatch.ANYTHING else next
        return copy(
            watch = chosen,
            mood = mood?.takeIf { it in DiscoverMood.choicesFor(chosen, family) },
            time = time.takeIf { it in DiscoverTime.choicesFor(chosen) } ?: DiscoverTime.ANY,
            tunes = emptySet()
        )
    }

    fun pressMood(next: DiscoverMood): DiscoverAnswers = copy(mood = if (mood == next) null else next, tunes = emptySet())

    fun pressTime(next: DiscoverTime): DiscoverAnswers = copy(time = if (time == next) DiscoverTime.ANY else next, tunes = emptySet())

    fun pressFamily(on: Boolean): DiscoverAnswers =
        copy(family = on, mood = mood?.takeIf { it in DiscoverMood.choicesFor(watch, on) }, tunes = emptySet())

    fun pressTune(tune: DiscoverTune): DiscoverAnswers {
        val without = when (tune) {
            DiscoverTune.NEWER -> tunes - DiscoverTune.OLDER
            DiscoverTune.OLDER -> tunes - DiscoverTune.NEWER
            DiscoverTune.LIGHTER -> tunes - DiscoverTune.DARKER
            DiscoverTune.DARKER -> tunes - DiscoverTune.LIGHTER
            DiscoverTune.INTERNATIONAL -> tunes - DiscoverTune.FROM_COUNTRY
            DiscoverTune.FROM_COUNTRY -> tunes - DiscoverTune.INTERNATIONAL
            else -> tunes
        }
        return copy(tunes = if (tune in tunes) tunes - tune else without + tune)
    }

    fun encode(): String = listOf(
        ANSWERS_PREFIX,
        watch.code,
        mood?.code ?: "x",
        time.code,
        if (family) "f" else "x",
        tunes.map { it.code }.sorted().joinToString("")
    ).joinToString(".")

    fun titleParts(): List<Int> = buildList {
        mood?.let { add(it.labelRes) }
        if (watch != DiscoverWatch.ANYTHING) add(watch.titleRes)
        if (time != DiscoverTime.ANY) add(time.titleRes)
        if (family) add(R.string.discover_family_night)
        DiscoverTune.entries.filter { it in tunes }.forEach { add(it.labelRes) }
        if (isEmpty()) add(watch.titleRes)
    }

    fun slice(today: LocalDate = LocalDate.now(), country: String = discoverRegion()): DiscoverSlice {
        val base = mood?.sliceId?.let { DiscoverSlices.byId(it) }
        val movie = if (watch == DiscoverWatch.SERIES || time.only == DiscoverSide.SERIES) null
        else side(DiscoverSide.MOVIE, base?.movie ?: TmdbCollectionFilters(voteAverageGte = 6.8, voteCountGte = 300), today, country)
        val tv = if (watch == DiscoverWatch.MOVIE || time.only == DiscoverSide.MOVIE) null
        else side(DiscoverSide.SERIES, base?.tv ?: TmdbCollectionFilters(voteAverageGte = 7.0, voteCountGte = 100), today, country)
        return DiscoverSlice(
            id = encode(),
            group = DiscoverSliceGroup.MOOD,
            movie = movie,
            tv = tv,
            titleParts = titleParts()
        )
    }

    private fun side(side: DiscoverSide, start: TmdbCollectionFilters, today: LocalDate, country: String): TmdbCollectionFilters {
        val movie = side == DiscoverSide.MOVIE
        var f = start
        fun votes(atMost: Int) { f = f.copy(voteCountGte = minOf(f.voteCountGte ?: atMost, atMost)) }
        fun average(atMost: Double) { f = f.copy(voteAverageGte = minOf(f.voteAverageGte ?: atMost, atMost)) }
        fun leaveOut(genres: String) {
            val wanted = f.withGenres.orEmpty().split(',', '|').toSet()
            val merged = (f.withoutGenres.orEmpty().split(',') + genres.split(','))
                .filter { it.isNotBlank() && it !in wanted }.distinct()
            f = f.copy(withoutGenres = merged.joinToString(",").ifBlank { null })
        }
        when (watch) {
            DiscoverWatch.ANIME -> {
                f = f.copy(
                    withGenres = discoverAllGenres(ANIMATION, f.withGenres),
                    withoutGenres = f.withoutGenres?.split(',')?.filter { it != ANIMATION }?.joinToString(",")?.ifBlank { null },
                    withOriginCountry = JAPAN,
                    withKeywords = mood?.keywords ?: f.withKeywords?.takeIf { start.withGenres == null }
                )
                if (mood?.keywords != null) { votes(if (movie) 10 else 5); average(6.0) } else votes(if (movie) 100 else 50)
            }
            DiscoverWatch.DOCUMENTARY -> {
                f = f.copy(withGenres = DOCUMENTARY, withoutGenres = DISCOVER_NOT_DOCUMENTARY, withKeywords = mood?.keywords, withoutKeywords = null)
                if (mood != null) { votes(if (movie) 20 else 5); average(6.5) } else votes(if (movie) 100 else 30)
            }
            else -> if (mood?.keywords != null) {
                f = f.copy(withKeywords = mood.keywords)
                votes(if (movie) 50 else 10)
                average(6.0)
            }
        }
        when (time) {
            DiscoverTime.SHORT -> f = f.copy(withRuntimeLte = if (movie) 90 else 30)
            DiscoverTime.LONG -> f = f.copy(withRuntimeGte = if (movie) 150 else 40)
            DiscoverTime.UNDER_90 -> f = f.copy(withRuntimeLte = 90)
            DiscoverTime.UNDER_120 -> f = f.copy(withRuntimeLte = 120, withRuntimeGte = 60)
            DiscoverTime.LONG_FILM -> f = f.copy(withRuntimeGte = 150)
            DiscoverTime.QUICK_EPISODES -> f = f.copy(withRuntimeLte = 30)
            DiscoverTime.ABOUT_AN_HOUR -> f = f.copy(withRuntimeGte = 40, withRuntimeLte = 70)
            DiscoverTime.WEEKEND, DiscoverTime.MINISERIES -> { f = f.copy(withType = MINISERIES); votes(50) }
            DiscoverTime.SHORT_SERIES -> { f = f.copy(withType = MINISERIES); votes(10); average(6.0) }
            DiscoverTime.COMPLETE -> f = f.copy(withStatus = ENDED)
            DiscoverTime.FEATURE -> f = f.copy(withRuntimeGte = 70)
            DiscoverTime.ANY, DiscoverTime.ANIME_SERIES, DiscoverTime.ANIME_FILM, DiscoverTime.DOC_SERIES -> Unit
        }
        if (family) {
            val (ratingCountry, rating) = discoverFamilyRating(side, country)
            f = f.copy(certificationCountry = ratingCountry, certificationLte = rating)
            votes(if (movie) 200 else 50)
            average(if (movie) 6.3 else 6.5)
            leaveOut(HORROR)
        }
        if (DiscoverTune.LIGHTER in tunes) leaveOut(if (movie) LIGHTER_MOVIE else LIGHTER_SERIES)
        if (DiscoverTune.DARKER in tunes) {
            if (f.withGenres == null) {
                val leftOut = f.withoutGenres.orEmpty().split(',')
                f = f.copy(withGenres = (if (movie) DARKER_MOVIE else DARKER_SERIES).split('|').filter { it !in leftOut }.joinToString("|").ifBlank { null })
            }
            if (start.withGenres != null || watch == DiscoverWatch.ANIME || watch == DiscoverWatch.DOCUMENTARY) leaveOut(NOT_DARK_GENRES)
        }
        if (DiscoverTune.NEWER in tunes) f = f.copy(releaseDateGte = today.minusYears(NEWER_YEARS).toString())
        if (DiscoverTune.OLDER in tunes) f = f.copy(releaseDateLte = today.minusYears(OLDER_YEARS).toString())
        if (DiscoverTune.BETTER_RATED in tunes) f = f.copy(voteAverageGte = maxOf(f.voteAverageGte ?: 0.0, 7.8))
        if (DiscoverTune.HIDDEN_GEMS in tunes) {
            f = f.copy(voteCountLte = if (movie) DISCOVER_GEM_MAX_VOTES else DISCOVER_GEM_MAX_VOTES_TV, voteAverageGte = maxOf(f.voteAverageGte ?: 0.0, 7.5))
            votes(if (movie) 100 else 30)
        }
        if (DiscoverTune.INTERNATIONAL in tunes && f.withOriginCountry == null) f = f.copy(withOriginCountry = INTERNATIONAL_COUNTRIES)
        if (DiscoverTune.FROM_COUNTRY in tunes && offersFromCountry && country.isNotBlank()) f = f.discoverFromCountry(country, movie)
        if (!movie) leaveOut(SERIES_PEOPLE_MEAN)
        return f
    }

    companion object {
        fun decode(id: String): DiscoverAnswers? {
            val parts = id.split('.')
            if (parts.size != 6 || parts[0] != ANSWERS_PREFIX) return null
            val watch = DiscoverWatch.entries.firstOrNull { it.code == parts[1] } ?: return null
            val mood = if (parts[2] == "x") null else DiscoverMood.entries.firstOrNull { it.code == parts[2] } ?: return null
            val time = DiscoverTime.entries.firstOrNull { it.code == parts[3] } ?: return null
            val tunes = parts[5].map { c -> DiscoverTune.entries.firstOrNull { it.code == c.toString() } ?: return null }.toSet()
            return DiscoverAnswers(watch, mood, time, parts[4] == "f", tunes)
        }
    }
}

/** TMDB cannot group "this and (that or that)", so a choice of genres narrows to its first one. */
internal fun discoverAllGenres(required: String, others: String?): String {
    val rest = others.orEmpty().split(',').filter { it.isNotBlank() }.map { it.substringBefore('|') }
    return (listOf(required) + rest).distinct().joinToString(",")
}

/** When answers leave too little, the thresholds give way before the answers do. */
internal fun TmdbCollectionFilters.discoverRelaxed(): TmdbCollectionFilters = copy(
    voteAverageGte = voteAverageGte?.let { minOf(it, 6.0) },
    voteCountGte = voteCountGte?.let { maxOf(10, it / 5) }
)
