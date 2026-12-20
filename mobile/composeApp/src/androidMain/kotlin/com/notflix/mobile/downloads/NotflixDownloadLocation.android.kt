package com.notflix.mobile.downloads

import android.content.Context
import android.os.Environment
import android.os.StatFs
import java.io.File

internal actual object NotflixDownloadLocation {
    private const val PREFS_NAME = "notflix_download_location"
    private const val KEY_SELECTED_ID = "selected_location_id"
    private const val INTERNAL_ID = "internal"

    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun availableLocations(): List<DownloadStorageOption> {
        val context = appContext ?: return emptyList()
        val result = mutableListOf<DownloadStorageOption>()

        val internalDir = File(context.filesDir, "downloads").apply { mkdirs() }
        val (intFree, intTotal) = statBytes(internalDir)
        result += DownloadStorageOption(
            id = INTERNAL_ID,
            isRemovable = false,
            path = internalDir.absolutePath,
            freeBytes = intFree,
            totalBytes = intTotal,
        )

        val externalDirs = runCatching { context.getExternalFilesDirs(Environment.DIRECTORY_MOVIES) }
            .getOrNull()
            .orEmpty()
            .filterNotNull()

        externalDirs.forEachIndexed { index, baseDir ->
            val mounted = runCatching { Environment.getExternalStorageState(baseDir) == Environment.MEDIA_MOUNTED }
                .getOrDefault(false)
            if (!mounted) return@forEachIndexed
            val isRemovable = runCatching { Environment.isExternalStorageRemovable(baseDir) }
                .getOrDefault(index > 0)
            if (!isRemovable) return@forEachIndexed

            val targetDir = File(baseDir, "downloads").apply { mkdirs() }
            if (!targetDir.exists() || !targetDir.canWrite()) return@forEachIndexed
            val (free, total) = statBytes(targetDir)
            result += DownloadStorageOption(
                id = targetDir.absolutePath,
                isRemovable = true,
                path = targetDir.absolutePath,
                freeBytes = free,
                totalBytes = total,
            )
        }

        return result
    }

    actual fun selectedLocationId(): String {
        val context = appContext ?: return INTERNAL_ID
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_ID, INTERNAL_ID)
            ?.trim()
            .orEmpty()
        if (stored.isBlank() || stored == INTERNAL_ID) return INTERNAL_ID
        val available = availableLocations()
        return if (available.any { it.id == stored }) stored else INTERNAL_ID
    }

    actual fun selectLocation(id: String) {
        val context = appContext ?: return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_ID, id.ifBlank { INTERNAL_ID })
            .apply()
    }

    fun activeDownloadsDir(context: Context): File {
        initialize(context)
        val selected = selectedLocationId()
        if (selected != INTERNAL_ID) {
            val candidate = File(selected)
            if ((candidate.exists() || candidate.mkdirs()) && candidate.canWrite()) {
                return candidate
            }
        }
        return File(context.filesDir, "downloads").apply { mkdirs() }
    }

    fun allKnownDownloadDirs(context: Context): List<File> {
        initialize(context)
        val dirs = linkedSetOf<File>()
        dirs += File(context.filesDir, "downloads")
        runCatching { context.getExternalFilesDirs(Environment.DIRECTORY_MOVIES) }
            .getOrNull()
            .orEmpty()
            .filterNotNull()
            .forEach { baseDir ->
                dirs += File(baseDir, "downloads")
            }
        return dirs.toList()
    }

    private fun statBytes(dir: File): Pair<Long, Long> = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes to stat.totalBytes
    }.getOrDefault(0L to 0L)
}
