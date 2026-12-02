package com.notflix.mobile.home

import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.currentLocale

actual fun localizedCountryName(countryCode: String, localeTag: String): String {
    val clean = countryCode.trim().uppercase()
    if (clean.length != 2) return clean.ifBlank { "US" }
    val locale = localeTag.takeIf { it.isNotBlank() }?.let { NSLocale(localeIdentifier = it) } ?: NSLocale.currentLocale
    return locale.displayNameForKey(NSLocaleCountryCode, value = clean)?.takeIf { it.isNotBlank() } ?: clean
}

actual fun systemCountryCode(): String? =
    (NSLocale.currentLocale.objectForKey(NSLocaleCountryCode) as? String)?.takeIf { it.length == 2 }
