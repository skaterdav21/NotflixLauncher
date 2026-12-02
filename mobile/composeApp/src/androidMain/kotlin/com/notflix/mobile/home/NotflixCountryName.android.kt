package com.notflix.mobile.home

import java.util.Locale

actual fun localizedCountryName(countryCode: String, localeTag: String): String {
    val clean = countryCode.trim().uppercase()
    if (clean.length != 2) return clean.ifBlank { "US" }
    val displayLocale = runCatching { Locale.forLanguageTag(localeTag) }.getOrDefault(Locale.getDefault())
    return Locale("", clean).getDisplayCountry(displayLocale).ifBlank { clean }
}

actual fun systemCountryCode(): String? {
    val locales = android.content.res.Resources.getSystem().configuration.locales
    return (0 until locales.size()).map { locales[it].country }.firstOrNull { it.length == 2 }
}
