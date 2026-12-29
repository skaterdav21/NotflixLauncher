package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey

/** The parts of the player's pause screen that can be turned off one by one. All are on by default. */
enum class PauseScreenPart(storedName: String) {
    DIM("pause_screen_dim"),
    CAST("pause_screen_cast"),
    RATINGS("pause_screen_ratings"),
    REVIEWS("pause_screen_reviews");

    internal val key = booleanPreferencesKey(storedName)

    companion object {
        internal fun enabledIn(prefs: Preferences): Set<PauseScreenPart> =
            entries.filterTo(mutableSetOf()) { prefs[it.key] ?: true }
    }
}
