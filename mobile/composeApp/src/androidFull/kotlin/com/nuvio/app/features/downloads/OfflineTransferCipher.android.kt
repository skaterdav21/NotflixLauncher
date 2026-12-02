package com.nuvio.app.features.downloads

import com.nuvio.app.features.plugins.pluginAesDecrypt
import com.nuvio.app.features.plugins.pluginAesEncrypt

internal object OfflineTransferCipher {
    fun seal(key: ByteArray, nonce: ByteArray, bytes: ByteArray): ByteArray =
        pluginAesEncrypt("AES-GCM", key, nonce, bytes)

    fun open(key: ByteArray, nonce: ByteArray, bytes: ByteArray): ByteArray =
        pluginAesDecrypt("AES-GCM", key, nonce, bytes)
}
