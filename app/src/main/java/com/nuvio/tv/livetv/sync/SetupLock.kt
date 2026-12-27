package com.nuvio.tv.livetv.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Everything Setup Sync does with keys. What leaves the device is locked here first; the server (backend/sync) only
 * ever holds the result. Its README says what each piece promises.
 */
internal object SetupLock {
    private const val NAME = "nuvio-launcher-sync/1 "
    private const val PAD = 16 * 1024
    private const val NONCE = 12
    private const val POINT = 65
    /** No 0/O or 1/I/L mix-ups: [readCode] takes either. */
    private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val CODE_LETTERS = 26
    private val random = SecureRandom()

    fun random(size: Int) = ByteArray(size).also(random::nextBytes)

    fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }

    /** HKDF-SHA-256, 32 bytes: a separate key from [secret] for each [use]. */
    fun derive(secret: ByteArray, use: String, salt: ByteArray = ByteArray(32)): ByteArray =
        hmac(hmac(salt, secret), (NAME + use).toByteArray() + 1)

    private fun hmac(key: ByteArray, text: ByteArray) =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(text) }

    /** Locks [plain]. [about] isn't secret, but opening fails when it differs. */
    fun seal(key: ByteArray, plain: ByteArray, about: String): ByteArray {
        val nonce = random(NONCE)
        return nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, about).doFinal(plain)
    }

    /** Throws when the key or [about] is wrong, or anything was changed. */
    fun open(key: ByteArray, sealed: ByteArray, about: String): ByteArray {
        require(sealed.size > NONCE)
        return cipher(Cipher.DECRYPT_MODE, key, sealed.copyOf(NONCE), about).doFinal(sealed, NONCE, sealed.size - NONCE)
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, about: String) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD((NAME + about).toByteArray())
        }

    // ------------------------------------------------------------------ what is saved

    /** [text] made small, filled up to a fixed step (its size says little then) and locked to its name and version. */
    fun sealRecord(key: ByteArray, text: String, name: String, version: Long, epoch: Long): ByteArray {
        val small = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(text.toByteArray()) }
        }.toByteArray()
        val padded = ByteBuffer.allocate((4 + small.size + PAD - 1) / PAD * PAD).putInt(small.size).put(small).array()
        return seal(derive(key, "records"), padded, "$name $version $epoch")
    }

    fun openRecord(key: ByteArray, sealed: ByteArray, name: String, version: Long, epoch: Long): String {
        val padded = ByteBuffer.wrap(open(derive(key, "records"), sealed, "$name $version $epoch"))
        val small = ByteArray(padded.int).also(padded::get)
        return InflaterInputStream(ByteArrayInputStream(small)).use { it.readBytes() }.toString(Charsets.UTF_8)
    }

    // ------------------------------------------------------------------ recovery code

    /** A new recovery code: 128 random bits as letters and numbers in groups. */
    fun newCode(): String {
        var left = BigInteger(1, random(16))
        val letters = CharArray(CODE_LETTERS)
        for (i in letters.indices.reversed()) {
            letters[i] = LETTERS[left.and(BigInteger.valueOf(31)).toInt()]
            left = left.shiftRight(5)
        }
        return String(letters).chunked(5).joinToString("-")
    }

    /** The secret in a typed code, however it was spaced or capitalized; null when it can't be one. */
    fun readCode(typed: String): ByteArray? {
        val letters = typed.uppercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
            .replace('O', '0').replace('I', '1').replace('L', '1')
        if (letters.length != CODE_LETTERS || letters.any { it !in LETTERS }) return null
        return letters.toByteArray(Charsets.US_ASCII)
    }

    // ------------------------------------------------------------------ approving a device

    /** What the new device commits to before it sees the other's answer, so neither can steer the [digits]. */
    fun hello(newKey: ByteArray, newRandom: ByteArray) = sha256((NAME + "hello").toByteArray(), newKey, newRandom)

    /** Both devices' keys and random numbers. Anyone in between who swapped one makes the two sides differ. */
    fun meeting(newKey: ByteArray, newRandom: ByteArray, oldKey: ByteArray, oldRandom: ByteArray) =
        sha256((NAME + "meeting").toByteArray(), newKey, newRandom, oldKey, oldRandom)

    /** The number both devices show. */
    fun digits(meeting: ByteArray): String =
        "%06d".format(java.util.Locale.ROOT, BigInteger(1, derive(meeting, "digits")).mod(BigInteger.valueOf(1_000_000)).toInt())

    /** The key two devices share: made from [mine] and [theirs], and good for this [meeting] only. */
    fun shared(mine: PrivateKey, theirs: ByteArray, meeting: ByteArray): ByteArray =
        derive(KeyAgreement.getInstance("ECDH").run { init(mine); doPhase(publicKey(theirs), true); generateSecret() }, "approve", meeting)

    // ------------------------------------------------------------------ P-256 keys

    class Pair(val private: PrivateKey, val public: ByteArray)

    fun newPair(): Pair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        generateKeyPair()
    }.let { Pair(it.private, point(it.public as ECPublicKey)) }

    fun privateKey(saved: ByteArray): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(saved))

    private fun point(key: ECPublicKey) = byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)

    private fun fixed(n: BigInteger): ByteArray = n.toByteArray().let { b ->
        if (b.size > 32) b.copyOfRange(b.size - 32, b.size) else ByteArray(32 - b.size) + b
    }

    /** Throws for anything that isn't a point on the curve. */
    fun publicKey(point: ByteArray): ECPublicKey {
        require(point.size == POINT && point[0] == 4.toByte())
        val curve = (KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }.public as ECPublicKey).params
        val x = BigInteger(1, point.copyOfRange(1, 33))
        val y = BigInteger(1, point.copyOfRange(33, POINT))
        val p = (curve.curve.field as java.security.spec.ECFieldFp).p
        require(x < p && y < p && (y * y - (x * x * x + curve.curve.a * x + curve.curve.b)).mod(p).signum() == 0)
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), curve)) as ECPublicKey
    }

    /** ECDSA over SHA-256 as the server reads it: r then s, 32 bytes each. */
    fun sign(key: PrivateKey, text: String): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(text.toByteArray()); sign() }
        val r = der.copyOfRange(4, 4 + der[3])
        val at = 4 + der[3]
        val s = der.copyOfRange(at + 2, at + 2 + der[at + 1])
        return fixed(BigInteger(1, r)) + fixed(BigInteger(1, s))
    }
}
