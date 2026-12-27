package com.nuvio.tv.music

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import java.io.File

/**
 * Before the Music taken from NuvioPlusIPTV 1.2.0, one Music (likes, playlists, history, queue, sources, downloads) was
 * shared by every Nuvio profile. Each profile has its own now, so the first time a profile opens Music it starts from
 * a copy of that shared one. The old files stay, for the profiles that haven't opened Music yet.
 */
@OptIn(UnstableApi::class)
internal object MusicImport {
    private const val TAG = "MusicImport"
    private const val DONE = "nuvio_music_import"
    private const val DOWNLOADS_DONE = "downloads"

    /** The old plain files, by where they go: files Music now encrypts, and files it keeps plain. */
    private val NOW_SECURE = listOf(
        "nuvio_music_library", "nuvio_music_queue", "nuvio_music_webdav", "nuvio_music_navidrome", "nuvio_music_drive",
        "nuvio_music_emby"
    )
    private val STILL_PLAIN = listOf(
        "nuvio_music_settings", "nuvio_music_listening", "nuvio_music_mood_covers"
    )
    /** Encrypted before and after; read with the key this device already has. */
    private val ALREADY_SECURE = listOf("nuvio_music_lastfm_secure", "nuvio_music_addons_secure", "music_spotify_web_secure")

    /** Blocking; runs before the profile's Music opens. */
    fun run(app: Context, runtime: MusicRuntime) {
        val done = app.getSharedPreferences(DONE, Context.MODE_PRIVATE)
        val key = "profile_${runtime.profile}"
        if (done.getBoolean(key, false)) return
        val existing = File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty().toSet()
        fun has(name: String) = "$name.xml" in existing
        attempt("settings") {
            STILL_PLAIN.filter(::has).forEach {
                plain(app, it).copyInto(app.getSharedPreferences(runtime.name(it), Context.MODE_PRIVATE))
            }
        }
        for (name in NOW_SECURE.filter(::has)) attempt(name) {
            plain(app, name).copyInto(runtime.musicSecurePreferences.open(app, name))
        }
        for (name in ALREADY_SECURE.filter(::has)) attempt(name) {
            MusicSecurePreferencesStore.create(app, name).copyInto(runtime.musicSecurePreferences.open(app, name))
        }
        // The saved songs are one folder, so they go to the first profile that opens Music.
        if (!done.getBoolean(DOWNLOADS_DONE, false)) {
            attempt("downloads") { moveDownloads(app, runtime) }
            done.edit().putBoolean(DOWNLOADS_DONE, true).commit()
        }
        done.edit().putBoolean(key, true).commit()
    }

    private fun plain(app: Context, name: String): SharedPreferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun moveDownloads(app: Context, runtime: MusicRuntime) {
        val root = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(app.filesDir, "Music")
        val old = File(root, "NuvioDownloads")
        val new = File(root, runtime.name("NuvioDownloads"))
        if (!old.isDirectory || new.exists() || !old.renameTo(new)) return
        val database = StandaloneDatabaseProvider(app)
        try {
            val to = DefaultDownloadIndex(database, MusicDownloadsStore.indexName(app, runtime))
            DefaultDownloadIndex(database).getDownloads().use { from ->
                while (from.moveToNext()) to.putDownload(from.download)
            }
        } finally {
            database.close()
        }
    }

    private fun SharedPreferences.copyInto(target: SharedPreferences) {
        val edit = target.edit()
        for ((key, value) in all) when (value) {
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Long -> edit.putLong(key, value)
            is Float -> edit.putFloat(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        edit.commit()
    }

    private fun attempt(what: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.w(TAG, "couldn't bring over $what", it) }
    }
}
