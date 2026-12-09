package com.nuvio.tv.youtube

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One OneTube video starts at a time, from Continue Watching on Home. While one is loading, the card shows a
 * spinner and further clicks are ignored, so a video can't queue up several times.
 */
object YouTubePlayGate {
    private val _loadingContentId = MutableStateFlow<String?>(null)

    /** The content id of the card that is loading, or null. */
    val loadingContentId: StateFlow<String?> = _loadingContentId.asStateFlow()

    /** Returns false when a video is already loading, so the click is ignored. */
    @Synchronized
    fun begin(contentId: String): Boolean {
        if (_loadingContentId.value != null) return false
        _loadingContentId.value = contentId
        return true
    }

    @Synchronized
    fun end() {
        _loadingContentId.value = null
    }
}
