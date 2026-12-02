package com.nuvio.app.features.downloads

import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal expect object OfflineVideoSender {
    val supported: Boolean
    suspend fun send(item: DownloadItem, endpoint: String, code: String, onProgress: (Long, Long) -> Unit)
}

internal fun offlineTransferEndpoint(raw: String): String? {
    val parts = raw.trim().split(':')
    if (parts.size != 2) return null
    val port = parts[1].toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
    val address = parts[0].split('.').map { it.toIntOrNull()?.takeIf { byte -> byte in 0..255 } ?: return null }
    if (address.size != 4) return null
    val private = address[0] == 10 ||
        (address[0] == 172 && address[1] in 16..31) ||
        (address[0] == 192 && address[1] == 168)
    if (!private) return null
    return "http://${address.joinToString(".")}:$port/notflix-offline/v1"
}

internal fun offlineTransferCode(raw: String): String? =
    raw.filterNot { it.isWhitespace() || it == '-' }.lowercase()
        .takeIf { it.length == 16 && it.all { c -> c in "abcdefghijkmnpqrstuvwxyz23456789" } }

internal class OfflinePairing(val address: String, val code: String) {
    private val scannedAt = TimeSource.Monotonic.markNow()
    fun isCurrent(): Boolean = scannedAt.elapsedNow().inWholeSeconds < 300
}

internal fun parseOfflinePairing(raw: String): OfflinePairing? {
    val parts = raw.trim().takeIf { it.startsWith("notflix://offline-transfer/") }
        ?.removePrefix("notflix://offline-transfer/")?.split('/') ?: return null
    if (parts.size != 2 || offlineTransferEndpoint(parts[0]) == null) return null
    return OfflinePairing(parts[0], offlineTransferCode(parts[1]) ?: return null)
}

internal object OfflinePairingState {
    private val mutablePairing = MutableStateFlow<OfflinePairing?>(null)
    val pairing = mutablePairing.asStateFlow()
    fun set(value: OfflinePairing) { mutablePairing.value = value }
    fun clear(value: OfflinePairing) { mutablePairing.compareAndSet(value, null) }
}

internal enum class OfflineTransferFailure { LocalFile, Code, Expired, TvFull, Unsupported, Connection, Interrupted }

internal class OfflineTransferException(val reason: OfflineTransferFailure) : IllegalStateException()
