package com.notflix.mobile.player

import android.content.Context
import android.content.SharedPreferences

internal actual object NotflixPlaybackGestureStorage {
    private const val PREFERENCES = "notflix_playback_gestures"
    private const val KEY_DOUBLE_TAP = "double_tap_seek_enabled"
    private const val KEY_SEEK_BACK = "seek_backward_seconds"
    private const val KEY_SEEK_FORWARD = "seek_forward_seconds"
    private const val KEY_SUBTITLES_ON_REWIND = "subtitles_on_rewind"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }

    actual fun loadDoubleTapSeekEnabled(): Boolean? {
        val sp = preferences ?: return null
        return if (sp.contains(KEY_DOUBLE_TAP)) sp.getBoolean(KEY_DOUBLE_TAP, true) else null
    }

    actual fun saveDoubleTapSeekEnabled(enabled: Boolean) {
        preferences?.edit()?.putBoolean(KEY_DOUBLE_TAP, enabled)?.apply()
    }

    actual fun loadSeekBackwardSeconds(): Int? {
        val sp = preferences ?: return null
        return if (sp.contains(KEY_SEEK_BACK)) sp.getInt(KEY_SEEK_BACK, NotflixPlaybackGesturePrefs.DEFAULT_SEEK_SECONDS) else null
    }

    actual fun saveSeekBackwardSeconds(seconds: Int) {
        preferences?.edit()?.putInt(KEY_SEEK_BACK, seconds)?.apply()
    }

    actual fun loadSeekForwardSeconds(): Int? {
        val sp = preferences ?: return null
        return if (sp.contains(KEY_SEEK_FORWARD)) sp.getInt(KEY_SEEK_FORWARD, NotflixPlaybackGesturePrefs.DEFAULT_SEEK_SECONDS) else null
    }

    actual fun saveSeekForwardSeconds(seconds: Int) {
        preferences?.edit()?.putInt(KEY_SEEK_FORWARD, seconds)?.apply()
    }

    actual fun loadSubtitlesOnRewind(): Boolean? {
        val sp = preferences ?: return null
        return if (sp.contains(KEY_SUBTITLES_ON_REWIND)) sp.getBoolean(KEY_SUBTITLES_ON_REWIND, false) else null
    }

    actual fun saveSubtitlesOnRewind(enabled: Boolean) {
        preferences?.edit()?.putBoolean(KEY_SUBTITLES_ON_REWIND, enabled)?.apply()
    }
}
