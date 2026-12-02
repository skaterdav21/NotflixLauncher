package com.notflix.mobile.appearance

import com.notflix.mobile.streams.NotflixProfileStorage
import com.notflix.mobile.sync.NotflixSettingsSync
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The two looks of the app. Same names as on Notflix TV. */
enum class AppAppearance(val storageKey: String) {
    NOTFLIX("notflix"),
    NUVIO("nuvio"),
}

/** Pure rules of the appearance switch, kept apart from storage and Compose so they can be tested. */
object NotflixAppearancePolicy {
    /** What a fresh install shows. */
    val DEFAULT = AppAppearance.NOTFLIX

    /** A missing or unreadable saved value means the default, never a crash. */
    fun fromStored(value: String?): AppAppearance {
        val key = value?.trim()?.lowercase().orEmpty()
        return AppAppearance.entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }

    fun toStored(appearance: AppAppearance): String = appearance.storageKey

    fun isNotflix(appearance: AppAppearance): Boolean = appearance == AppAppearance.NOTFLIX
}

/** Where the choice is kept on the device. One implementation per platform. */
internal expect object NotflixAppearanceStorage {
    fun load(): String?
    fun save(value: String)
    fun clear()
}

/**
 * The appearance the app is showing. Every Notflix branch in Nuvio's files reads this one value,
 * so with [AppAppearance.NUVIO] no Notflix element is composed.
 */
object NotflixAppearanceRepository {
    private val state = MutableStateFlow(NotflixAppearancePolicy.DEFAULT)
    private var loaded = false

    val appearance: StateFlow<AppAppearance> = state.asStateFlow()

    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        reloadProfile()
    }

    fun select(appearance: AppAppearance) {
        loaded = true
        if (state.value == appearance) return
        NotflixProfileStorage.save(ProfileRepository.activeProfileId, "appearance", appearance.storageKey)
        update(appearance)
        onNotflixSyncRequested()
    }

    internal fun forProfile(profile: Int): AppAppearance = NotflixAppearancePolicy.fromStored(
        NotflixProfileStorage.load(profile, "appearance") ?: runCatching { NotflixAppearanceStorage.load() }.getOrNull()
    )

    internal fun reloadProfile() = update(AppAppearance.NOTFLIX)

    internal fun applyFromSync(profile: Int, appearance: AppAppearance) {
        if (NotflixProfileStorage.load(profile, "appearance") != appearance.storageKey) {
            NotflixProfileStorage.save(profile, "appearance", appearance.storageKey)
        }
        if (ProfileRepository.activeProfileId == profile) update(AppAppearance.NOTFLIX)
    }

    private fun update(appearance: AppAppearance) {
        if (state.value == appearance) return
        state.value = appearance
        com.nuvio.app.features.player.PlayerSettingsRepository.onAppearanceChanged()
        com.nuvio.app.features.tmdb.TmdbSettingsRepository.onAppearanceChanged()
    }

    internal fun clearAccountState() {
        NotflixAppearanceStorage.clear()
        update(NotflixAppearancePolicy.DEFAULT)
    }

    fun onNotflixSyncRequested() = NotflixSettingsSync.localChanged()
}
