package com.nuvio.tv.core.downloads

import android.content.Context
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.domain.repository.SubtitleRepository
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.livetv.record.SmbClient
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface DownloadSubtitlesEntryPoint {
    fun subtitleRepository(): SubtitleRepository
    fun playerSettings(): PlayerSettingsDataStore
}

/**
 * Subtitles kept beside a download, so they are there when the video plays, with or without a
 * connection.
 *
 * Each is a small file named after the video — `Show - S01E02.en.srt` — in the same place as the
 * video: the download folder on this device, or the NuvioDownloads folder on the share. Only the
 * viewer's preferred language is kept (English when there is no match), a couple of variants at
 * most, because every addon's whole list would be dozens of files nobody will read.
 */
internal object DownloadSubtitles {

    private const val MAX_KEPT = 2
    private const val MAX_BYTES = 2L * 1024 * 1024
    private val extensions = setOf("srt", "vtt", "ass", "ssa")

    /** Fetches and stores subtitles for a finished download. Best effort: returns how many were kept. */
    suspend fun save(context: Context, request: VodDownloads.Request, filename: String, destinationId: String): Int {
        val contentId = request.contentId?.takeIf { it.isNotBlank() } ?: return 0
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext, DownloadSubtitlesEntryPoint::class.java
        )
        val preferred = runCatching { entry.playerSettings().playerSettings.first().subtitleStyle.preferredLanguage }
            .getOrNull()?.takeIf { it.isNotBlank() && it != "none" } ?: "en"
        val videoId = if (request.season != null && request.episode != null) {
            "$contentId:${request.season}:${request.episode}"
        } else null
        val found = withTimeoutOrNull(30_000) {
            runCatching {
                entry.subtitleRepository().getSubtitles(
                    type = request.contentType ?: if (videoId != null) "series" else "movie",
                    id = contentId,
                    videoId = videoId,
                    filename = filename
                )
            }.getOrNull()
        }.orEmpty()
        if (found.isEmpty()) return 0

        fun matches(subtitle: Subtitle, language: String) =
            subtitle.lang.equals(language, ignoreCase = true) ||
                subtitle.lang.take(2).equals(language.take(2), ignoreCase = true)
        val chosen = found.filter { matches(it, preferred) }.ifEmpty { found.filter { matches(it, "en") } }
            .filter { it.url.startsWith("http", ignoreCase = true) }
            .take(MAX_KEPT)

        val base = filename.substringBeforeLast('.', filename)
        val choice = RecordingStorage.choices(context).firstOrNull { it.id == destinationId }
        var kept = 0
        chosen.forEachIndexed { index, subtitle ->
            val bytes = download(subtitle) ?: return@forEachIndexed
            val ext = subtitle.url.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT)
                .takeIf { it in extensions } ?: "srt"
            val lang = subtitle.lang.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9-]"), "").ifBlank { "und" }
            val suffix = if (index == 0) lang else "$lang${index + 1}"
            val name = "$base.$suffix.$ext"
            val saved = runCatching {
                if (choice != null && choice.isSmb) {
                    val config = RecordingStorage.smbConfig(context) ?: return@runCatching false
                    val staging = File(context.cacheDir, "vod-download-staging").apply { mkdirs() }
                    val temp = File(staging, name)
                    temp.writeBytes(bytes)
                    try {
                        SmbClient.upload(config, temp, "NuvioDownloads/$name")
                    } finally {
                        temp.delete()
                    }
                    true
                } else {
                    val root = File((choice?.dir?.parentFile) ?: context.filesDir, "downloads")
                    root.mkdirs()
                    File(root, name).writeBytes(bytes)
                    true
                }
            }.getOrDefault(false)
            if (saved) kept++
        }
        return kept
    }

    /** The subtitles stored beside [item], as files the player can open. Blocking: call off the main thread. */
    fun load(context: Context, item: VodDownloads.Item): List<Subtitle> {
        val base = item.filename.substringBeforeLast('.', item.filename)
        val names = mutableListOf<String>()
        val deviceRoot = File(context.filesDir.parentFile ?: context.filesDir, "downloads")
        val result = mutableListOf<Subtitle>()

        fun add(file: File) {
            val lang = file.name.removePrefix("$base.").substringBeforeLast('.').filter { it.isLetter() || it == '-' }
                .ifBlank { "und" }
            result += Subtitle(
                id = "download-${file.name}",
                url = android.net.Uri.fromFile(file).toString(),
                lang = lang,
                addonName = "Downloaded",
                addonLogo = null
            )
        }

        fun sidecarsIn(dir: File) = dir.listFiles().orEmpty().filter { isSidecar(it.name, base) }

        val choices = RecordingStorage.choices(context)
        val destination = choices.firstOrNull { it.id == item.destinationId }
        sidecarsIn(deviceRoot).forEach(::add)
        if (result.isEmpty() && destination != null) {
            if (destination.isSmb) {
                val config = RecordingStorage.smbConfig(context)
                if (config != null) {
                    val cache = File(context.cacheDir, "download-subs").apply { mkdirs() }
                    runCatching {
                        SmbClient.file(config, "NuvioDownloads").listFiles().orEmpty()
                            .filter { isSidecar(it.name, base) }
                            .forEach { remote ->
                                val local = File(cache, remote.name)
                                SmbClient.openInputStream(config, "NuvioDownloads/${remote.name}")?.use { input ->
                                    local.outputStream().use { input.copyTo(it) }
                                }
                                if (local.isFile) add(local)
                            }
                    }
                }
            } else {
                sidecarsIn(File(destination.dir.parentFile ?: context.filesDir, "downloads")).forEach(::add)
            }
        }
        return result
    }

    /** Removes the subtitles that belong to a download being deleted. Best effort. */
    fun delete(context: Context, item: VodDownloads.Item) {
        val base = item.filename.substringBeforeLast('.', item.filename)
        runCatching {
            File(context.filesDir.parentFile ?: context.filesDir, "downloads")
                .listFiles().orEmpty().filter { isSidecar(it.name, base) }.forEach { it.delete() }
            File(context.cacheDir, "download-subs")
                .listFiles().orEmpty().filter { isSidecar(it.name, base) }.forEach { it.delete() }
        }
        val destination = RecordingStorage.choices(context).firstOrNull { it.id == item.destinationId } ?: return
        runCatching {
            if (destination.isSmb) {
                val config = RecordingStorage.smbConfig(context) ?: return
                SmbClient.file(config, "NuvioDownloads").listFiles().orEmpty()
                    .filter { isSidecar(it.name, base) }
                    .forEach { SmbClient.delete(config, "NuvioDownloads/${it.name}") }
            } else {
                File(destination.dir.parentFile ?: context.filesDir, "downloads")
                    .listFiles().orEmpty().filter { isSidecar(it.name, base) }.forEach { it.delete() }
            }
        }
    }

    private fun isSidecar(name: String, base: String): Boolean =
        name.startsWith("$base.") && name.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions

    private suspend fun download(subtitle: Subtitle): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(subtitle.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            subtitle.headers?.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            try {
                if (connection.responseCode !in 200..299) return@runCatching null
                val bytes = connection.inputStream.use { it.readBytes() }
                bytes.takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}
