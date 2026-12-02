package com.notflix.mobile.appearance

import android.content.Context
import android.content.SharedPreferences

internal actual object NotflixAppearanceStorage {
    private const val PREFERENCES = "notflix_appearance"
    private const val KEY = "appearance"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }

    actual fun clear() { preferences?.edit()?.remove(KEY)?.apply() }

    actual fun load(): String? = preferences?.getString(KEY, null)

    actual fun save(value: String) {
        preferences?.edit()?.putString(KEY, value)?.apply()
    }
}

/** Called once from the Android entry point, next to Nuvio's own storages. */
object NotflixAndroid {
    fun initialize(context: Context) {
        NotflixAppearanceStorage.initialize(context.applicationContext)
        com.notflix.mobile.home.NotflixCountryStorage.initialize(context.applicationContext)
        com.notflix.mobile.streams.NotflixProfileStorage.initialize(context.applicationContext)
        NotflixAppearanceRepository.ensureLoaded()
        NotflixAccent.reload()
        com.notflix.mobile.home.NotflixCountryPreference.ensureLoaded()
        com.notflix.mobile.shell.NotflixShareContext.context = context.applicationContext
    }
}
