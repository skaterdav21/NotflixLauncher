package com.nuvio.tv.core.discover

import android.content.Context
import org.json.JSONObject

private const val AWARDS_FILE = "discover_awards.json"
private const val AWARD_LANGUAGE_SHARE = 0.15

/** A country's own film awards: the lists behind its tile, and where and in which languages it counts as local. */
data class DiscoverLocalAward(val sliceId: String, val lists: List<String>, val countries: Set<String>, val languages: Set<String>)

private val INDIAN = setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "gu")

val DISCOVER_LOCAL_AWARDS: List<DiscoverLocalAward> = listOf(
    DiscoverLocalAward("award_aacta", listOf("aacta_best_film"), setOf("AU"), emptySet()),
    DiscoverLocalAward("award_cesar", listOf("cesar_best_film"), setOf("FR", "BE"), setOf("fr")),
    DiscoverLocalAward("award_goya", listOf("goya_best_film"), setOf("ES"), setOf("es")),
    DiscoverLocalAward("award_david", listOf("david_best_film"), setOf("IT"), setOf("it")),
    DiscoverLocalAward("award_german", listOf("german_best_film"), setOf("DE", "AT", "CH"), setOf("de")),
    DiscoverLocalAward("award_japan_academy", listOf("japan_academy_picture"), setOf("JP"), setOf("ja")),
    DiscoverLocalAward("award_korea", listOf("blue_dragon_best_film", "baeksang_best_film"), setOf("KR"), setOf("ko")),
    DiscoverLocalAward("award_golden_horse", listOf("golden_horse_best_film"), setOf("TW", "HK"), setOf("zh", "cn")),
    DiscoverLocalAward("award_india", listOf("filmfare_best_film", "national_award_india_feature"), setOf("IN"), INDIAN),
    DiscoverLocalAward("award_ariel", listOf("ariel_best_picture"), setOf("MX"), emptySet()),
    DiscoverLocalAward("award_guldbagge", listOf("guldbagge_best_film"), setOf("SE"), setOf("sv")),
    DiscoverLocalAward("award_denmark", listOf("bodil_best_danish", "robert_best_danish"), setOf("DK"), setOf("da")),
    DiscoverLocalAward("award_amanda", listOf("amanda_best_film"), setOf("NO"), setOf("no", "nb")),
    DiscoverLocalAward("award_jussi", listOf("jussi_best_film"), setOf("FI"), setOf("fi")),
    DiscoverLocalAward("award_canada", listOf("canadian_screen_best_film"), setOf("CA"), emptySet()),
    DiscoverLocalAward("award_hong_kong", listOf("hk_film_award_best_film"), setOf("HK", "MO"), setOf("cn")),
    DiscoverLocalAward("award_golden_rooster", listOf("golden_rooster_best_film"), setOf("CN"), setOf("zh")),
    DiscoverLocalAward("award_silver_condor", listOf("silver_condor_best_film"), setOf("AR"), emptySet()),
    DiscoverLocalAward("award_grande_otelo", listOf("grande_otelo_best_film"), setOf("BR"), setOf("pt"))
)

/**
 * The local awards that matter to this viewer: the box's own country's, and those of any non-English language that
 * carries a real share of what the profile watches.
 */
fun discoverRelevantAwards(region: String, languageShares: Map<String, Double>): List<DiscoverLocalAward> {
    val code = region.uppercase()
    val languages = languageShares.filter { (language, share) -> language != "en" && share >= AWARD_LANGUAGE_SHARE }.keys
    return DISCOVER_LOCAL_AWARDS.filter { award -> code in award.countries || award.languages.any { it in languages } }
}

/** Every title on those awards' lists, winners and nominees, as pick keys. */
fun discoverAwardKeys(awards: List<DiscoverLocalAward>, lists: Map<String, DiscoverAwardLists>): Set<String> =
    awards.flatMap { it.lists }.mapNotNull { lists[it] }.flatMapTo(HashSet()) { list ->
        (list.wonMovies + list.nominatedMovies).map { "movie:$it" } + (list.wonSeries + list.nominatedSeries).map { "tv:$it" }
    }

/** Winners first, newest first, one list after another in turn; a title shared by two lists comes once. */
fun discoverAwardWinners(awards: List<DiscoverLocalAward>, lists: Map<String, DiscoverAwardLists>): List<Pair<Int, Boolean>> =
    interleavedOnce(awards.flatMap { it.lists }.mapNotNull { lists[it] }.map { list ->
        list.wonMovies.map { it to false } + list.wonSeries.map { it to true }
    }) { it }

/** Local award tiles lead the Acclaim page where the box is in their country; everything else keeps its place. */
fun discoverAcclaimOrder(slices: List<DiscoverSlice>, region: String): List<DiscoverSlice> {
    val own = DISCOVER_LOCAL_AWARDS.filter { region.uppercase() in it.countries }.map { it.sliceId }.toSet()
    return slices.filter { it.id in own } + slices.filter { it.id !in own }
}

object DiscoverAwardFile {
    @Volatile private var loaded: Map<String, DiscoverAwardLists>? = null

    fun parse(text: String): Map<String, DiscoverAwardLists> {
        val awards = JSONObject(text).getJSONObject("awards")
        fun ints(side: JSONObject?, name: String): List<Int> {
            val list = side?.optJSONArray(name) ?: return emptyList()
            return List(list.length()) { list.getInt(it) }
        }
        return awards.keys().asSequence().associateWith { key ->
            val award = awards.getJSONObject(key)
            val won = award.optJSONObject("won")
            val nominated = award.optJSONObject("nominated")
            DiscoverAwardLists(ints(won, "movie"), ints(won, "tv"), ints(nominated, "movie"), ints(nominated, "tv"))
        }
    }

    fun of(context: Context): Map<String, DiscoverAwardLists> = loaded ?: synchronized(this) {
        loaded ?: runCatching { parse(context.assets.open(AWARDS_FILE).bufferedReader().use { it.readText() }) }
            .getOrDefault(emptyMap()).also { loaded = it }
    }
}
