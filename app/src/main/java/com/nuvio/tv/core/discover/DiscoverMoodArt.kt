package com.nuvio.tv.core.discover

private fun art(imdbId: String) = "https://images.metahub.space/background/medium/$imdbId/img"

private val SERIES_ART = mapOf(
    DiscoverMood.FEEL_GOOD to "tt10986410",
    DiscoverMood.LAUGH to "tt0386676",
    DiscoverMood.ACTION to "tt9288030",
    DiscoverMood.EDGE to "tt0903747",
    DiscoverMood.MIND to "tt11280740",
    DiscoverMood.DARK to "tt2356777",
    DiscoverMood.SCARY to "tt6763664",
    DiscoverMood.ROMANTIC to "tt8740790",
    DiscoverMood.EPIC to "tt0944947",
    DiscoverMood.TEARS to "tt5555260",
    DiscoverMood.SLOW to "tt0804503",
    DiscoverMood.WEIRD to "tt0098936"
)

private val FAMILY_SERIES_ART = mapOf(
    DiscoverMood.FEEL_GOOD to "tt7678620",
    DiscoverMood.LAUGH to "tt0206512",
    DiscoverMood.ACTION to "tt0417299",
    DiscoverMood.EDGE to "tt0063950",
    DiscoverMood.MIND to "tt1865718",
    DiscoverMood.DARK to "tt4834206",
    DiscoverMood.MAGICAL to "tt6385540",
    DiscoverMood.ROMANTIC to "tt5421602",
    DiscoverMood.EPIC to "tt8050756",
    DiscoverMood.TEARS to "tt0094582",
    DiscoverMood.SLOW to "tt1094229",
    DiscoverMood.WEIRD to "tt1305826"
)

/** The picture on a mood's tile: a well-known title of the kind being asked for, gentler on Family night. */
fun discoverMoodArt(mood: DiscoverMood, watch: DiscoverWatch, family: Boolean): String = art(
    (if (watch == DiscoverWatch.SERIES) (if (family) FAMILY_SERIES_ART else SERIES_ART)[mood] else null) ?: when (mood) {
        DiscoverMood.FEEL_GOOD -> if (watch == DiscoverWatch.ANIME) "tt0097814" else "tt4468740"
        DiscoverMood.LAUGH -> when {
            watch == DiscoverWatch.ANIME -> "tt4508902"
            family -> "tt0114709"
            else -> "tt0829482"
        }
        DiscoverMood.ACTION -> if (family) "tt0317705" else "tt1392190"
        DiscoverMood.EDGE -> if (family) "tt0107290" else "tt1392214"
        DiscoverMood.MIND -> if (family) "tt2096673" else "tt1375666"
        DiscoverMood.DARK -> if (family) "tt1201607" else "tt0114369"
        DiscoverMood.SCARY -> "tt7784604"
        DiscoverMood.ROMANTIC -> when {
            watch == DiscoverWatch.ANIME -> "tt5311514"
            family -> "tt1049413"
            else -> "tt0338013"
        }
        DiscoverMood.EPIC -> "tt0167260"
        DiscoverMood.TEARS -> if (family) "tt2380307" else "tt0120689"
        DiscoverMood.SLOW -> if (family) "tt0096283" else "tt0477348"
        DiscoverMood.WEIRD -> if (family) "tt0367594" else "tt2278388"
        DiscoverMood.SHOUNEN -> "tt9335498"
        DiscoverMood.ISEKAI -> "tt2250192"
        DiscoverMood.SLICE_OF_LIFE -> "tt0096283"
        DiscoverMood.MECHA -> "tt0112159"
        DiscoverMood.PSYCHOLOGICAL -> "tt0877057"
        DiscoverMood.MAGICAL_GIRL -> "tt1773185"
        DiscoverMood.SPORT_ANIME -> "tt3398540"
        DiscoverMood.DARK_FANTASY -> "tt2560140"
        DiscoverMood.SAMURAI -> "tt0423731"
        DiscoverMood.TRUE_CRIME -> "tt5189670"
        DiscoverMood.NATURE -> "tt0795176"
        DiscoverMood.HISTORY -> "tt0098769"
        DiscoverMood.SPACE -> "tt2395695"
        DiscoverMood.FOOD -> "tt4295140"
        DiscoverMood.MUSIC -> "tt2870648"
        DiscoverMood.SPORT -> "tt8420184"
        DiscoverMood.WAR -> "tt7905466"
        DiscoverMood.SCIENCE -> "tt0383126"
        DiscoverMood.TRAVEL -> "tt2845786"
        DiscoverMood.ART -> "tt1587707"
        DiscoverMood.POLITICS -> "tt5895028"
        DiscoverMood.MAGICAL -> "tt0241527"
    }
)
