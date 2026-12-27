package com.nuvio.tv.core.discover

/** A language choice in Leave out languages. Indian languages and Chinese cover several original languages. */
data class DiscoverLanguageChoice(val id: String, val codes: Set<String>)

const val DISCOVER_LANGUAGE_INDIAN = "indian"

val DISCOVER_LEAVE_OUT_LANGUAGES: List<DiscoverLanguageChoice> = listOf(
    DiscoverLanguageChoice(DISCOVER_LANGUAGE_INDIAN, setOf("hi", "ta", "te", "ml", "kn", "bn", "mr", "pa", "gu", "ur")),
    DiscoverLanguageChoice("ko", setOf("ko")),
    DiscoverLanguageChoice("zh", setOf("zh", "cn")),
    DiscoverLanguageChoice("ja", setOf("ja")),
    DiscoverLanguageChoice("th", setOf("th")),
    DiscoverLanguageChoice("tl", setOf("tl")),
    DiscoverLanguageChoice("id", setOf("id")),
    DiscoverLanguageChoice("tr", setOf("tr")),
    DiscoverLanguageChoice("ar", setOf("ar")),
    DiscoverLanguageChoice("ru", setOf("ru")),
    DiscoverLanguageChoice("es", setOf("es")),
    DiscoverLanguageChoice("pt", setOf("pt")),
    DiscoverLanguageChoice("fr", setOf("fr")),
    DiscoverLanguageChoice("it", setOf("it")),
    DiscoverLanguageChoice("de", setOf("de"))
)

fun discoverLeaveOutLanguageCodes(chosen: Set<String>): Set<String> =
    DISCOVER_LEAVE_OUT_LANGUAGES.filter { it.id in chosen }.flatMapTo(HashSet()) { it.codes }
