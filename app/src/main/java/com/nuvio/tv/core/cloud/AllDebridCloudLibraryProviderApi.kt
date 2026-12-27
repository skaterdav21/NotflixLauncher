package com.nuvio.tv.core.cloud

import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.core.debrid.DebridSignInEndedException
import com.nuvio.tv.data.remote.api.AllDebridApi
import com.nuvio.tv.data.remote.dto.AllDebridEnvelopeDto
import com.nuvio.tv.data.remote.dto.AllDebridFileDto
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import retrofit2.Response

/** The finished magnets and saved links in an AllDebrid account. */
@Singleton
class AllDebridCloudLibraryProviderApi @Inject constructor(private val api: AllDebridApi) : CloudLibraryProviderApi {
    override val provider = DebridProviders.AllDebrid

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> = cloudResult {
        val authorization = "Bearer $apiKey"
        val ready = api.magnets(authorization).dataOrThrow()?.magnets.orEmpty()
            .filter { it.statusCode == READY }
            .mapNotNull { magnet -> magnet.id.scalarString()?.let { it to magnet } }
            .distinctBy { it.first }
        val files = HashMap<String, List<CloudLibraryFile>>()
        ready.map { it.first }.chunked(FILES_AT_ONCE).forEach { ids ->
            api.magnetFiles(authorization, ids).dataOrThrow()?.magnets.orEmpty().forEach { magnet ->
                magnet.id.scalarString()?.let { files[it] = magnet.files.orEmpty().toCloudFiles() }
            }
        }
        val magnets = ready.map { (id, magnet) ->
            item(id, CloudLibraryItemType.Torrent, magnet.filename ?: id, magnet.size, files[id].orEmpty())
        }
        // The saved links are extra: the magnets still show when only these can't be read.
        val links = cloudResult { api.savedLinks(authorization).dataOrThrow()?.links.orEmpty() }.getOrDefault(emptyList())
        magnets + links.distinctBy { it.link }.mapNotNull { saved ->
            val link = saved.link?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = saved.filename?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val file = CloudLibraryFile(id = "0", name = name, sizeBytes = saved.size, playable = isPlayableCloudFile(name, null), sourceLink = link)
            item(UUID.nameUUIDFromBytes(link.toByteArray()).toString(), CloudLibraryItemType.WebDownload, name, saved.size, listOf(file))
        }
    }

    override suspend fun resolvePlayback(apiKey: String, item: CloudLibraryItem, file: CloudLibraryFile): CloudLibraryPlaybackResult {
        val link = file.sourceLink
        if (!file.playable || link == null) return CloudLibraryPlaybackResult.NotPlayable
        return cloudResult {
            val authorization = "Bearer $apiKey"
            val unlocked = api.unlock(authorization, link).dataOrThrow()
            val url = unlocked?.link?.takeIf { it.isNotBlank() } ?: unlocked?.delayed.scalarString()?.let { waitFor(authorization, it) }
            if (url == null) CloudLibraryPlaybackResult.Failed()
            else CloudLibraryPlaybackResult.Success(url, unlocked?.filename?.takeIf { it.isNotBlank() } ?: file.name, unlocked?.filesize ?: file.sizeBytes)
        }.getOrElse { if (it is DebridSignInEndedException) CloudLibraryPlaybackResult.SignInEnded else CloudLibraryPlaybackResult.Failed(it.message) }
    }

    /** A link AllDebrid still has to make: asks for it every 5 seconds, as its rules say, for half a minute. */
    private suspend fun waitFor(authorization: String, id: String): String? {
        repeat(6) {
            delay(5_000)
            val answer = api.delayed(authorization, id).dataOrThrow()
            if (answer?.status == DELAYED_READY) return answer.link?.takeIf { it.isNotBlank() }
            if (answer?.status == DELAYED_FAILED) return null
        }
        return null
    }

    private fun item(id: String, type: CloudLibraryItemType, name: String, size: Long?, files: List<CloudLibraryFile>) = CloudLibraryItem(
        providerId = provider.id, providerName = provider.displayName, id = id, type = type, name = name, sizeBytes = size, files = files
    )

    private fun <T> Response<AllDebridEnvelopeDto<T>>.dataOrThrow(): T? {
        val body = body()
        if (code() == 401 || body?.error?.code?.startsWith("AUTH_") == true) throw DebridSignInEndedException()
        if (!isSuccessful || body == null || body.status != "success") throw IOException(body?.error?.message ?: "AllDebrid answered ${code()}")
        return body.data
    }

    private companion object {
        const val READY = 4
        const val FILES_AT_ONCE = 50
        const val DELAYED_READY = 2
        const val DELAYED_FAILED = 3
    }
}

/** Every file in the folders, in order. */
internal fun List<AllDebridFileDto>.toCloudFiles(): List<CloudLibraryFile> {
    fun flat(nodes: List<AllDebridFileDto>): List<AllDebridFileDto> = nodes.flatMap { node -> node.entries?.let(::flat) ?: listOf(node) }
    return flat(this).mapIndexedNotNull { index, file ->
        val name = file.name?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
        val link = file.link?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
        CloudLibraryFile(id = index.toString(), name = name, sizeBytes = file.size, playable = isPlayableCloudFile(name, null), sourceLink = link)
    }
}
