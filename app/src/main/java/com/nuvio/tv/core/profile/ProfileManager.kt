package com.nuvio.tv.core.profile

import android.content.Context
import android.util.Log
import com.nuvio.vpn.android.VpnPlaybackProtection
import com.nuvio.tv.R
import com.nuvio.tv.core.offline.NotflixOfflineVideos
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.watchstats.WatchStatsRepository
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.domain.model.PersistedAppearanceProfile
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.youtube.YouTubeAccountScopes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ProfileManager internal constructor(
    private val profileDataStore: ProfileDataStore,
    private val factory: ProfileDataStoreFactory,
    private val credentialStores: Set<@JvmSuppressWildcards ProfileScopedCredentialStore>,
    private val context: Context,
    private val dispatcher: CoroutineDispatcher,
    /** Live TV fork: a removed profile's Watch Stats go with it (null in tests). */
    private val watchStats: WatchStatsRepository? = null,
    private val offlineVideos: NotflixOfflineVideos? = null
) {
    @Inject
    constructor(
        profileDataStore: ProfileDataStore,
        factory: ProfileDataStoreFactory,
        credentialStores: Set<@JvmSuppressWildcards ProfileScopedCredentialStore>,
        @ApplicationContext context: Context,
        watchStats: WatchStatsRepository,
        // Default only for tests; Hilt always passes it.
        offlineVideos: NotflixOfflineVideos? = null
    ) : this(profileDataStore, factory, credentialStores, context, Dispatchers.IO, watchStats, offlineVideos)

    companion object {
        const val MAX_PROFILES = 6
    }

    /**
     * Collects the profile store, and runs a removed profile's data removal ([dispatcher] is
     * Dispatchers.IO outside tests); tests pass a test dispatcher to run it step by step.
     */
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /**
     * Held by a local delete and by a sync's [replaceAllProfiles], so neither runs inside the other. A
     * sync that listed an id mid-delete would clear its deleted mark, and the delete would then unlist it:
     * an unlisted, unmarked id whose in-flight writes recreate its files for the next profile to reuse it.
     */
    private val profileListMutex = Mutex()

    val resolvedActiveProfileId: StateFlow<Int?> = profileDataStore.activeProfileId
        .stateIn(scope, SharingStarted.Eagerly, null)

    // Code that has only a Context (the apps row) reads the profile in use from ActiveProfile.
    val activeProfileId: StateFlow<Int> = profileDataStore.activeProfileId
        .onEach {
            ActiveProfile.id = it
            VpnPlaybackProtection.setActiveUserProfile(it)
            YouTubeAccountScopes.setProfile(it)
            com.nuvio.tv.youtube.YouTubeProgress.profileChanged()
        }
        .stateIn(scope, SharingStarted.Eagerly, 1)

    /**
     * True once [activeProfileId] holds the persisted profile. Each flow above collects the store on
     * its own, so readiness waits for [activeProfileId] itself: a reader that waits for it and then
     * reads [activeProfileId] never gets the default profile 1 on a cold start. Stays true after.
     */
    val activeProfileReady: StateFlow<Boolean> = combine(resolvedActiveProfileId, activeProfileId) { resolved, active ->
        resolved != null && resolved == active
    }
        .filter { it }
        .take(1)
        .stateIn(scope, SharingStarted.Eagerly, false)

    // A persisted id is available before the official UI's session/PIN decision.
    // Revision also invalidates a stale confirmation after an observed A -> B -> A.
    private var appearanceProfileRevision = 0L
    val persistedAppearanceProfile: StateFlow<PersistedAppearanceProfile?> = profileDataStore.activeProfileId
        .distinctUntilChanged()
        .map<Int, PersistedAppearanceProfile?> { PersistedAppearanceProfile(it, ++appearanceProfileRevision) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val hasEverSelectedProfile: StateFlow<Boolean> = profileDataStore.hasEverSelectedProfile
        .stateIn(scope, SharingStarted.Eagerly, false)

    val rememberLastProfileEnabled: StateFlow<Boolean> = profileDataStore.rememberLastProfileEnabled
        .stateIn(scope, SharingStarted.Eagerly, false)

    val confirmExitEnabled: StateFlow<Boolean> = profileDataStore.confirmExitEnabled
        .stateIn(scope, SharingStarted.Eagerly, false)

    val startupSplashEnabled: StateFlow<Boolean> = profileDataStore.startupSplashEnabled
        .stateIn(scope, SharingStarted.Eagerly, true)

    val profiles: StateFlow<List<UserProfile>> = profileDataStore.profilesList
        .stateIn(scope, SharingStarted.Eagerly, listOf(
            UserProfile(id = 1, name = context.getString(R.string.profile_default_name, 1), avatarColorHex = "#1E88E5")
        ))

    init {
        // Which profiles already exist is read from storage (not the placeholder above): they keep what they saw.
        scope.launch {
            val stored = runCatching { profileDataStore.profilesList.first() }.getOrDefault(emptyList())
            ActiveProfile.initBaseline(context, stored.map { it.id })
        }
    }

    // Promoter (08-11): a profile created on this TV was lost when a server pull, arriving before
    // the server had it, treated it as deleted elsewhere. Ids stay here until a push succeeds.
    private val pendingPrefs by lazy { context.getSharedPreferences("profile_sync_pending", Context.MODE_PRIVATE) }

    fun pendingCreatedProfileIds(): Set<Int> =
        pendingPrefs.getStringSet("ids", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    private fun setPendingCreatedProfileIds(ids: Set<Int>) {
        pendingPrefs.edit().putStringSet("ids", ids.map { it.toString() }.toSet()).apply()
    }

    fun markProfilesSynced(ids: Set<Int>) {
        val pending = pendingCreatedProfileIds()
        if (pending.any { it in ids }) setPendingCreatedProfileIds(pending - ids)
    }

    val activeProfile: UserProfile?
        get() = profiles.value.find { it.id == activeProfileId.value }

    val isPrimaryProfileActive: Boolean
        get() = activeProfileId.value == 1

    val canCreateProfile: Boolean
        get() = profiles.value.size < MAX_PROFILES

    suspend fun currentPersistedActiveProfileId(): Int = profileDataStore.activeProfileId.first()

    /**
     * True from the moment [profileId]'s data starts being deleted until a profile reusing its id is
     * created. Writes pinned to a profile skip it, so they cannot recreate a deleted profile's files.
     */
    fun isProfileDeleted(profileId: Int): Boolean = factory.isProfileDeleted(profileId)

    suspend fun setActiveProfile(id: Int) {
        val exists = profiles.value.any { it.id == id }
        if (exists) {
            profileDataStore.setActiveProfile(id)
        }
    }

    suspend fun setRememberLastProfileEnabled(enabled: Boolean) {
        profileDataStore.setRememberLastProfileEnabled(enabled)
    }

    suspend fun setConfirmExitEnabled(enabled: Boolean) {
        profileDataStore.setConfirmExitEnabled(enabled)
    }

    suspend fun setStartupSplashEnabled(enabled: Boolean) {
        profileDataStore.setStartupSplashEnabled(enabled)
    }

    suspend fun createProfile(
        name: String,
        avatarColorHex: String,
        usesPrimaryAddons: Boolean = false,
        usesPrimaryPlugins: Boolean = false,
        avatarId: String? = null
    ): UserProfile? {
        val profile = newProfile(name, avatarColorHex, usesPrimaryAddons, usesPrimaryPlugins, avatarId)
            ?: return null
        return addProfile(profile)
    }

    /** The profile [createProfile] would add next (the first free slot), without adding it; null when full. */
    fun newProfile(
        name: String,
        avatarColorHex: String,
        usesPrimaryAddons: Boolean = false,
        usesPrimaryPlugins: Boolean = false,
        avatarId: String? = null
    ): UserProfile? {
        val current = profiles.value
        if (current.size >= MAX_PROFILES) return null

        val usedIds = current.map { it.id }.toSet()
        val nextId = (2..MAX_PROFILES).firstOrNull { it !in usedIds } ?: return null

        return UserProfile(
            id = nextId,
            name = name.trim().ifEmpty { context.getString(R.string.profile_default_name, nextId) },
            avatarColorHex = avatarColorHex,
            usesPrimaryAddons = usesPrimaryAddons,
            usesPrimaryPlugins = usesPrimaryPlugins,
            avatarId = avatarId
        )
    }

    /** Adds [profile] (made by [newProfile]) on this TV; null when its slot was taken meanwhile. */
    suspend fun addProfile(profile: UserProfile): UserProfile? {
        val current = profiles.value
        if (current.size >= MAX_PROFILES) return null
        if (current.any { it.id == profile.id }) {
            // Already here, e.g. a refresh from the account brought it in after the account accepted it.
            profileDataStore.upsertProfile(profile)
            return profile
        }
        factory.markProfileCreated(profile.id)
        factory.prepareAppearanceProfile(profile.id)
        setPendingCreatedProfileIds(pendingCreatedProfileIds() + profile.id)
        profileDataStore.upsertProfile(profile)
        profiles.first { entries -> entries.any { it.id == profile.id } }
        return profile
    }

    suspend fun deleteProfile(id: Int): Boolean {
        if (id == 1) return false
        if (profiles.value.none { it.id == id }) return false
        setPendingCreatedProfileIds(pendingCreatedProfileIds() - id)
        // Not cancellable: the profile is marked deleted as soon as its data starts going. A caller
        // cancelled in between (e.g. Back mid-delete) would otherwise leave a listed profile marked
        // deleted, and its writes would be skipped for the rest of the session. Off the caller's thread:
        // callers are screens on the main thread, and the removal does blocking I/O.
        withContext(NonCancellable + dispatcher) {
            profileListMutex.withLock {
                removeLocalProfileData(id)
                profileDataStore.deleteProfile(id)
            }
        }
        return true
    }

    /**
     * Replaces the profile list with the account's list from the server. Profiles missing from it
     * were deleted on another device, so their local data goes too: profile ids are reused, and
     * the next profile created with the same id would otherwise inherit it.
     * Profiles created here that the server has not confirmed yet are kept; returns true when
     * any was kept so the caller pushes them again.
     */
    suspend fun replaceAllProfiles(serverProfiles: List<UserProfile>): Boolean = profileListMutex.withLock {
        val local = profileDataStore.profilesList.first()
        val serverIds = serverProfiles.map { it.id }.toSet()
        markProfilesSynced(serverIds)
        val pending = pendingCreatedProfileIds()
        val kept = local.filter { it.id in pending && it.id !in serverIds }
        val remoteProfiles = (serverProfiles + kept).take(MAX_PROFILES)
        val previousIds = local.map { it.id }.toSet()
        val remoteIds = remoteProfiles.map { it.id }.toSet()
        (remoteIds - previousIds).forEach { id -> factory.prepareAppearanceProfile(id) }
        // Every listed id, before the list is published: a listed profile can become active at once,
        // and its writes are skipped while its id is still marked deleted (a reused id, or a local
        // delete of the same id that finished before this sync).
        remoteIds.forEach { id -> factory.markProfileCreated(id) }
        profileDataStore.replaceAllProfiles(remoteProfiles)
        (previousIds - remoteIds).forEach { id -> removeLocalProfileData(id) }
        kept.isNotEmpty()
    }

    private suspend fun removeLocalProfileData(id: Int) = withContext(dispatcher) {
        if (id == 1) return@withContext
        try {
            watchStats?.clearProfile(id)
        } catch (failure: IOException) {
            Log.w("ProfileManager", "Could not clear watch stats before removing profile data", failure)
        }
        // Credential stores write synchronously (e.g. SharedPreferences.commit()).
        offlineVideos?.clearProfile(id)
        credentialStores.forEach { store -> store.removeProfile(id) }
        deleteProfileDataAsync(id)
    }

    suspend fun updateProfile(profile: UserProfile): Boolean {
        if (profiles.value.none { it.id == profile.id }) return false
        profileDataStore.upsertProfile(profile)
        return true
    }

    /** Runs on [dispatcher], from [removeLocalProfileData]. */
    private suspend fun deleteProfileDataAsync(profileId: Int) {
        com.nuvio.tv.core.apps.RecentApps.forget(context, profileId)
        if (profileId == 1) return

        VpnPlaybackProtection.removeUserProfile(profileId)
        factory.clearProfile(profileId)
        com.nuvio.tv.data.local.NotflixWatchLog.clear(profileId)

        val suffixWithExtension = "_p${profileId}.preferences_pb"
        val dataStoreDir = File(context.filesDir, "datastore")
        if (dataStoreDir.exists()) {
            dataStoreDir.listFiles()?.forEach { file ->
                // Shadow copies too: a store that fails to parse is restored from its .bak.
                if (file.name.endsWith(suffixWithExtension) ||
                    file.name.endsWith("$suffixWithExtension.bak") ||
                    file.name.endsWith("$suffixWithExtension.bak.tmp")) {
                    file.delete()
                }
            }
        }

        val pluginCodeDir = File(context.filesDir, "plugin_code_p${profileId}")
        if (pluginCodeDir.exists()) {
            pluginCodeDir.deleteRecursively()
        }

        // Continue Watching cache that Home shows before its pipeline has run. Profile ids are reused,
        // so every per-profile file goes, or a new profile with this id would start with them.
        val cwCacheFiles = listOf("inprogress", "nextup", "nonextup", "premieres").map { "${it}_$profileId.json" }
        File(context.filesDir, "cw_enrichment").listFiles()?.forEach { file ->
            if (file.name in cwCacheFiles) {
                file.delete()
            }
        }
    }
}
