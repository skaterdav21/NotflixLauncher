package com.notflix.mobile.home

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal expect object NotflixCountryStorage {
    fun load(): String?
    fun save(code: String)
    fun clear()
}

/**
 * User-selectable country/region override for international Top 10 rows.
 * Empty string ("") means Automatic (OS region -> locale region -> US).
 */
internal object NotflixCountryPreference {
    const val AUTO = ""

    val SUPPORTED_COUNTRIES: List<String> = listOf(
        "ES", "MX", "AR", "CO", "CL", "PE", "EC", "UY", "VE", "CR", "DO",
        "US", "GB", "CA", "FR", "DE", "IT", "PT", "BR",
        "NL", "BE", "CH", "AT", "PL", "SE", "NO", "DK", "FI", "IE", "GR",
        "TR", "RO", "CZ", "HU", "UA", "RU",
        "JP", "KR", "IN", "PH", "AU", "NZ", "ZA", "SA", "AE", "EG",
    )

    private val _selectedCountry = MutableStateFlow(AUTO)
    val selectedCountry: StateFlow<String> = _selectedCountry.asStateFlow()
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val stored = NotflixCountryStorage.load()?.trim()?.uppercase().orEmpty()
        _selectedCountry.value = if (stored.length == 2) stored else AUTO
    }

    fun select(code: String) {
        val clean = code.trim().uppercase()
        val normalized = if (clean.length == 2) clean else AUTO
        loaded = true
        _selectedCountry.value = normalized
        if (normalized.isEmpty()) NotflixCountryStorage.clear() else NotflixCountryStorage.save(normalized)
    }

    fun resolveAutoCountry(deviceRegion: String): String =
        (systemCountryCode() ?: deviceRegion).trim().uppercase().takeIf { it.length == 2 } ?: "US"

    fun resolveCountryCode(deviceRegion: String, overrideCode: String = _selectedCountry.value): String {
        val clean = overrideCode.trim().uppercase()
        if (clean.length == 2) return clean
        return resolveAutoCountry(deviceRegion)
    }
}
