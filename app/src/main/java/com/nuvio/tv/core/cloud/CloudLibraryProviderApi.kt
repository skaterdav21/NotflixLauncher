package com.nuvio.tv.core.cloud

import com.nuvio.tv.core.debrid.DebridProvider

interface CloudLibraryProviderApi {
    val provider: DebridProvider

    suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>>

    /** [item] with its files, for a service that lists them one item at a time ([CloudLibraryItem.filesPending]). */
    suspend fun loadFiles(apiKey: String, item: CloudLibraryItem): Result<CloudLibraryItem> = Result.success(item)

    suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile
    ): CloudLibraryPlaybackResult
}
