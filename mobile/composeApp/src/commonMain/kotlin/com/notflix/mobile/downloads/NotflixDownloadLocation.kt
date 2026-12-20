package com.notflix.mobile.downloads

internal data class DownloadStorageOption(
    val id: String,
    val isRemovable: Boolean,
    val path: String,
    val freeBytes: Long,
    val totalBytes: Long,
)

internal expect object NotflixDownloadLocation {
    fun availableLocations(): List<DownloadStorageOption>
    fun selectedLocationId(): String
    fun selectLocation(id: String)
}
