package com.nuvio.tv.core.apps

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Launcher: a background picture of its own for one app ("Change background" in the app's long-press menu). While that app
 * has the highlight on the Home Apps row, this picture fills Home instead of the Apps row wallpaper or the app's artwork.
 * Fork file; AppsRowBackdrop reads it and AppBackgroundDialog edits it.
 */
object AppBackgroundStore {
    private const val PREFS = "launcher_app_backgrounds"

    /** Package name -> name of the picture file in the app's files dir. */
    private val _files = MutableStateFlow<Map<String, String>>(emptyMap())
    val files: StateFlow<Map<String, String>> = _files.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val app = context.applicationContext
            _files.value = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
                .mapNotNull { (pkg, name) -> (name as? String)?.takeIf { File(app.filesDir, it).exists() }?.let { pkg to it } }
                .toMap()
            loaded = true
        }
    }

    /** Uses the picture at [uri] as [packageName]'s background. False if it could not be read. */
    suspend fun set(context: Context, packageName: String, uri: Uri): Boolean {
        ensureLoaded(context)
        val app = context.applicationContext
        val name = "app_background_${packageName}_${System.currentTimeMillis()}.jpg"
        if (!AppsRowBackdropStore.importPicture(app, uri, name)) return false
        _files.value[packageName]?.let { runCatching { File(app.filesDir, it).delete() } }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(packageName, name).apply()
        _files.value = _files.value + (packageName to name)
        return true
    }

    /** Back to the Apps row wallpaper or the app's artwork. */
    fun clear(context: Context, packageName: String) {
        ensureLoaded(context)
        val app = context.applicationContext
        _files.value[packageName]?.let { runCatching { File(app.filesDir, it).delete() } }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(packageName).apply()
        _files.value = _files.value - packageName
    }
}
