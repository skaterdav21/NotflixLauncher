package com.notflix.mobile.player

import platform.Foundation.NSUserDefaults

internal actual object NotflixPlaybackGestureStorage {
    private const val KEY_DOUBLE_TAP = "notflix_double_tap_seek_enabled"
    private const val KEY_SEEK_BACK = "notflix_seek_backward_seconds"
    private const val KEY_SEEK_FORWARD = "notflix_seek_forward_seconds"
    private const val KEY_SUBTITLES_ON_REWIND = "notflix_subtitles_on_rewind"

    actual fun loadDoubleTapSeekEnabled(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(KEY_DOUBLE_TAP) != null) defaults.boolForKey(KEY_DOUBLE_TAP) else null
    }

    actual fun saveDoubleTapSeekEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = KEY_DOUBLE_TAP)
    }

    actual fun loadSeekBackwardSeconds(): Int? {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(KEY_SEEK_BACK) != null) defaults.integerForKey(KEY_SEEK_BACK).toInt() else null
    }

    actual fun saveSeekBackwardSeconds(seconds: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(seconds.toLong(), forKey = KEY_SEEK_BACK)
    }

    actual fun loadSeekForwardSeconds(): Int? {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(KEY_SEEK_FORWARD) != null) defaults.integerForKey(KEY_SEEK_FORWARD).toInt() else null
    }

    actual fun saveSeekForwardSeconds(seconds: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(seconds.toLong(), forKey = KEY_SEEK_FORWARD)
    }

    actual fun loadSubtitlesOnRewind(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(KEY_SUBTITLES_ON_REWIND) != null) defaults.boolForKey(KEY_SUBTITLES_ON_REWIND) else null
    }

    actual fun saveSubtitlesOnRewind(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = KEY_SUBTITLES_ON_REWIND)
    }
}
