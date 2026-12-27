package com.nuvio.tv.livetv.ondemand

import kotlin.math.abs

/**
 * The one way On Demand compares titles, used both ways: a provider's title looked up in your
 * addons, and a title opened in Nuvio looked up in your provider's catalog. Accents, "&" / "and",
 * audio languages in brackets and season endings make no difference; the parts around a dash and
 * the name without its brackets count too, but only as a weaker match (see [WantedTitle.fit]).
 */
object VodTitleKeys {
    /** [core]: the whole name. [alts]: at most two parts of it ("Game of Thrones - Juego de Tronos"). */
    data class Keys(val core: String, val alts: List<String>)

    /** The keys of a provider's title (as stored with it). */
    fun of(name: String, kind: VodKind, year: Int?): Keys {
        val released = year ?: yearInName(name, kind)
        val clean = clean(name, kind)
        val core = key(clean, kind, released)
        val bare = clean.replace(BRACKETS, " ").replace(SPACES, " ").trim()
        val parts = parts(bare)
        val alts = (if (parts.size > 1) listOf(parts.first(), parts.last()) else VodArabicTitles.scripts(bare).ifEmpty { listOf(bare) })
            .map { key(it, kind, released) }
            .filter { it.length >= 2 && it != core }
            .distinct()
        return Keys(core, alts)
    }

    fun of(item: VodItem): Keys = of(item.name, item.kind, item.year)

    /** The key of a title you're looking for ([year]: its release year, when known). */
    fun wanted(title: String, kind: VodKind, year: Int?): String =
        key(clean(title, kind), kind, year)

    /** The release year a provider put in the name, if any. */
    fun yearInName(name: String, kind: VodKind): Int? =
        OnDemandDatabase.releaseYearInName(VodArabicTitles.words(VodArabicTitles.letters(name), kind))

    private fun clean(name: String, kind: VodKind): String =
        withoutLanguage(VodArabicTitles.words(OnDemandDatabase.displayTitle(VodArabicTitles.letters(name)), kind))

    /** A cleaned provider title without its audio language and season: "Dark (Castellano) S02" is "Dark". */
    fun plainName(clean: String, kind: VodKind): String =
        withoutLanguage(VodArabicTitles.words(VodArabicTitles.letters(clean), kind)).let { if (kind == VodKind.SERIES) cut(it, SEASON) else it }

    /** The parts of a title around " - ", " / " or " | ". */
    fun parts(clean: String): List<String> = clean.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    /** The season a series is listed for ("Loki S02"), or null for a whole show or several seasons. */
    fun namedSeason(name: String): Int? {
        val clean = clean(name, VodKind.SERIES)
        // "Loki S02 2023": the season comes before the year.
        val m = SEASON.find(clean) ?: SEASON.find(cut(clean, YEAR_END)) ?: return null
        return if (m.groupValues[2].isEmpty()) m.groupValues[1].toIntOrNull() else null
    }

    /**
     * The provider's episode for [season] / [episode]. If it lists the show as a single season
     * (common for daily shows), the episode number alone, unless the title is for another season.
     */
    fun episodeOf(item: VodItem, episodes: List<VodEpisode>, season: Int, episode: Int): VodEpisode? {
        if (!hasSeason(item, season)) return null
        return episodes.firstOrNull { it.season == season && it.episode == episode }
            ?: episodes.takeIf { list -> list.map { it.season }.distinct().size == 1 }?.firstOrNull { it.episode == episode }
    }

    /** False when [item] is one season of a show, and not [season]. */
    fun hasSeason(item: VodItem, season: Int?): Boolean =
        season == null || item.kind != VodKind.SERIES || namedSeason(item.name).let { it == null || it == season }

    private fun key(clean: String, kind: VodKind, year: Int?): String {
        var t = clean.trim()
        repeat(3) {
            if (kind == VodKind.SERIES) t = cut(t, SEASON)
            // "Big Brother UK": only in capitals after a normal name ("This Is Us" is a name).
            if (t.any { it.isLowerCase() }) t = cut(t, COUNTRY)
            // A year at the end is the release year only when it matches it ("Blade Runner 2049").
            val named = YEAR_END.find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (year != null && named != null && abs(named - year) <= 1) t = cut(t, YEAR_END)
        }
        return VodTitleMatch.fold(OnDemandDatabase.normalizeWords(t.replace("&", " and ")).joinToString(""))
    }

    /** [s] without [tail], unless nothing would be left. */
    private fun cut(s: String, tail: Regex): String = s.replace(tail, "").trim().takeIf { r -> r.any { it.isLetterOrDigit() } } ?: s

