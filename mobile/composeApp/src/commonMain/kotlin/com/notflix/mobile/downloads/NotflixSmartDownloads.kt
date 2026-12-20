package com.notflix.mobile.downloads

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SmartDownloadsSettings(
    val enabled: Boolean = false,
    val autoDeleteWatched: Boolean = true,
    val wifiOnly: Boolean = true,
    // 0 means Unlimited; default 16 GB so episodes + next episode fit comfortably.
    val maxStorageGb: Int = 16,
) {
    val isUnlimited: Boolean get() = maxStorageGb <= 0
    val maxStorageBytes: Long
        get() = if (isUnlimited) Long.MAX_VALUE else maxStorageGb.coerceIn(4, 256) * 1024L * 1024L * 1024L
}

/**
 * Profile-scoped Smart Downloads settings & pure pruning policy for Mobile.
 * Zero background polling: triggers strictly on playback completion and new download enqueue.
 */
object NotflixSmartDownloads {
    private const val KEY_ENABLED = "smart_dl_enabled"
    private const val KEY_AUTO_DELETE = "smart_dl_auto_delete"
    private const val KEY_WIFI_ONLY = "smart_dl_wifi_only"
    private const val KEY_MAX_GB = "smart_dl_max_gb"

    private val _settings = MutableStateFlow(SmartDownloadsSettings())
    val settings: StateFlow<SmartDownloadsSettings> = _settings.asStateFlow()

    private var loadedProfileId: Int = -1

    fun ensureLoaded(profileId: Int = ProfileRepository.activeProfileId): SmartDownloadsSettings {
        if (loadedProfileId == profileId) return _settings.value
        loadedProfileId = profileId
        val parsedGb = runCatching { NotflixProfileStorage.load(profileId, KEY_MAX_GB)?.toIntOrNull() }.getOrNull()
        val loaded = SmartDownloadsSettings(
            enabled = runCatching { NotflixProfileStorage.loadBoolean(profileId, KEY_ENABLED) }.getOrNull() ?: false,
            autoDeleteWatched = runCatching { NotflixProfileStorage.loadBoolean(profileId, KEY_AUTO_DELETE) }.getOrNull() ?: true,
            wifiOnly = runCatching { NotflixProfileStorage.loadBoolean(profileId, KEY_WIFI_ONLY) }.getOrNull() ?: true,
            maxStorageGb = when {
                parsedGb == null -> 16
                parsedGb <= 0 -> 0
                else -> parsedGb.coerceIn(4, 256)
            },
        )
        _settings.value = loaded
        return loaded
    }

    fun update(profileId: Int = ProfileRepository.activeProfileId, transform: (SmartDownloadsSettings) -> SmartDownloadsSettings) {
        val next = transform(ensureLoaded(profileId))
        _settings.value = next
        runCatching {
            NotflixProfileStorage.saveBoolean(profileId, KEY_ENABLED, next.enabled)
            NotflixProfileStorage.saveBoolean(profileId, KEY_AUTO_DELETE, next.autoDeleteWatched)
            NotflixProfileStorage.saveBoolean(profileId, KEY_WIFI_ONLY, next.wifiOnly)
            NotflixProfileStorage.save(profileId, KEY_MAX_GB, next.maxStorageGb.toString())
        }
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1024L * 1024L * 1024L -> {
                val gb = (safe.toDouble() / (1024.0 * 1024.0 * 1024.0))
                val tenths = (gb * 10.0).toLong() / 10.0
                "$tenths GB"
            }
            safe >= 1024L * 1024L -> "${safe / (1024L * 1024L)} MB"
            safe >= 1024L -> "${safe / 1024L} KB"
            else -> "$safe B"
        }
    }
}
