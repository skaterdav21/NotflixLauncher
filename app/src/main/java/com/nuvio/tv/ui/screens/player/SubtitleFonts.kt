package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.graphics.Typeface
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

internal const val MaxSubtitleFontBytes = 10 * 1024 * 1024

data class SubtitleFont(
    val id: String,
    val name: String,
    val familyName: String = name
)

object SubtitleFonts {
    private val FONT_ID_REGEX = Regex("""custom-[a-f0-9-]{36}(\.(ttf|otf))?""")
    private const val INDEX_FILE = "fonts.json"

    fun fontDir(context: Context): File = File(context.filesDir, "subtitle-fonts")

    fun externalDropDir(context: Context): File? = context.getExternalFilesDir("subtitle-fonts")

    fun installed(context: Context): List<SubtitleFont> = installedInDir(fontDir(context))

    internal fun installedInDir(dir: File): List<SubtitleFont> = runCatching {
        val indexFile = File(dir, INDEX_FILE)
        if (!indexFile.isFile || indexFile.length() > MaxSubtitleFontBytes) return emptyList()
        val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val name = obj.optString("name")
                val family = obj.optString("familyName").ifBlank { name }
                if (id.matches(FONT_ID_REGEX) && name.isNotBlank() && File(dir, id).isFile) {
                    add(SubtitleFont(id = id, name = name, familyName = family))
                }
            }
        }
    }.getOrDefault(emptyList())

    fun import(context: Context, name: String, bytes: ByteArray): SubtitleFont =
        importIntoDir(fontDir(context), name, bytes, validateTypeface = true)

    internal fun importIntoDir(
        dir: File,
        name: String,
        bytes: ByteArray,
        validateTypeface: Boolean = false
    ): SubtitleFont {
        require(isSupportedSubtitleFont(name, bytes)) { "Unsupported font file" }
        val ext = name.substringAfterLast('.', "ttf").lowercase()
        val existing = installedInDir(dir)
        existing.firstOrNull { File(dir, it.id).takeIf(File::isFile)?.readBytes()?.contentEquals(bytes) == true }
            ?.let { return it }

        val cleanName = name.substringBeforeLast('.').trim().ifBlank { "Custom Font" }.take(80)
        val familyName = extractFontFamilyName(bytes)?.takeIf { it.isNotBlank() } ?: cleanName
        val id = "custom-${UUID.randomUUID()}.$ext"
        dir.mkdirs()
        val target = File(dir, id)
        writeAtomically(target, bytes)
        try {
            if (validateTypeface) {
                requireNotNull(Typeface.createFromFile(target))
            }
            val font = SubtitleFont(id = id, name = cleanName, familyName = familyName)
            saveIndex(dir, existing + font)
            return font
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    fun remove(context: Context, id: String) = removeFromDir(fontDir(context), id)

    internal fun removeFromDir(dir: File, id: String) {
        if (!id.matches(FONT_ID_REGEX)) return
        val remaining = installedInDir(dir).filterNot { it.id == id }
        saveIndex(dir, remaining)
        File(dir, id).delete()
    }

    fun importFromExternalFolder(context: Context): List<SubtitleFont> {
        val dropDir = externalDropDir(context) ?: return emptyList()
        dropDir.mkdirs()
        val files = dropDir.listFiles { f ->
            f.isFile && f.extension.lowercase() in setOf("ttf", "otf") && f.length() in 12..MaxSubtitleFontBytes
        }.orEmpty()
        return files.mapNotNull { file ->
            runCatching { import(context, file.name, file.readBytes()) }.getOrNull()
        }
    }

    fun loadTypeface(context: Context, customFontId: String?, bold: Boolean): Typeface {
        if (!customFontId.isNullOrBlank() && customFontId.matches(FONT_ID_REGEX)) {
            val file = File(fontDir(context), customFontId)
            if (file.isFile) {
                val base = runCatching { Typeface.createFromFile(file) }.getOrNull()
                if (base != null) {
                    return if (bold) Typeface.create(base, Typeface.BOLD) else base
                }
            }
        }
        return if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun mpvFontConfig(context: Context, customFontId: String?): Pair<String, String>? {
        if (customFontId.isNullOrBlank() || !customFontId.matches(FONT_ID_REGEX)) return null
        val dir = fontDir(context)
        val entry = installedInDir(dir).firstOrNull { it.id == customFontId } ?: return null
        if (!File(dir, entry.id).isFile) return null
        return dir.absolutePath to entry.familyName
    }

    private fun saveIndex(dir: File, fonts: List<SubtitleFont>) {
        val arr = JSONArray()
        fonts.forEach { font ->
            arr.put(
                JSONObject()
                    .put("id", font.id)
                    .put("name", font.name)
                    .put("familyName", font.familyName)
            )
        }
        dir.mkdirs()
        writeAtomically(File(dir, INDEX_FILE), arr.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.path + ".tmp")
        tmp.writeBytes(bytes)
        check(tmp.renameTo(target) || (target.delete() && tmp.renameTo(target)))
    }
}

internal fun isSupportedSubtitleFont(name: String, bytes: ByteArray): Boolean {
    if (name.substringAfterLast('.', "").lowercase() !in setOf("ttf", "otf")) return false
    if (bytes.size !in 12..MaxSubtitleFontBytes) return false
    val sig = bytes.take(4).map { it.toInt() and 0xFF }
    val isTrueType = sig == listOf(0, 1, 0, 0)
    val isOpenType = bytes[0] == 'O'.code.toByte() && bytes[1] == 'T'.code.toByte() &&
        bytes[2] == 'T'.code.toByte() && bytes[3] == 'O'.code.toByte()
    if (!isTrueType && !isOpenType) return false
    val tables = uint16(bytes, 4)
    if (tables == 0 || 12L + tables * 16L > bytes.size) return false
    return (0 until tables).all { i ->
        val offset = 12 + i * 16
        val start = uint32(bytes, offset + 8)
        val length = uint32(bytes, offset + 12)
        start <= bytes.size && length <= bytes.size - start
    }
}

/** Extracts the Font Family Name (Name ID 1) from an SFNT/OTTO `name` table for MPV/libass. */
internal fun extractFontFamilyName(bytes: ByteArray): String? {
    if (bytes.size < 12) return null
    val numTables = uint16(bytes, 4)
    if (12L + numTables * 16L > bytes.size) return null
    var nameOffset = -1L
    var nameLength = -1L
    for (i in 0 until numTables) {
        val off = 12 + i * 16
        if (bytes[off] == 'n'.code.toByte() && bytes[off + 1] == 'a'.code.toByte() &&
            bytes[off + 2] == 'm'.code.toByte() && bytes[off + 3] == 'e'.code.toByte()
        ) {
            nameOffset = uint32(bytes, off + 8)
            nameLength = uint32(bytes, off + 12)
            break
        }
    }
    if (nameOffset < 0 || nameLength < 6 || nameOffset + nameLength > bytes.size) return null
    val base = nameOffset.toInt()
    val count = uint16(bytes, base + 2)
    val stringStorage = base + uint16(bytes, base + 4)
    var fallback: String? = null
    for (i in 0 until count) {
        val rec = base + 6 + i * 12
        if (rec + 12 > bytes.size) break
        val platformId = uint16(bytes, rec)
        val nameId = uint16(bytes, rec + 6)
        if (nameId != 1) continue
        val strLen = uint16(bytes, rec + 8)
        val strOff = stringStorage + uint16(bytes, rec + 10)
        if (strLen <= 0 || strOff < 0 || strOff + strLen > bytes.size) continue
        val decoded = when (platformId) {
            0, 3 -> String(bytes, strOff, strLen, Charsets.UTF_16BE).trim()
            1 -> String(bytes, strOff, strLen, Charsets.ISO_8859_1).trim()
            else -> null
        }?.takeIf { it.isNotBlank() } ?: continue
        if (platformId == 3) return decoded
        if (fallback == null) fallback = decoded
    }
    return fallback
}

private fun uint16(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

private fun uint32(bytes: ByteArray, offset: Int): Long =
    (0..3).fold(0L) { acc, i -> (acc shl 8) or (bytes[offset + i].toLong() and 0xFF) }

@Composable
internal fun rememberTvSubtitleFontImporter(
    onResult: (Result<SubtitleFont>) -> Unit,
    onPickerUnavailable: () -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestResult = rememberUpdatedState(onResult)
    val latestUnavailable = rememberUpdatedState(onPickerUnavailable)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val resolver = context.contentResolver
                        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        } ?: error("Missing font name")
                        val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
                            val out = ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                require(out.size() + n <= MaxSubtitleFontBytes) { "Font exceeds 10 MB limit" }
                                out.write(buf, 0, n)
                            }
                            out.toByteArray()
                        }
                        SubtitleFonts.import(context, name, bytes)
                    }
                }
                latestResult.value(result)
            }
        }
    }
    return {
        runCatching { launcher.launch(arrayOf("*/*")) }
            .onFailure { latestUnavailable.value() }
    }
}
