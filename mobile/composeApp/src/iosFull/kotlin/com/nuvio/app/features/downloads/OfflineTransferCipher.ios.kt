package com.nuvio.app.features.downloads

import com.nuvio.app.features.plugins.pluginAesDecrypt
import com.nuvio.app.features.plugins.pluginAesEncrypt

internal object OfflineTransferCipher {
    fun seal(key: ByteArray, nonce: ByteArray, bytes: ByteArray): ByteArray {
        require(key.size == 32 && nonce.size == 12 && bytes.isNotEmpty())
        return pluginAesEncrypt("AES-GCM", key, nonce, bytes)
    }

    fun open(key: ByteArray, nonce: ByteArray, bytes: ByteArray): ByteArray {
        require(key.size == 32 && nonce.size == 12 && bytes.size > 16)
        return pluginAesDecrypt("AES-GCM", key, nonce, bytes)
    }
}
