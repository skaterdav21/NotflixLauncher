package com.notflix.mobile.home

import android.content.Context
import android.content.SharedPreferences

internal actual object NotflixCountryStorage {
    private const val PREFERENCES = "notflix_country"
    private const val KEY = "top10_country_override"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(KEY, null)

    actual fun save(code: String) {
        preferences?.edit()?.putString(KEY, code)?.apply()
    }

    actual fun clear() {
        preferences?.edit()?.remove(KEY)?.apply()
    }
}
