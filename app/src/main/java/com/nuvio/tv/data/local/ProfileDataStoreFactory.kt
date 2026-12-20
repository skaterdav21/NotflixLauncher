package com.nuvio.tv.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.domain.model.AppearanceContext
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import java.io.File
import java.io.IOException
import okio.buffer
import okio.sink

private class ScopedDataStore(
    val store: DataStore<Preferences>,
    val scope: CoroutineScope,
    val job: Job
)

internal val discoverLocationMigration = object : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        legacySearchDiscoverEnabledKey in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        val mutable = currentData.toMutablePreferences()
        val legacy = mutable[legacySearchDiscoverEnabledKey]
        if (legacy != null && mutable[discoverLocationKey] == null) {
            val rememberedLocation = mutable[lastNonOffDiscoverLocationKey]?.let {
                runCatching { DiscoverLocation.valueOf(it) }.getOrNull()
            }?.takeIf { it != DiscoverLocation.OFF }
            val resolved = if (legacy && rememberedLocation != null) {
                rememberedLocation
            } else {
                DiscoverLocation.fromLegacySearchDiscoverEnabled(legacy)
            }
            mutable[discoverLocationKey] = resolved.name
        }
        mutable.remove(legacySearchDiscoverEnabledKey)
        return mutable.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

@Singleton
class ProfileDataStoreFactory @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val cache = ConcurrentHashMap<String, ScopedDataStore>()
    private val deletedProfileIds = ConcurrentHashMap.newKeySet<Int>()
    private val lock = Any()
    // Only the Notflix feature uses this barrier. DataStore/shadow-copy jobs never
    // acquire it, so cancelling and joining those jobs cannot deadlock against it.
    private val appearanceMutex = Mutex()
    private val appearanceGenerations = mutableMapOf<Int, Long>()
    private val appearanceBlocked = mutableSetOf<Int>()
    private var appearanceResetting = false
    private var nextAppearanceGeneration = 0L
    private val _appearanceRevision = MutableStateFlow(0L)
    internal val appearanceRevision = _appearanceRevision.asStateFlow()
    private val _profileDataRevision = MutableStateFlow(0L)
    internal val profileDataRevision = _profileDataRevision.asStateFlow()

    private fun appearanceMarker(id: Int) =
        File(context.filesDir, "datastore/${appearanceFileName(id)}.retired")

    private fun appearanceFileName(id: Int) =
        if (id == 1) NotflixAppearanceStore.FEATURE else "${NotflixAppearanceStore.FEATURE}_p$id"

    internal fun appearanceContext(id: Int): AppearanceContext? = synchronized(lock) {
        if (id !in 1..6 || appearanceResetting || id in appearanceBlocked ||
            id in deletedProfileIds || appearanceMarker(id).exists()) return@synchronized null
        AppearanceContext(id, appearanceGenerations.getOrPut(id) { ++nextAppearanceGeneration })
    }

    internal fun isAppearanceContextCurrent(value: AppearanceContext): Boolean =
        appearanceContext(value.profileId) == value

    internal suspend fun <T> withAppearanceContext(value: AppearanceContext, action: suspend () -> T): T =
        appearanceMutex.withLock {
            if (!isAppearanceContextCurrent(value)) throw IOException("Retired appearance context")
            action()
        }

    /** Before publishing a newly allocated id; never called for an ordinary UI restart. */
    suspend fun prepareAppearanceProfile(id: Int) {
        appearanceMutex.withLock { retireAppearanceLocked(id, enableAfter = true) }
    }

    suspend fun retireAppearanceProfile(id: Int) {
        appearanceMutex.withLock { retireAppearanceLocked(id, enableAfter = false) }
    }

    suspend fun beginAppearanceAccountReset() {
        appearanceMutex.withLock {
            synchronized(lock) {
                appearanceResetting = true
                appearanceGenerations.clear()
                _appearanceRevision.value++
            }
            (1..6).forEach {
                retireAppearanceLocked(it, enableAfter = false)
                currentCoroutineContext().ensureActive()
            }
        }
    }

    suspend fun finishAppearanceAccountReset() {
        appearanceMutex.withLock {
            // A second targeted pass also catches a failed first removal. Failed ids
            // remain quarantined; Nuvio's reset and error handling stay independent.
            (1..6).forEach { retireAppearanceLocked(it, enableAfter = true) }
            synchronized(lock) {
                appearanceResetting = false
                _appearanceRevision.value++
            }
        }
    }

    // Once removed from cache, cancellation must not abandon an unjoined job:
    // the next pass would otherwise see no owner while shadow IO is still alive.
    private suspend fun retireAppearanceLocked(id: Int, enableAfter: Boolean) = withContext(NonCancellable + Dispatchers.IO) {
        if (id !in 1..6) return@withContext
        val name = appearanceFileName(id)
        val scoped = synchronized(lock) {
            appearanceBlocked.add(id)
            appearanceGenerations.remove(id)
            _appearanceRevision.value++
            cache.remove(name)
        }
        val marker = appearanceMarker(id)
        // Survives process death if removal fails. Never a credential/account id.
        val markerWritten = runCatching {
            marker.parentFile?.mkdirs()
            marker.writeText("retired")
        }.isSuccess
        scoped?.job?.cancel()
        scoped?.job?.join()
        val removed = runCatching {
            listOf("$name.preferences_pb", "$name.preferences_pb.bak").forEach { leaf ->
                val file = File(context.filesDir, "datastore/$leaf")
                if (file.exists() && !file.delete()) throw IOException("Cannot retire $leaf")
            }
        }.isSuccess
        val enabled = enableAfter && removed && runCatching { !marker.exists() || marker.delete() }.getOrDefault(false)
        synchronized(lock) {
            if (enabled) appearanceBlocked.remove(id)
            _appearanceRevision.value++
        }
        if (!removed || (enableAfter && !enabled) || (!markerWritten && !enableAfter)) {
            Log.w("ProfileDataStoreFactory", "Notflix appearance retirement incomplete for profile $id; access remains blocked")
        }
    }
    private val retainedStandaloneDataStoreNames = setOf(
        "app_onboarding",
        "auth_session_notice_store",
        "debug_settings",
        "device_local_player_prefs",
        "profile_lock_state",
        "profile_settings",
        "sentry_settings",
        "torrent_settings",
        "tv_channel_prefs"
    )
    private val localOnlyNonSyncedFeatureNames = setOf(
        PlayerSettingsDataStore.DIAGNOSTICS_FEATURE
    )

    /** Set of DataStore file names that were reset due to corruption during this session. */
    val corruptedFileNames: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val sharingStores = ConcurrentHashMap<String, DataStore<Preferences>>()
    private val sharingLocks = ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    fun get(profileId: Int, featureName: String): DataStore<Preferences> = sharingStores.getOrPut("$featureName:$profileId") {
        com.nuvio.tv.settings.sharing.SharingScopedStore(getRaw(profileId, featureName), { getShared(featureName) },
            profileId, "profile:$featureName", sharingLocks.getOrPut(featureName) { kotlinx.coroutines.sync.Mutex() })
    }

    internal fun getShared(featureName:String):DataStore<Preferences> = synchronized(lock) {
        val fileName="${featureName}_shared"
        cache[fileName]?.store ?: createAndCache(fileName).store
    }

    internal fun getRaw(profileId: Int, featureName: String): DataStore<Preferences> {
        val fileName = if (profileId == 1) featureName else "${featureName}_p$profileId"
        synchronized(lock) {
            if (featureName == NotflixAppearanceStore.FEATURE && appearanceContext(profileId) == null) {
                throw IOException("Notflix appearance is unavailable for this profile")
            }
            cache[fileName]?.let { return it.store }
            return createAndCache(fileName).store
        }
    }

    suspend fun clearProfile(profileId: Int) {
        if (profileId == 1) return
        retireAppearanceProfile(profileId)
        deletedProfileIds.add(profileId)
        if(com.nuvio.tv.settings.sharing.SharingPolicy.initialized) {
            val rules=com.nuvio.tv.settings.sharing.SharingPolicy.current
            val next=rules.withoutProfile(profileId)
            if(next.encode()!=rules.encode()) com.nuvio.tv.settings.sharing.SharingPolicy.save(next,rules.revision)
        }
        sharingStores.keys.removeAll { it.endsWith(":$profileId") }
        val suffix = "_p$profileId"
        val keysToRemove = synchronized(lock) {
            cache.keys.filter { it.endsWith(suffix) }
        }
        for (key in keysToRemove) {
            val scoped = synchronized(lock) { cache[key] } ?: continue
            runCatching { scoped.store.edit { it.clear() } }
            // Cancel the scope so DataStore releases the file from its active-files
            // registry. Keep the entry in `cache` until `job.join()` finishes so no
            // concurrent `get()` can create a second DataStore for the same path.
            withContext(NonCancellable) {
                scoped.job.cancel()
                scoped.job.join()
                synchronized(lock) {
                    if (cache[key] === scoped) {
                        cache.remove(key)
                    }
                }
            }
        }
        synchronized(lock) { _profileDataRevision.value++ }
    }

    suspend fun clearProfileScopedData() = withContext(Dispatchers.IO) {
        val cachedStores = synchronized(lock) { cache.toMap() }
        cachedStores.values.forEach { scoped ->
            runCatching { scoped.store.edit { it.clear() } }
        }
        sharingStores.clear()
        deletedProfileIds.clear()
        corruptedFileNames.clear()
        synchronized(lock) { _profileDataRevision.value++ }

        val cachedFileNames = cachedStores.keys.mapTo(mutableSetOf()) { "$it.preferences_pb" }
        val dataStoreDir = File(context.filesDir, "datastore")
        if (!dataStoreDir.exists()) return@withContext
        dataStoreDir.listFiles()?.forEach { file ->
            if (file.name !in cachedFileNames && isProfileScopedDataStoreFile(file.name)) {
                file.delete()
            }
        }
    }

    fun isProfileDeleted(profileId: Int): Boolean = profileId in deletedProfileIds

    fun markProfileCreated(profileId: Int) {
        deletedProfileIds.remove(profileId)
        synchronized(lock) { _appearanceRevision.value++ }
    }

    private fun isProfileScopedDataStoreFile(fileName: String): Boolean {
        if (!fileName.endsWith(".preferences_pb")) return false
        val dataStoreName = fileName.removeSuffix(".preferences_pb")
        return dataStoreName !in retainedStandaloneDataStoreNames
    }

    private fun isLocalOnlyNonSyncedDataStore(fileName: String): Boolean =
        localOnlyNonSyncedFeatureNames.any { feature ->
            fileName == feature || fileName.startsWith("${feature}_p")
        }

    private fun createAndCache(fileName: String): ScopedDataStore {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.IO + job)
        val migrations = if (fileName == "layout_settings" || fileName.startsWith("layout_settings_p")) {
            listOf(discoverLocationMigration)
        } else {
            emptyList()
        }
        // Ensure the datastore directory exists — prevents ENOENT on first read
        // when a profile-scoped file hasn't been created yet.
        val dataStoreDir = File(context.filesDir, "datastore")
        if (!dataStoreDir.exists()) {
            dataStoreDir.mkdirs()
        }
        // DataStore 1.1.x (okio-based) can throw FileNotFoundException if the file
        // doesn't exist yet and a race condition occurs. Pre-create an empty file
        // to avoid this edge case (DataStore will overwrite on first write).
        val targetFile = File(dataStoreDir, "$fileName.preferences_pb")
        if (!targetFile.exists()) {
            try { targetFile.createNewFile() } catch (_: Exception) { }
        }
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { ex ->
                Log.e("ProfileDataStoreFactory", "DataStore corrupted ($fileName): ${ex.message} — attempting shadow copy recovery")
                val recovered = recoverFromShadowCopy(fileName)
                if (recovered != null) {
                    Log.i("ProfileDataStoreFactory", "DataStore recovered from shadow copy ($fileName)")
                    recovered
                } else {
                    Log.e("ProfileDataStoreFactory", "DataStore shadow copy unavailable ($fileName) — resetting to empty preferences")
                    if (!isLocalOnlyNonSyncedDataStore(fileName)) {
                        corruptedFileNames.add(fileName)
                    }
                    emptyPreferences()
                }
            },
            scope = scope,
            migrations = migrations,
            produceFile = { context.preferencesDataStoreFile(fileName) }
        )

        // Wrap store to persist a shadow copy after each successful read.
        // The shadow copy is written once on first data emission (app start),
        // ensuring a consistent backup exists before any corruption can occur.
        val wrappedStore = ShadowCopyDataStore(store, fileName, scope, this)

        val scoped = ScopedDataStore(wrappedStore, scope, job)
        cache[fileName] = scoped
        return scoped
    }

    internal suspend fun writeShadowCopy(fileName: String, preferences: Preferences) {
        val backupFile = File(File(context.filesDir, "datastore"), "$fileName.preferences_pb.bak")
        try {
            // Opening DataStore's file for a copy can block its atomic replacement on Windows.
            backupFile.sink().buffer().use { sink ->
                androidx.datastore.preferences.core.PreferencesSerializer.writeTo(preferences, sink)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("ProfileDataStoreFactory", "Failed to write shadow copy for $fileName: ${e.message}")
        }
    }

    private fun recoverFromShadowCopy(fileName: String): Preferences? {
        val backupFile = File(File(context.filesDir, "datastore"), "$fileName.preferences_pb.bak")
        if (!backupFile.exists() || backupFile.length() == 0L) return null
        return try {
            val source = backupFile.inputStream().use { input ->
                okio.Buffer().apply { readFrom(input) }
            }
            val preferences = kotlinx.coroutines.runBlocking {
                androidx.datastore.preferences.core.PreferencesSerializer.readFrom(source)
            }
            Log.i("ProfileDataStoreFactory", "Parsed shadow copy for $fileName (${preferences.asMap().size} keys)")
            preferences
        } catch (e: Exception) {
            Log.w("ProfileDataStoreFactory", "Shadow copy recovery failed for $fileName: ${e.message}")
            null
        }
    }
}


