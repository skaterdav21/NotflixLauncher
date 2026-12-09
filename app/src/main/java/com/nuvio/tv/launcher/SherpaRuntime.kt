package com.nuvio.tv.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Launcher: audio sync's speech engine (ONNX Runtime and sherpa-onnx's JNI library, about 10 MB for one chip type)
 * is downloaded with the speech model instead of shipping in every APK (about 20 MB for the two ARM types). Nothing
 * is hosted by us: the two files are read straight out of sherpa-onnx's own v1.13.8 release (the same AAR the build
 * used to bundle), each with one byte-range request at a fixed position, and checked by size and SHA-256 before
 * use. AsrModel downloads, reports and deletes them together with the model (one Download button in Settings).
 */
object SherpaRuntime {
    private const val VERSION = "1.13.8"
    private const val SOURCE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VERSION/sherpa-onnx-$VERSION.aar"

    /** One library inside the release AAR: where its deflated bytes start, how long they are, and what they unpack to. */
    private class Part(val name: String, val offset: Long, val stored: Long, val size: Long, val sha256: String)

    // Loaded in this order: the JNI library needs ONNX Runtime already in memory.
    private val parts = mapOf(
        "arm64-v8a" to listOf(
            Part("libonnxruntime.so", 222_616, 7_960_089, 22_249_560, "33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1"),
            Part("libsherpa-onnx-jni.so", 10_213_278, 1_966_038, 4_771_760, "3c6492ea91ea68fd3b72b9495efdde6dd913f6b58c387e3b07389cf335f4d26f")
        ),
        "armeabi-v7a" to listOf(
            Part("libonnxruntime.so", 12_179_427, 7_229_435, 15_359_592, "7a8f17a707e52e0ac3a026be319272876d9eae61f4bb19585292772d785f7744"),
            Part("libsherpa-onnx-jni.so", 21_305_837, 1_873_041, 3_428_780, "3d6b6daf6d23162dceb1df91ac075a42a09b60fafb5f9400cba22562f10a1dc0")
        )
    )

    @SuppressLint("StaticFieldLeak") // the application context
    @Volatile private var appContext: Context? = null
    @Volatile private var loaded = false

    private val abi: String? get() = Build.SUPPORTED_ABIS.firstOrNull { it in parts }

    private fun directory(context: Context, abi: String) = File(context.filesDir, "audiosync/runtime/$VERSION/$abi")

    /** Whether this TV can run it at all (an ARM chip type the release has). */
    fun supported(): Boolean = abi != null

    /** Both libraries are downloaded and the right size (their SHA-256 was checked when they were saved). */
    fun isReady(context: Context): Boolean {
        appContext = context.applicationContext
        val abi = abi ?: return false
        val dir = directory(context, abi)
        return parts.getValue(abi).all { File(dir, it.name).length() == it.size }
    }

    /** Bytes still to download, for the progress bar. */
    fun missingBytes(context: Context): Long {
        val abi = abi ?: return 0
        val dir = directory(context, abi)
        return parts.getValue(abi).filter { File(dir, it.name).length() != it.size }.sumOf { it.size }
    }

    /** Downloads what is missing. Blocking. Returns null on success, otherwise a short reason. */
    fun download(context: Context, onBytes: (Long) -> Unit): String? {
        val abi = abi ?: return "speech engine not available for this TV"
        val dir = directory(context, abi).apply { mkdirs() }
        var done = 0L
        for (part in parts.getValue(abi)) {
            val file = File(dir, part.name)
            if (file.length() != part.size) fetch(part, file) { onBytes(done + it) }?.let { return it }
            done += part.size
        }
        return null
    }

    fun delete(context: Context) {
        File(context.filesDir, "audiosync/runtime").deleteRecursively()
    }

    /** Called by the sherpa-onnx classes before their first native call. Only reached once [isReady]. */
    @Synchronized
    fun load() {
        if (loaded) return
        val context = checkNotNull(appContext) { "speech engine not downloaded" }
        val abi = checkNotNull(abi) { "speech engine not available for this TV" }
        val dir = directory(context, abi)
        parts.getValue(abi).forEach { System.load(File(dir, it.name).absolutePath) }
        loaded = true
    }

    private fun fetch(part: Part, target: File, onBytes: (Long) -> Unit): String? {
        val partial = File(target.path + ".part")
        var connection: HttpURLConnection? = null
        return try {
            var location = URL(SOURCE)
            var redirects = 0
            // GitHub answers with a redirect to its file host; follow it by hand, asking for the same range.
            while (true) {
                val current = (location.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("Range", "bytes=${part.offset}-${part.offset + part.stored - 1}")
                }
                connection = current
                if (current.responseCode !in 300..399) break
                if (++redirects > 5) return "too many redirects"
                location = URL(location, current.getHeaderField("Location") ?: return "missing redirect location")
                current.disconnect()
            }
            val response = checkNotNull(connection)
            val raw = when (response.responseCode) {
                206 -> response.inputStream
                200 -> response.inputStream.also { skipFully(it, part.offset) } // a host that ignores ranges
                else -> return "HTTP ${response.responseCode}"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            InflaterInputStream(BoundedStream(raw, part.stored), Inflater(true), 64 * 1024).use { input ->
                FileOutputStream(partial).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        written += n
                        onBytes(written)
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != part.size || sha != part.sha256) return "speech engine file did not match"
            if (!partial.renameTo(target)) return "could not save the speech engine"
            null
        } catch (failure: Exception) {
            failure.message ?: failure.javaClass.simpleName
        } finally {
            partial.delete()
            connection?.disconnect()
        }
    }

    private fun skipFully(input: java.io.InputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped <= 0) { if (input.read() < 0) throw java.io.EOFException(); left-- } else left -= skipped
        }
    }

    /** Stops reading after [limit] bytes, so a whole-file answer is not read to the end. */
    private class BoundedStream(private val input: java.io.InputStream, private var limit: Long) : java.io.FilterInputStream(input) {
        override fun read(): Int = if (limit <= 0) -1 else input.read().also { if (it >= 0) limit-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (limit <= 0) return -1
            val n = input.read(b, off, minOf(len.toLong(), limit).toInt())
            if (n > 0) limit -= n
            return n
        }
    }
}
