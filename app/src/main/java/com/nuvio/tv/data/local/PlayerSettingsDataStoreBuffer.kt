package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper
import com.nuvio.tv.ui.screens.settings.MemoryBudget

suspend fun PlayerSettingsDataStore.setBufferMinBufferMs(ms: Int) {
    store().edit { prefs ->
        val isNativeMemory = isNativeMemoryActive(prefs)
        val maxLimit = if (isNativeMemory) 1_200_000 else 120_000
        val newMin = ms.coerceIn(5_000, maxLimit)
        prefs[minBufferMsKey] = newMin
        val currentMax = prefs[maxBufferMsKey] ?: BufferSettings.DEFAULT_MAX_BUFFER_MS
        if (currentMax < newMin) prefs[maxBufferMsKey] = newMin
    }
}
suspend fun PlayerSettingsDataStore.setBufferMaxBufferMs(ms: Int) {
    store().edit { prefs ->
        val isNativeMemory = isNativeMemoryActive(prefs)
        val maxLimit = if (isNativeMemory) 1_200_000 else 120_000
        val currentMin = prefs[minBufferMsKey] ?: BufferSettings.DEFAULT_MIN_BUFFER_MS
        prefs[maxBufferMsKey] = ms.coerceIn(currentMin, maxLimit)
    }
}
suspend fun PlayerSettingsDataStore.setBufferForPlaybackMs(ms: Int) { store().edit { it[bufferForPlaybackMsKey] = ms.coerceIn(1_000, 30_000) } }
suspend fun PlayerSettingsDataStore.setBufferForPlaybackAfterRebufferMs(ms: Int) { store().edit { it[bufferForPlaybackAfterRebufferMsKey] = ms.coerceIn(1_000, 60_000) } }
suspend fun PlayerSettingsDataStore.setBufferTargetSizeMb(mb: Int) { store().edit { it[targetBufferSizeMbKey] = mb.coerceAtLeast(0) } }
suspend fun PlayerSettingsDataStore.setBufferBackBufferDurationMs(ms: Int) {
    store().edit { prefs ->
        val isNativeMemory = isNativeMemoryActive(prefs)
        val maxLimit = if (isNativeMemory) 240_000 else 120_000
        prefs[backBufferDurationMsKey] = ms.coerceIn(0, maxLimit)
    }
}
suspend fun PlayerSettingsDataStore.setBufferRetainBackBufferFromKeyframe(retain: Boolean) { store().edit { it[retainBackBufferFromKeyframeKey] = retain } }
suspend fun PlayerSettingsDataStore.resetBufferSettingsToDefaults() {
    store().edit { prefs ->
        prefs.remove(adaptiveVodBufferEnabledKey)
        // Native exo installs its own buffer profile when it is turned on, so resetting to the
        // exo custom values here would leave the mode running on settings it never chose.
        val nativeEnabled = prefs[nuvioPerformanceModeEnabledKey] ?: false
        prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
        prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
        prefs[bufferForPlaybackMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS
        prefs[bufferForPlaybackAfterRebufferMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
        if (nativeEnabled) {
            val safeLimitMb = NuvioExoPlayerPerformanceHelper.getSafeNativeMemoryLimitMb(context)
            prefs[targetBufferSizeMbKey] =
                NuvioExoPlayerPerformanceHelper.DEFAULT_NUVIO_TARGET_BUFFER_MB
                    .coerceAtMost(safeLimitMb)
            prefs[backBufferDurationMsKey] =
                NuvioExoPlayerPerformanceHelper.DEFAULT_NUVIO_BACK_BUFFER_MS
            prefs[allowLargeTargetBufferKey] = false
            prefs[bufferBudgetManagedKey] = false
        } else {
            prefs[targetBufferSizeMbKey] = BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
            prefs[backBufferDurationMsKey] = BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS
            prefs[allowLargeTargetBufferKey] = false
            prefs[bufferBudgetManagedKey] = true
        }
        prefs[retainBackBufferFromKeyframeKey] = false
        // VOD cache is grouped with the playback buffer section in the UI
        // (both extend seek-back smoothness), so reset its values here too.
        prefs[vodCacheEnabledKey] = PlayerSettings.DEFAULT_VOD_CACHE_ENABLED
        prefs[vodCacheSizeModeKey] = PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MODE.name
        prefs[vodCacheSizeMbKey] = PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MB
    }
}
suspend fun PlayerSettingsDataStore.resetNetworkSettingsToDefaults() {
    store().edit { prefs ->
        prefs[useParallelConnectionsKey] = PlayerSettings.DEFAULT_USE_PARALLEL_CONNECTIONS
        prefs.remove(parallelConnectionCountKey)
        prefs[parallelChunkSizeKbKey] = PlayerSettings.DEFAULT_PARALLEL_CHUNK_SIZE_KB
        prefs.remove(parallelChunkSizeMbKey)
        prefs[enableHttp2Key] = PlayerSettings.DEFAULT_ENABLE_HTTP2
    }
}
suspend fun PlayerSettingsDataStore.setVodCacheEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[vodCacheEnabledKey] = enabled
        if (enabled) prefs[backBufferDurationMsKey] = 0
    }
}
suspend fun PlayerSettingsDataStore.setVodCacheSizeMode(mode: VodCacheSizeMode) { store().edit { it[vodCacheSizeModeKey] = mode.name } }
suspend fun PlayerSettingsDataStore.setVodCacheSizeMb(mb: Int) { store().edit { it[vodCacheSizeMbKey] = mb.coerceIn(PlayerSettings.MIN_VOD_CACHE_SIZE_MB, PlayerSettings.MAX_VOD_CACHE_SIZE_MB) } }
suspend fun PlayerSettingsDataStore.setUseParallelConnections(enabled: Boolean) { store().edit { it[useParallelConnectionsKey] = enabled } }
suspend fun PlayerSettingsDataStore.setBufferEngineEnabled(enabled: Boolean) {
    store().edit { it[bufferEngineEnabledKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setAdaptiveVodBufferEnabled(enabled: Boolean) {
    store().edit { it[adaptiveVodBufferEnabledKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setParallelNetworkEnabled(enabled: Boolean) {
    store().edit { it[parallelNetworkEnabledKey] = enabled }
}
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
suspend fun PlayerSettingsDataStore.setAllowLargeTargetBuffer(enabled: Boolean) {
    store().edit { prefs ->
        prefs[allowLargeTargetBufferKey] = enabled
        if (!enabled) {
            val isNativeMemory = isNativeMemoryActive(prefs)
            val safeLimitMb = if (isNativeMemory) {
                NuvioExoPlayerPerformanceHelper.getSafeNativeMemoryLimitMb(context)
            } else {
                val parallelNetworkEnabled = prefs[parallelNetworkEnabledKey] ?: false
                val useParallelConnections = prefs[useParallelConnectionsKey] ?: false
                val connectionCount = prefs[parallelConnectionCountKey] ?: 2
                val chunkSizeKb = prefs[parallelChunkSizeKbKey] ?: ((prefs[parallelChunkSizeMbKey] ?: 16) * 1024)
                val chunkSizeMb = Math.ceil(chunkSizeKb / 1024.0).toInt()
                val parallelOverheadMb = if (parallelNetworkEnabled && useParallelConnections) {
                    MemoryBudget.parallelOverheadMb(connectionCount, chunkSizeMb)
                } else {
                    0
                }
                MemoryBudget.maxBufferMb(parallelOverheadMb)
            }
            val currentSize = prefs[targetBufferSizeMbKey] ?: BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
            if (currentSize > safeLimitMb) {
                prefs[targetBufferSizeMbKey] = safeLimitMb
            }
        }
    }
}
suspend fun PlayerSettingsDataStore.setBufferBudgetManaged(enabled: Boolean) {
    store().edit { it[bufferBudgetManagedKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setParallelConnectionCount(count: Int) {
    store().edit { prefs ->
        val isNativeMemory = isNativeMemoryActive(prefs)
        val maxCount = if (isNativeMemory) 16 else PlayerSettings.MAX_PARALLEL_CONNECTION_COUNT
        prefs[parallelConnectionCountKey] = count.coerceIn(PlayerSettings.MIN_PARALLEL_CONNECTION_COUNT, maxCount)
    }
}
suspend fun PlayerSettingsDataStore.setParallelChunkSizeKb(kb: Int) { store().edit { prefs -> prefs[parallelChunkSizeKbKey] = kb.coerceIn(PlayerSettings.MIN_PARALLEL_CHUNK_SIZE_KB, PlayerSettings.MAX_PARALLEL_CHUNK_SIZE_KB); prefs.remove(parallelChunkSizeMbKey) } }
suspend fun PlayerSettingsDataStore.updateMemorySettings(
    targetBufferSizeMb: Int? = null,
    useParallelConnections: Boolean? = null,
    parallelConnectionCount: Int? = null,
    parallelChunkSizeKb: Int? = null
) {
    store().edit { prefs ->
        targetBufferSizeMb?.let { prefs[targetBufferSizeMbKey] = it.coerceAtLeast(0) }
        useParallelConnections?.let { prefs[useParallelConnectionsKey] = it }
        parallelConnectionCount?.let {
            val isNativeMemory = isNativeMemoryActive(prefs)
            val maxCount = if (isNativeMemory) 16 else PlayerSettings.MAX_PARALLEL_CONNECTION_COUNT
            prefs[parallelConnectionCountKey] = it.coerceIn(PlayerSettings.MIN_PARALLEL_CONNECTION_COUNT, maxCount)
        }
        parallelChunkSizeKb?.let {
            prefs[parallelChunkSizeKbKey] = it.coerceIn(PlayerSettings.MIN_PARALLEL_CHUNK_SIZE_KB, PlayerSettings.MAX_PARALLEL_CHUNK_SIZE_KB)
            prefs.remove(parallelChunkSizeMbKey)
        }
    }
}

// Nuvio ExoPlayer Performance Mode
suspend fun PlayerSettingsDataStore.setNuvioPerformanceModeEnabled(enabled: Boolean) {
    val actualEnabled = enabled && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
    store().edit { prefs ->
        prefs[nuvioPerformanceModeEnabledKey] = actualEnabled
        if (actualEnabled) {
            val safeLimitMb = NuvioExoPlayerPerformanceHelper.getSafeNativeMemoryLimitMb(context)
            prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
            prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
            prefs[bufferForPlaybackMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS
            prefs[bufferForPlaybackAfterRebufferMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            // The tier limit is the ceiling, not the value to start at, so seed the native
            // default and let it be clamped on devices whose tier sits below it.
            prefs[targetBufferSizeMbKey] =
                NuvioExoPlayerPerformanceHelper.DEFAULT_NUVIO_TARGET_BUFFER_MB
                    .coerceAtMost(safeLimitMb)
            prefs[backBufferDurationMsKey] =
                NuvioExoPlayerPerformanceHelper.DEFAULT_NUVIO_BACK_BUFFER_MS
            prefs[allowLargeTargetBufferKey] = false
            prefs[bufferBudgetManagedKey] = false
            prefs[useParallelConnectionsKey] = PlayerSettings.DEFAULT_USE_PARALLEL_CONNECTIONS
            prefs[parallelConnectionCountKey] = PlayerSettings.DEFAULT_PARALLEL_CONNECTION_COUNT
            prefs[parallelChunkSizeKbKey] = PlayerSettings.DEFAULT_PARALLEL_CHUNK_SIZE_KB
            prefs.remove(parallelChunkSizeMbKey)
        } else {
            prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
            prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
            prefs[bufferForPlaybackMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS
            prefs[bufferForPlaybackAfterRebufferMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            prefs[targetBufferSizeMbKey] = BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
            prefs[backBufferDurationMsKey] = BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS
            prefs[allowLargeTargetBufferKey] = false
            prefs[useParallelConnectionsKey] = false
            prefs[parallelConnectionCountKey] = PlayerSettings.DEFAULT_PARALLEL_CONNECTION_COUNT
            prefs[parallelChunkSizeKbKey] = PlayerSettings.DEFAULT_PARALLEL_CHUNK_SIZE_KB
            prefs.remove(parallelChunkSizeMbKey)
            prefs[bufferBudgetManagedKey] = true
        }
    }
}
internal fun PlayerSettingsDataStore.isNativeMemoryActive(prefs: androidx.datastore.preferences.core.Preferences): Boolean {
    val isEnabled = prefs[nuvioPerformanceModeEnabledKey] ?: PlayerSettings.DEFAULT_NUVIO_PERFORMANCE_MODE_ENABLED
    return isEnabled && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
}
