package com.nuvio.tv.core.discover

import java.util.Locale

/** The box's own region from Android's system settings, never Nuvio's chosen language; two letters or nothing. */
internal fun discoverBoxRegion(system: Locale?): String? =
    system?.country?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }

internal fun discoverBoxRegion(): String? =
    discoverBoxRegion(runCatching { android.content.res.Resources.getSystem().configuration.locales[0] }.getOrNull())

/** Where the viewer lives: the box's region, or the app language's country when the box has none. */
internal fun discoverRegion(box: String?, app: Locale): String = box ?: app.country

internal fun discoverRegion(): String = discoverRegion(discoverBoxRegion(), Locale.getDefault())

/** A region's name in the app's language. */
internal fun discoverRegionName(country: String, app: Locale): String =
    Locale("", country).getDisplayCountry(app).ifBlank { country }

/** A title's rating in the viewer's country, else the US one. */
internal fun discoverCertification(country: String, ratingIn: (String) -> String?): String? =
    ratingIn(country.uppercase(Locale.ROOT)) ?: ratingIn("US")

/** The countries the country page can show: the ones TMDB has streaming listings for. */
private val DISCOVER_COUNTRIES = (
    "AE AR AT AU BE BG BR CA CH CL CO CR CZ DE DK EC EE EG ES FI FR GB GR GT HK HR HU ID IE IL IN IS IT JP KE KR LT LV " +
        "MX MY NG NL NO NZ PE PH PK PL PT RO RS SA SE SG SI SK TH TR TW UA US UY VE VN ZA"
    ).split(" ")

/** The countries to choose from by name in the app's language, with the box's own first. */
internal fun discoverCountryChoices(box: String?, app: Locale): List<String> {
    val byName = compareBy<String, String>(java.text.Collator.getInstance(app)) { discoverRegionName(it, app) }
    return listOfNotNull(box) + (DISCOVER_COUNTRIES - setOfNotNull(box)).sortedWith(byName)
}
