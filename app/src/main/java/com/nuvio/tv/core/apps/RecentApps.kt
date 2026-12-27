package com.nuvio.tv.core.apps

import android.content.Context
import com.nuvio.tv.core.profile.ActiveProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The apps used last, newest first, for each profile on its own: the ones opened from Nuvio, and with Nuvio's
 * accessibility service on also the ones opened any other way. Stays on this TV.
 */
object RecentApps {
    private const val PREFS = "launcher_recent_apps"
    private const val KEY = "packages"
    /** More than are shown: a keyboard or a system window can be in here too, and is only left out when showing them. */
    private const val KEPT = 30

    private val _packages = MutableStateFlow<List<String>>(emptyList())
    private var loadedFor = -1

    @Synchronized
    fun packages(context: Context): StateFlow<List<String>> {
        load(context)
        return _packages.asStateFlow()
    }

    /** [packageName] was opened or came to the front. */
    @Synchronized
    fun note(context: Context, packageName: String) {
        load(context)
        val now = _packages.value
        if (now.firstOrNull() == packageName || packageName == context.packageName) return
        _packages.value = withNewest(now, packageName)
        prefs(context).edit().putString(KEY, AppOrder.encode(_packages.value)).apply()
    }

    /** A deleted profile's apps: its id is given to the next new profile. */
    @Synchronized
    fun forget(context: Context, profileId: Int) {
        prefs(context, profileId).edit().clear().apply()
        if (loadedFor == profileId) loadedFor = -1
    }

    internal fun withNewest(packages: List<String>, newest: String): List<String> =
        (listOf(newest) + (packages - newest)).take(KEPT)

    private fun load(context: Context) {
        val profile = ActiveProfile.id
        if (loadedFor == profile) return
        loadedFor = profile
        _packages.value = AppOrder.decode(prefs(context).getString(KEY, null))
    }

    private fun prefs(context: Context, profileId: Int = ActiveProfile.id) =
        context.applicationContext.getSharedPreferences(ActiveProfile.prefsName(PREFS, profileId), Context.MODE_PRIVATE)
}
