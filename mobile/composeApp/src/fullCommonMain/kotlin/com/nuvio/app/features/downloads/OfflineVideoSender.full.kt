package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.plugins.pluginDigest
import com.nuvio.app.features.plugins.pluginGetRandomValues
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.errors.IOException
import io.ktor.utils.io.readFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

private const val TRANSFER_BLOCK_BYTES = 2 * 1024 * 1024

internal actual object OfflineVideoSender {
    actual val supported = true

    actual suspend fun send(
        item: DownloadItem,
        endpoint: String,
        code: String,
        onProgress: (Long, Long) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        require(item.isPlayable)
        val target = requireNotNull(offlineTransferEndpoint(endpoint))
        val pairingCode = requireNotNull(offlineTransferCode(code))
        val filename = DownloadsPlatformDownloader.localVideoPath(item.localFileUri, item.fileName)
            ?: throw OfflineTransferException(OfflineTransferFailure.LocalFile)
        val path = Path(filename)
        val size = SystemFileSystem.metadataOrNull(path)?.takeIf { it.isRegularFile && it.size > 0 }?.size
            ?: throw OfflineTransferException(OfflineTransferFailure.LocalFile)
        val extension = item.fileName.substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("mp4", "m4v", "mkv", "webm", "mov", "avi", "mpg", "mpeg", "ts") } ?: "mp4"
        val safeName = item.fileName.substringBeforeLast('.').take(52)
            .map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }.joinToString("") + "." + extension
        transferOfflineFile(target, pairingCode, path, safeName, size) { offset ->
            withContext(Dispatchers.Main) { onProgress(offset, size) }
        }
    }
}

internal suspend fun transferOfflineFile(
    target: String,
    pairingCode: String,
    path: Path,
    safeName: String,
    size: Long,
    onProgress: suspend (Long) -> Unit,
) {
    val uploadKey = transferKey(pairingCode, "upload")
    val receiptKey = transferKey(pairingCode, "receipt")

    createApiHttpClient().use { client ->
        suspend fun exchange(frame: Buffer, received: Long) {
            val nonce = pluginGetRandomValues(12)
            val encrypted = nonce + OfflineTransferCipher.seal(uploadKey, nonce, frame.readByteArray())
            // Retry the same encrypted frame so the TV can return a lost receipt safely.
            repeat(3) { attempt ->
                try {
                    client.preparePost(target) {
                        contentType(ContentType.Application.OctetStream)
                        setBody(encrypted)
                    }.execute { response ->
                        when (response.status.value) {
                            200 -> Unit
                            401 -> throw OfflineTransferException(OfflineTransferFailure.Code)
                            410 -> throw OfflineTransferException(OfflineTransferFailure.Expired)
                            413 -> throw OfflineTransferException(OfflineTransferFailure.TvFull)
                            415 -> throw OfflineTransferException(OfflineTransferFailure.Unsupported)
                            503 -> throw IOException("TV receiver is busy")
                            else -> throw OfflineTransferException(OfflineTransferFailure.Interrupted)
                        }
                        val receipt = ByteArray(44)
                        response.bodyAsChannel().readFully(receipt)
                        val plain = OfflineTransferCipher.open(receiptKey, receipt.copyOfRange(0, 12), receipt.copyOfRange(12, 44))
                        val data = Buffer().apply { write(plain) }
                        check(data.readLong() == received && data.readLong() == size)
                    }
                    return
                } catch (_: IOException) {
                    if (attempt == 2) throw OfflineTransferException(
                        if (received == 0L) OfflineTransferFailure.Connection else OfflineTransferFailure.Interrupted
                    )
                    delay(350L * (attempt + 1))
                }
            }
        }

        exchange(Buffer().apply {
            writeLong(-1)
            writeLong(size)
            write(safeName.encodeToByteArray())
        }, 0)
        SystemFileSystem.source(path).buffered().use { file ->
            var offset = 0L
            while (offset < size) {
                val bytes = file.readByteArray(minOf(TRANSFER_BLOCK_BYTES.toLong(), size - offset).toInt())
                exchange(Buffer().apply {
                    writeLong(offset)
                    write(bytes)
                }, offset + bytes.size)
                offset += bytes.size
                onProgress(offset)
            }
        }
    }
}

private fun transferKey(code: String, purpose: String): ByteArray =
    pluginDigest("SHA-256", "notflix-offline-v1:$purpose:$code".encodeToByteArray())
