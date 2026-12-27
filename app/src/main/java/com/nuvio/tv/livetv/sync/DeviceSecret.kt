package com.nuvio.tv.livetv.sync

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps a text on this device so that only this app on this device can read it. */
internal interface DeviceSecret {
    fun lock(text: String): String
    fun unlock(locked: String): String
}

/** [DeviceSecret] with a key that never leaves Android's own key store. */
internal object AndroidDeviceSecret : DeviceSecret {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "com.nuvio.tv.setupsync.v1"
    private const val HOW = "AES/GCM/NoPadding"

    override fun lock(text: String): String {
        val cipher = Cipher.getInstance(HOW).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv.url64() + "." + cipher.doFinal(text.toByteArray()).url64()
    }

    override fun unlock(locked: String): String {
        val (nonce, sealed) = locked.split('.').map(String::fromUrl64)
        return Cipher.getInstance(HOW).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, nonce)); doFinal(sealed) }.toString(Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
            generateKey()
        }
    }
}
