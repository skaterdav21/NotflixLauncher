package com.nuvio.tv.core.apps

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app tiles on the Home Apps row and the Apps page are landscape (16:9) or portrait (as tall as a
 * portrait poster). Its own setting (Settings › Launcher), not the posters' landscape mode. Kept in the same
 * file as the tile shape, so Settings Sync carries it with the rest.
 */
enum class AppsRowOrientation(val key: String) {
    LANDSCAPE("landscape"),
    PORTRAIT("portrait");

    val landscape: Boolean get() = this == LANDSCAPE

    companion object {
        private const val PREFS = "launcher_app_tile_shape"
        private const val KEY = "row_orientation"
        private val _value = MutableStateFlow(LANDSCAPE)
        val value: StateFlow<AppsRowOrientation> = _value.asStateFlow()
        @Volatile private var loaded = false

        fun ensureLoaded(context: Context) {
            if (loaded) return
            val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            _value.value = values().firstOrNull { it.key == saved } ?: LANDSCAPE
            loaded = true
        }

        /** Settings Sync wrote this from another TV: read it again. */
        fun reload(context: Context) { loaded = false; ensureLoaded(context) }

        fun set(context: Context, v: AppsRowOrientation) {
            ensureLoaded(context)
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, v.key).apply()
            _value.value = v
        }
    }
}

/** True when the Home Apps row's tiles are landscape. */
@Composable
fun rememberAppsRowLandscape(): Boolean {
    val context = LocalContext.current
    remember(context) { AppsRowOrientation.ensureLoaded(context) }
    return AppsRowOrientation.value.collectAsState().value.landscape
}
