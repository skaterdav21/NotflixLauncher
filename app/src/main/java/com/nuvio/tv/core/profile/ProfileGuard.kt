package com.nuvio.tv.core.profile

import android.content.Context
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sync.ProfileSyncService
import com.nuvio.tv.data.local.ProfileLockStateDataStore
import com.nuvio.tv.data.remote.supabase.SupabaseProfilePinVerifyResult
import com.nuvio.tv.domain.model.UserProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.profileGuardDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "profile_guard",
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() }
)

/**
 * Locks set by the primary profile (the account's admin), opened with the primary profile's own
 * PIN: Add Profile on the profile picker, and Settings on chosen profiles (a child's, so it can't
 * change its own settings). There's no separate PIN to forget: resetting the primary profile's PIN
 * from the Nuvio account on the web resets these too. A lock only holds while the primary profile
 * has a PIN.
 */
@Singleton
class ProfileGuardStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val dataStore = context.profileGuardDataStore
    private val addProfileKey = booleanPreferencesKey("add_profile_locked")
    private val settingsKey = stringSetPreferencesKey("settings_locked_profiles")

    val addProfileLocked: Flow<Boolean> = dataStore.data.map { it[addProfileKey] == true }
    val settingsLocked: Flow<Set<Int>> = dataStore.data.map { prefs ->
        prefs[settingsKey].orEmpty().mapNotNull(String::toIntOrNull).toSet()
    }

    suspend fun setAddProfileLocked(locked: Boolean) {
        dataStore.edit { it[addProfileKey] = locked }
    }

    suspend fun setSettingsLocked(profileId: Int, locked: Boolean) {
        dataStore.edit { prefs ->
            val now = prefs[settingsKey].orEmpty()
            prefs[settingsKey] = if (locked) now + profileId.toString() else now - profileId.toString()
        }
    }
}

/**
 * Settings opened with the PIN stay open while they're in use, and for a short time after leaving
 * them (a page such as Addons is its own screen, so coming back isn't a new visit).
 */
object SettingsUnlock {
    private const val GRACE_MS = 2 * 60 * 1000L
    private var profileId: Int? = null
    private var leftAt: Long? = null

    fun isOpenFor(id: Int): Boolean {
        if (profileId != id) return false
        val left = leftAt ?: return true
        return SystemClock.elapsedRealtime() - left < GRACE_MS
    }

    fun opened(id: Int) {
        profileId = id
        leftAt = null
    }

    fun entered(id: Int) {
        if (profileId == id && isOpenFor(id)) leftAt = null
    }

    fun left() {
        if (profileId != null && leftAt == null) leftAt = SystemClock.elapsedRealtime()
    }
}

@HiltViewModel
class ProfileGuardViewModel @Inject constructor(
    private val store: ProfileGuardStore,
    private val profileManager: ProfileManager,
    private val pinStates: ProfileLockStateDataStore,
    private val profileSyncService: ProfileSyncService
) : ViewModel() {

    val primaryProfile: StateFlow<UserProfile?> = profileManager.profiles
        .map { list -> list.firstOrNull { it.isPrimary } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, profileManager.profiles.value.firstOrNull { it.isPrimary })

    /** Whether the primary profile has a PIN (without one, nothing can be locked). */
    val primaryHasPin: StateFlow<Boolean> = combine(primaryProfile, pinStates.pinEnabled) { primary, pins ->
        primary != null && pins[primary.id] == true
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The setting itself, shown in the primary profile's menu. */
    val addProfileLockSetting: StateFlow<Boolean> = store.addProfileLocked
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val settingsLockSetting: StateFlow<Set<Int>> = store.settingsLocked
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val activeProfileId: StateFlow<Int> = profileManager.activeProfileId

    /** True once the saved locks and PIN states have been read (so Settings never shows before its lock). */
    val loaded: StateFlow<Boolean> = combine(store.settingsLocked, pinStates.pinEnabled) { _, _ -> true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    fun isAddProfileLocked(): Boolean = addProfileLockSetting.value && primaryHasPin.value

    fun isSettingsLocked(profileId: Int): Boolean =
        profileId in settingsLockSetting.value && primaryHasPin.value &&
            primaryProfile.value?.id != profileId

    fun setAddProfileLocked(locked: Boolean) {
        viewModelScope.launch { store.setAddProfileLocked(locked) }
    }

    fun setSettingsLocked(profileId: Int, locked: Boolean) {
        viewModelScope.launch { store.setSettingsLocked(profileId, locked) }
    }

    /** Checks [pin] against the primary profile's PIN, on the account's server like every profile PIN. */
    fun verifyAdminPin(pin: String, onResult: (Result<SupabaseProfilePinVerifyResult>) -> Unit) {
        val primary = primaryProfile.value ?: return onResult(Result.failure(IllegalStateException("No primary profile")))
        if (_working.value) return
        viewModelScope.launch {
            _working.value = true
            val result = profileSyncService.verifyProfilePin(primary.id, pin)
            _working.value = false
            onResult(result)
        }
    }
}
