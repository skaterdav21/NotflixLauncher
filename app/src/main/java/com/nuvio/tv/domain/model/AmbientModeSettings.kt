package com.nuvio.tv.domain.model

data class AmbientModeSettings(
    val enabled: Boolean = true,
    val timeoutMinutes: Int = DEFAULT_TIMEOUT_MINUTES,
    val catalogKeys: List<String> = emptyList(),
    /** Keep the screensaver allowed while music plays in the background. Off by default. */
    val showDuringMusic: Boolean = false,
    /** Show the device's own pictures instead of catalog artwork. */
    val usePhotos: Boolean = false,
    /** The picture folder to show, or null for every picture on the device. */
    val photoAlbumId: String? = null
) {
    companion object {
        const val DEFAULT_TIMEOUT_MINUTES = 5
        const val MAX_CATALOGS = 3
        val TIMEOUT_OPTIONS_MINUTES = listOf(1, 2, 5, 10, 15, 30)
    }
}
