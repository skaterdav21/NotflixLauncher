package com.notflix.mobile.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal expect object NotflixPlaybackGestureStorage {
    fun loadDoubleTapSeekEnabled(): Boolean?
    fun saveDoubleTapSeekEnabled(enabled: Boolean)
    fun loadSeekBackwardSeconds(): Int?
    fun saveSeekBackwardSeconds(seconds: Int)
    fun loadSeekForwardSeconds(): Int?
    fun saveSeekForwardSeconds(seconds: Int)
    fun loadSubtitlesOnRewind(): Boolean?
    fun saveSubtitlesOnRewind(enabled: Boolean)
}

/**
 * Independent playback controls for double-tap seek (separate from swipe touch gestures)
 * and customizable backward/forward seek intervals.
 */
internal object NotflixPlaybackGesturePrefs {
    val SEEK_INTERVAL_OPTIONS: List<Int> = listOf(5, 10, 15, 20, 30)
    const val DEFAULT_SEEK_SECONDS: Int = 10

    private val _doubleTapSeekEnabled = MutableStateFlow(true)
    val doubleTapSeekEnabled: StateFlow<Boolean> = _doubleTapSeekEnabled.asStateFlow()

    private val _seekBackwardSeconds = MutableStateFlow(DEFAULT_SEEK_SECONDS)
    val seekBackwardSeconds: StateFlow<Int> = _seekBackwardSeconds.asStateFlow()

    private val _seekForwardSeconds = MutableStateFlow(DEFAULT_SEEK_SECONDS)
    val seekForwardSeconds: StateFlow<Int> = _seekForwardSeconds.asStateFlow()

    /** Short rewinds with subtitles off show them until playback is back where it was (off by default). */
    private val _subtitlesOnRewind = MutableStateFlow(false)
    val subtitlesOnRewind: StateFlow<Boolean> = _subtitlesOnRewind.asStateFlow()

    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        _doubleTapSeekEnabled.value = NotflixPlaybackGestureStorage.loadDoubleTapSeekEnabled() ?: true
        _seekBackwardSeconds.value = sanitizeSeconds(NotflixPlaybackGestureStorage.loadSeekBackwardSeconds())
        _seekForwardSeconds.value = sanitizeSeconds(NotflixPlaybackGestureStorage.loadSeekForwardSeconds())
        _subtitlesOnRewind.value = NotflixPlaybackGestureStorage.loadSubtitlesOnRewind() ?: false
    }

    fun setDoubleTapSeekEnabled(enabled: Boolean) {
        ensureLoaded()
        _doubleTapSeekEnabled.value = enabled
        NotflixPlaybackGestureStorage.saveDoubleTapSeekEnabled(enabled)
    }

    fun setSubtitlesOnRewind(enabled: Boolean) {
        ensureLoaded()
        _subtitlesOnRewind.value = enabled
        NotflixPlaybackGestureStorage.saveSubtitlesOnRewind(enabled)
    }

    fun setSeekBackwardSeconds(seconds: Int) {
        ensureLoaded()
        val clean = sanitizeSeconds(seconds)
        _seekBackwardSeconds.value = clean
        NotflixPlaybackGestureStorage.saveSeekBackwardSeconds(clean)
    }

    fun setSeekForwardSeconds(seconds: Int) {
        ensureLoaded()
        val clean = sanitizeSeconds(seconds)
        _seekForwardSeconds.value = clean
        NotflixPlaybackGestureStorage.saveSeekForwardSeconds(clean)
    }

    fun seekBackwardMs(): Long {
        ensureLoaded()
        return _seekBackwardSeconds.value * 1_000L
    }

    fun seekForwardMs(): Long {
        ensureLoaded()
        return _seekForwardSeconds.value * 1_000L
    }

    private fun sanitizeSeconds(value: Int?): Int =
        value?.takeIf { it in SEEK_INTERVAL_OPTIONS } ?: DEFAULT_SEEK_SECONDS
}