/**
 * Thin wrapper around a DataStore that writes a shadow copy of the underlying
 * preferences file after the first successful read and after each edit.
 * This ensures a known-good backup exists for corruption recovery.
 */
private class ShadowCopyDataStore(
    private val delegate: DataStore<Preferences>,
    private val fileName: String,
    private val scope: CoroutineScope,
    private val factory: ProfileDataStoreFactory
) : DataStore<Preferences> {

    private val shadowMutex = Mutex()

    @Volatile
    private var shadowWritten = false
    private val shadowCopyInFlight = AtomicBoolean(false)

    override val data: kotlinx.coroutines.flow.Flow<Preferences>
        get() = delegate.data.also {
            if (!shadowWritten && shadowCopyInFlight.compareAndSet(false, true)) {
                scope.launch(Dispatchers.IO) {
                    try {
                        val prefs = delegate.data.first()
                        if (prefs != emptyPreferences()) {
                            persistShadowCopy()
                        }
                    } catch (_: Exception) {
                    } finally {
                        if (!shadowWritten) {
                            shadowCopyInFlight.set(false)
                        }
                    }
                }
            }
        }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val result = delegate.updateData(transform)
        scope.launch(Dispatchers.IO) {
            try {
                persistShadowCopy()
            } catch (_: Exception) { }
        }
        return result
    }

    private suspend fun persistShadowCopy() = shadowMutex.withLock {
        // Read after taking the lock so a late backup job cannot restore an older snapshot.
        factory.writeShadowCopy(fileName, delegate.data.first())
        shadowWritten = true
    }
}
