package com.nuvio.tv.core.apps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** What fills Home's background while an app on the Apps row has the highlight. */
enum class AppsBackdropMode(val key: String) {
    /** A dim glow in the theme's colours (the default). */
    GLOW("glow"),
    /** The app's own artwork, blurred. */
    ARTWORK("artwork"),
    /** A picture of the user's own ([AppsRowBackdropStore.wallpaper]); the glow until one is chosen. */
    CUSTOM("custom"),
    /** Nothing: Home's plain background. */
    NONE("none")
}

/**
 * Settings for what fills the background of Home while an app on the Apps row has the highlight
 * ([AppsBackdropMode]). The custom picture is kept while another mode is chosen, so switching back finds it again.
 * Fork file; AppsRowBackdrop reads it and Settings → Launcher edits it.
 */
object AppsRowBackdropStore {
    private const val PREFS = "launcher_apps_row_backdrop"
    private const val KEY_MODE = "mode"
    private const val KEY_SHOW_ICON = "show_icon_background" // before modes: read once to carry the old choice over
    private const val KEY_WALLPAPER = "wallpaper_file"
    private const val WALLPAPER_MAX_PX = 1920

    private val _mode = MutableStateFlow(AppsBackdropMode.GLOW)
    val mode: StateFlow<AppsBackdropMode> = _mode.asStateFlow()

    /** Name of the wallpaper file in the app's files dir, or null for none. */
    private val _wallpaper = MutableStateFlow<String?>(null)
    val wallpaper: StateFlow<String?> = _wallpaper.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _wallpaper.value = prefs.getString(KEY_WALLPAPER, null)?.takeIf { File(context.applicationContext.filesDir, it).exists() }
            _mode.value = AppsBackdropMode.values().firstOrNull { it.key == prefs.getString(KEY_MODE, null) } ?: when {
                _wallpaper.value != null -> AppsBackdropMode.CUSTOM
                prefs.getBoolean(KEY_SHOW_ICON, false) -> AppsBackdropMode.ARTWORK
                else -> AppsBackdropMode.GLOW
            }
            loaded = true
        }
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { loaded = false; ensureLoaded(context) }

    fun setMode(context: Context, mode: AppsBackdropMode) {
        ensureLoaded(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.key).apply()
        _mode.value = mode
    }

    /** Copies the picked image (scaled down to at most 1920 px) in as the wallpaper. False if it could not be read. */
    suspend fun setWallpaper(context: Context, uri: Uri): Boolean {
        val app = context.applicationContext
        val name = "apps_row_wallpaper_${System.currentTimeMillis()}.jpg"
        if (!importPicture(app, uri, name)) return false
        clearWallpaperFile(app)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_WALLPAPER, name).putString(KEY_MODE, AppsBackdropMode.CUSTOM.key).apply()
        _wallpaper.value = name
        _mode.value = AppsBackdropMode.CUSTOM
        return true
    }

    /** Reads the picture at [uri], scales it to at most 1920 px and saves it as [fileName] in the app's files dir. */
    internal suspend fun importPicture(app: Context, uri: Uri, fileName: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = app.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching false
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= WALLPAPER_MAX_PX) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching false
            val longest = maxOf(decoded.width, decoded.height)
            val bitmap = if (longest > WALLPAPER_MAX_PX) {
                val scale = WALLPAPER_MAX_PX.toFloat() / longest
                Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
            } else decoded
            File(app.filesDir, fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            true
        }.getOrDefault(false)
    }

    private fun clearWallpaperFile(app: Context) {
        _wallpaper.value?.let { runCatching { File(app.filesDir, it).delete() } }
    }

    suspend fun loadWallpaper(context: Context, name: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(File(context.applicationContext.filesDir, name).path) }.getOrNull()
    }
}
