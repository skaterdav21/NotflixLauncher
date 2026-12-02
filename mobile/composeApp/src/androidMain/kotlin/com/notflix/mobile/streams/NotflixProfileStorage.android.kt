package com.notflix.mobile.streams

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One preferences file per profile; the keys inside are the ones of Notflix TV. */
internal actual object NotflixProfileStorage {
    private var context: Context? = null

    fun initialize(context: Context) {
        this.context = context
    }

    /** For the Notflix Android helpers that need the app (install times). */
    val appContext: Context? get() = context

    private fun prefs(profileId: Int): SharedPreferences? =
        context?.getSharedPreferences("notflix_profile_$profileId", Context.MODE_PRIVATE)

    actual fun load(profileId: Int, key: String): String? = prefs(profileId)?.getString(key, null)

    actual fun save(profileId: Int, key: String, value: String) {
        prefs(profileId)?.edit()?.putString(key, value)?.apply()
    }

    actual suspend fun saveDurably(profileId: Int, key: String, value: String): Boolean =
        withContext(Dispatchers.IO) {
            prefs(profileId)?.edit()?.putString(key, value)?.commit() == true
        }

    // A value stored with another type reads as absent (getX would throw): the caller's default applies.
    private inline fun <T> read(profileId: Int, key: String, get: SharedPreferences.() -> T): T? =
        prefs(profileId)?.takeIf { it.contains(key) }?.let { runCatching { it.get() }.getOrNull() }

    actual fun loadBoolean(profileId: Int, key: String): Boolean? = read(profileId, key) { getBoolean(key, false) }

    actual fun saveBoolean(profileId: Int, key: String, value: Boolean) {
        prefs(profileId)?.edit()?.putBoolean(key, value)?.apply()
    }

    actual fun loadInt(profileId: Int, key: String): Int? = read(profileId, key) { getInt(key, 0) }

    actual fun saveInt(profileId: Int, key: String, value: Int) {
        prefs(profileId)?.edit()?.putInt(key, value)?.apply()
    }

    actual fun loadStringSet(profileId: Int, key: String): Set<String>? =
        read(profileId, key) { getStringSet(key, null)?.toSet() }

    actual fun saveStringSet(profileId: Int, key: String, value: Set<String>) {
        prefs(profileId)?.edit()?.putStringSet(key, value)?.apply()
    }

    actual fun remove(profileId: Int, key: String) {
        prefs(profileId)?.edit()?.remove(key)?.apply()
    }
}
