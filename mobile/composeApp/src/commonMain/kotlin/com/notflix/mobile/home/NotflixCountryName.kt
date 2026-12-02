package com.notflix.mobile.home

/** Returns the localized display name for an ISO-3166 alpha-2 country code (e.g. "ES" -> "España" / "Spain"). */
expect fun localizedCountryName(countryCode: String, localeTag: String): String

/** The phone's own region (system settings), which the in-app language choice ("es" alone) does not carry. */
expect fun systemCountryCode(): String?
