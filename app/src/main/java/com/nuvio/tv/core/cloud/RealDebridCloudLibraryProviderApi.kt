package com.nuvio.tv.core.cloud

import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.core.debrid.DebridSignInEndedException
import com.nuvio.tv.core.debrid.RealDebridSignIn
import com.nuvio.tv.data.remote.api.RealDebridApi
import com.nuvio.tv.data.remote.dto.RealDebridTorrentInfoDto
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import retrofit2.Response

/** The finished torrents in a Real-Debrid account. Its list has no files in it: they're read when one is opened. */
@Singleton
class RealDebridCloudLibraryProviderApi @Inject constructor(
    private val api: RealDebridApi,
    private val signIn: RealDebridSignIn
) : CloudLibraryProviderApi {
    override val provider = DebridProviders.RealDebrid

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> = cloudResult {
        val torrents = mutableListOf<RealDebridTorrentInfoDto>()
        for (page in 1..MAX_PAGES) {
            // Past the last page it answers with nothing at all.
            val rows = call(apiKey) { api.listTorrents(it, page, PAGE_SIZE) }.body().orEmpty()
            torrents += rows
            if (rows.size < PAGE_SIZE) break
        }
        torrents.filter { it.status == "downloaded" }.mapNotNull { it.toItem() }.distinctBy { it.id }
    }

    override suspend fun loadFiles(apiKey: String, item: CloudLibraryItem): Result<CloudLibraryItem> = cloudResult {
        val info = call(apiKey) { api.getTorrentInfo(it, item.id) }.body() ?: throw IOException("No answer")
        item.copy(files = info.cloudFiles(), filesPending = false)
    }

    override suspend fun resolvePlayback(apiKey: String, item: CloudLibraryItem, file: CloudLibraryFile): CloudLibraryPlaybackResult {
        val link = file.sourceLink
        if (!file.playable || link == null) return CloudLibraryPlaybackResult.NotPlayable
        return cloudResult { call(apiKey) { api.unrestrictLink(it, link) }.body() }.fold(
            onSuccess = { body ->
                val url = body?.download?.takeIf { it.isNotBlank() } ?: return CloudLibraryPlaybackResult.Failed()
                CloudLibraryPlaybackResult.Success(url, body.filename?.takeIf { it.isNotBlank() } ?: file.name, body.filesize ?: file.sizeBytes)
            },
            onFailure = { if (it is DebridSignInEndedException) CloudLibraryPlaybackResult.SignInEnded else CloudLibraryPlaybackResult.Failed(it.message) }
        )
    }

    /** Runs [request]; a refused key is renewed once. */
    private suspend fun <T> call(apiKey: String, request: suspend (String) -> Response<T>): Response<T> {
        var response = request("Bearer ${signIn.key(apiKey)}")
        if (response.code() == 401) {
            response = request("Bearer ${signIn.key(apiKey, renew = true)}")
            if (response.code() == 401) throw DebridSignInEndedException()
        }
        if (!response.isSuccessful) throw IOException("Real-Debrid answered ${response.code()}")
        return response
    }

    private fun RealDebridTorrentInfoDto.toItem(): CloudLibraryItem? {
        val torrentId = id?.takeIf { it.isNotBlank() } ?: return null
        val name = filename?.takeIf { it.isNotBlank() } ?: torrentId
        val only = links?.singleOrNull()?.takeIf { isPlayableCloudFile(name, null) }
        return CloudLibraryItem(
            providerId = provider.id,
            providerName = provider.displayName,
            id = torrentId,
            type = CloudLibraryItemType.Torrent,
            name = name,
            sizeBytes = bytes,
            files = listOfNotNull(only?.let { CloudLibraryFile(id = "0", name = name, sizeBytes = bytes, sourceLink = it) }),
            filesPending = only == null && !links.isNullOrEmpty()
        )
    }

    private companion object {
        const val PAGE_SIZE = 1000
        const val MAX_PAGES = 5
    }
}

/** The chosen files, each with its link: Real-Debrid gives one link per chosen file, in the same order. */
internal fun RealDebridTorrentInfoDto.cloudFiles(): List<CloudLibraryFile> {
    val chosen = files.orEmpty().filter { it.selected == 1 }
    val links = links.orEmpty()
    // Packed into fewer links (an archive), there is no telling which link is which file.
    if (chosen.size != links.size) return emptyList()
    return chosen.zip(links).mapIndexed { index, (file, link) ->
        val name = file.displayName()
        CloudLibraryFile(
            id = (file.id ?: index).toString(),
            name = name,
            sizeBytes = file.bytes,
            playable = isPlayableCloudFile(name, null),
            sourceLink = link
        )
    }
}

/** [block]'s answer or what went wrong; stopping the work is not an error. */
internal inline fun <T> cloudResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (stopped: CancellationException) {
    throw stopped
} catch (error: Exception) {
    Result.failure(error)
}
