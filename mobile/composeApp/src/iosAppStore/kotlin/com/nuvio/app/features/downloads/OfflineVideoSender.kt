package com.nuvio.app.features.downloads

internal actual object OfflineVideoSender {
    actual val supported = false
    actual suspend fun send(item: DownloadItem, endpoint: String, code: String, onProgress: (Long, Long) -> Unit): Unit =
        error("Local video transfer is unavailable")
}
