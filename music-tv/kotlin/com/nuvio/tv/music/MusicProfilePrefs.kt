package com.nuvio.tv.music

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.youtube.YouTubeAccountScopes

/**
 * A small settings file kept per profile, usable while Music is closed (Home's radio and pinned rows). Keys are saved
 * as "<profile>.<key>", as [MusicHomeRows] does, so Settings Sync can carry them. [read] runs whenever another
 * profile's settings are loaded.
 */
internal class MusicProfilePrefs(private val file: String, private val read: (MusicProfilePrefs) -> Unit) {
    private var prefs: SharedPreferences? = null
    private var profile = -1

    /** Loads the settings of the profile in use, when they aren't already. */
    @Synchronized
    fun init(context: Context, id: Int = YouTubeAccountScopes.activeProfile) {
        val store = prefs ?: context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE).also { prefs = it }
        if (id == profile || store == null) return
        profile = id
        read(this)
    }

    /** Settings Sync changed the file: read it again. */
    @Synchronized
    fun reload() { if (profile >= 0) read(this) }

    /** The profile was removed; its number can be given to a new one. */
    @Synchronized
    fun removeProfile(context: Context, id: Int) {
        val store = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)
        val edit = store.edit()
        store.all.keys.filter { it.startsWith("$id.") }.forEach(edit::remove)
        edit.commit()
        if (id == profile) reload()
    }

    fun string(key: String): String? = prefs?.getString("$profile.$key", null)
    fun boolean(key: String): Boolean = prefs?.getBoolean("$profile.$key", false) ?: false
    fun put(key: String, value: String?) { prefs?.edit()?.putString("$profile.$key", value)?.apply() }
    fun put(key: String, value: Boolean) { prefs?.edit()?.putBoolean("$profile.$key", value)?.apply() }
}
