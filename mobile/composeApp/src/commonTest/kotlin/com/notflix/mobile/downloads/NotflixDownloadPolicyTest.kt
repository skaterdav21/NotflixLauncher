package com.notflix.mobile.downloads

import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamDebridCacheStatus
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixDownloadPolicyTest {
    private val source = StreamItem(addonId = "addon:test", addonName = "Test")

    @Test
    fun onlyDirectFilesAndResolvedDebridUrlsCanBeEnqueued() {
        assertTrue(source.copy(url = "http://example.invalid/file").isNotflixDownloadFile())
        assertTrue(source.copy(url = "https://example.invalid/video.mkv?key=x").isNotflixDownloadFile())
        assertFalse(source.copy(url = "https://example.invalid/list.M3U8?key=x#start").isNotflixDownloadFile())
        assertFalse(source.copy(url = "https://example.invalid/list.mpd#start").isNotflixDownloadFile())
        assertFalse(source.copy(url = "https://example.invalid/list.torrent").isNotflixDownloadFile())
        assertFalse(source.copy(url = "https:///video").isNotflixDownloadFile())
        assertFalse(source.copy(externalUrl = "https://example.invalid/watch").isNotflixDownloadFile())
        assertFalse(source.copy(ytId = "video").isNotflixDownloadFile())
        val torrent = source.copy(url = "https://example.invalid/video.mkv", infoHash = "hash")
        assertFalse(torrent.isNotflixDownloadFile())
        assertTrue(torrent.copy(debridResolved = true).isNotflixDownloadFile())
    }

    @Test
    fun aTorrentMustHaveConfirmedCacheAtTheActiveProvider() {
        val torrent = source.copy(infoHash = "hash")
        val status = StreamDebridCacheStatus("active", "Test", StreamDebridCacheState.CACHED)
        assertTrue(torrent.copy(debridCacheStatus = status).isConfirmedCachedDownload("active"))
        assertFalse(torrent.copy(debridCacheStatus = status).isConfirmedCachedDownload("other"))
        assertFalse(torrent.isConfirmedCachedDownload("active"))
        listOf(StreamDebridCacheState.CHECKING, StreamDebridCacheState.UNKNOWN, StreamDebridCacheState.NOT_CACHED)
            .forEach { assertFalse(torrent.copy(debridCacheStatus = status.copy(state = it)).isConfirmedCachedDownload("active")) }
    }

    @Test
    fun spaceCheckUsesRemainingBytesAndAllowsUnknownSizes() {
        assertTrue(hasDownloadSpace(100, 100))
        assertFalse(hasDownloadSpace(101, 100))
        assertTrue(hasDownloadSpace(null, 100))
    }
}