    private fun withoutLanguage(clean: String): String {
        val t = clean.replace(BRACKETS) { m ->
            val words = m.value.lowercase().split(NON_LETTERS).filter { it.isNotEmpty() }
            if (words.isNotEmpty() && words.all { VodTitleMatch.fold(it) in AUDIO_WORDS }) " " else m.value
        }.replace(SPACES, " ").trim()
        return t.ifBlank { clean }
    }

    private val BRACKETS = Regex("""[\[{(][^\[\]{}()]*[\])}]""")
    private val SPACES = Regex("""\s{2,}""")
    private val NON_LETTERS = Regex("""[^\p{L}]+""")
    private val SEPARATOR = Regex("""\s+[-–—|/:]\s+|\s*\|\s*""")
    private val COUNTRY = Regex("""\s+(?:UK|USA?|AUS?|CA|NZ|IE|GB|DE|FR|ES|IT|NL)$""")
    private val YEAR_END = Regex("""[\s\-|:,.]+((?:19|20)\d{2})\s*$""")

    /** "S02", "Season 1", "Temporada 3", "(Season 2)", and several at once: "S01-S08". */
    private val SEASON = Regex(
        """(?i)[\s\-–—:._]+[\[(]?(?:(?:seasons?|saisons?|temporadas?|staffeln?)\s*|s)(\d{1,2})""" +
            """(\s*[-–&+]\s*(?:seasons?\s*|s)?\d{1,2})?(?:\s*(?:e|ep|episode|x)\s*\d{1,4})?[\])]?\s*$"""
    )

    /** Words that only say which audio, subtitles or cut a copy has (without accents). */
    private val AUDIO_WORDS = setOf(
        "latino", "latinoamericano", "lat", "castellano", "cast", "espanol", "spanish", "esp", "english", "eng", "ingles",
        "french", "francais", "vf", "vff", "vo", "vose", "vost", "vostfr", "german", "deutsch", "italian", "italiano",
        "portuguese", "portugues", "dutch", "polish", "polski", "lektor", "napisy", "turkish", "turkce", "arabic",
        "russian", "greek", "hindi", "tamil", "telugu", "dual", "audio", "multi", "sub", "subs", "subtitles", "subtitled",
        "subtitulado", "subtitulada", "legendado", "dub", "dubbed", "doblado", "doblada", "dublado",
        "extended", "uncut", "unrated", "remastered"
    ) + VodArabicTitles.AUDIO_WORDS
}

/** A title to find in the provider's catalog. [names]: its name, and its other names once they were asked for. */
internal data class WantedTitle(val kind: VodKind, val tmdbId: String?, val names: List<String>, val year: Int?) {
    val norms: Set<String> = names.map { OnDemandDatabase.normalize(it) }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
    val keys: Set<String> = names.map { VodTitleKeys.wanted(it, kind, year) }.filterTo(LinkedHashSet()) { it.isNotEmpty() }

    enum class Fit { NONE, PART, WHOLE }

    /**
     * Whether [item] is this title. The whole name (or the TMDB id) is enough unless the years
     * differ, or a year is missing and both have different TMDB ids. A part of the name alone
     * ("Mission: Impossible - Fallout") also needs the same year, or its other part to be
     * another of this title's names.
     */
    fun fit(item: VodItem): Fit {
        val theirs = item.tmdbId?.takeIf { it.isNotBlank() }
        if (tmdbId != null && theirs == tmdbId) return Fit.WHOLE
        val whole = VodTitleKeys.of(item)
        val isWhole = whole.core in keys || OnDemandDatabase.normalize(item.name) in norms
        if (!isWhole && whole.alts.none { it in keys }) return Fit.NONE
        // A number that belongs to the name ("Wonder Woman 1984") isn't the release year.
        val released = (item.year ?: VodTitleKeys.yearInName(item.name, item.kind))
            ?.takeUnless { y -> y != year && names.any { y.toString() in it } }
            // A later season listed on its own has that season's year, not the show's.
            ?.takeUnless { y -> year != null && y > year && kind == VodKind.SERIES && (VodTitleKeys.namedSeason(item.name) ?: 1) > 1 }
        val sameYear = if (year != null && released != null) abs(year - released) <= 1 else null
        if (sameYear == false) return Fit.NONE
        if (sameYear == null && tmdbId != null && theirs != null) return Fit.NONE
        if (isWhole) return Fit.WHOLE
        val bothNamed = keys.any { a -> whole.core.startsWith(a) && whole.core.removePrefix(a) in keys }
        return if (sameYear == true || bothNamed) Fit.PART else Fit.NONE
    }
}
