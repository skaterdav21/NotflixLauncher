package com.notflix.mobile.downloads

import com.nuvio.app.features.downloads.isSupportedDownloadUrl
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamItem

internal fun StreamItem.isNotflixDownloadFile(): Boolean =
    playableDirectUrl?.let { url ->
        url.substringBefore('#').isSupportedDownloadUrl() &&
            url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }.isNotBlank() &&
            (!isTorrentStream || debridResolved)
    } == true

internal fun StreamItem.isConfirmedCachedDownload(activeProviderId: String?): Boolean =
    playableDirectUrl == null && debridCacheStatus?.let { status ->
        status.state == StreamDebridCacheState.CACHED && status.providerId == activeProviderId
    } == true

internal fun hasDownloadSpace(bytesRemaining: Long?, availableBytes: Long?): Boolean =
    bytesRemaining == null || availableBytes == null || bytesRemaining <= availableBytes

internal fun isDownloadFileContentType(contentType: String?): Boolean =
    when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
        "application/dash+xml", "application/vnd.apple.mpegurl", "application/x-mpegurl",
        "audio/mpegurl", "audio/x-mpegurl", "application/x-bittorrent", "text/html",
        "application/json", "application/xml", "text/xml" -> false
        else -> true
    }
