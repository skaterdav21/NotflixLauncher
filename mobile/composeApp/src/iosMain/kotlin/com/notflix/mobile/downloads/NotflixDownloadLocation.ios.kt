package com.notflix.mobile.downloads

internal actual object NotflixDownloadLocation {
    actual fun availableLocations(): List<DownloadStorageOption> = emptyList()
    actual fun selectedLocationId(): String = "internal"
    actual fun selectLocation(id: String) = Unit
}
