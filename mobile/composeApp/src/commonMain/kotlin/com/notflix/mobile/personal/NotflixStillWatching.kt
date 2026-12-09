package com.notflix.mobile.personal

import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** «¿Sigues viendo?» (port of the TV rules): after N episodes in a row that started by themselves, ask. */
object NotflixStillWatchingRules {
    const val DEFAULT_EPISODE_THRESHOLD = 3
    const val MIN_EPISODE_THRESHOLD = 2
    const val MAX_EPISODE_THRESHOLD = 6
    const val COUNTDOWN_SECONDS = 60

    fun shouldEnterStillWatchingPrompt(
        stillWatchingEnabled: Boolean,
        autoPlayNextEpisodeEnabled: Boolean,
        nextEpisodeHasAired: Boolean,
        consecutiveAutoPlayCount: Int,
        threshold: Int,
    ): Boolean = stillWatchingEnabled &&
        autoPlayNextEpisodeEnabled &&
        nextEpisodeHasAired &&
        consecutiveAutoPlayCount >= threshold

    /** An episode that started by itself adds one; one the user started resets the count. */
    fun nextConsecutiveAutoPlayCount(currentCount: Int, isAutoPlay: Boolean): Int =
        if (isAutoPlay) currentCount + 1 else 0

    fun coerceThreshold(value: Int?): Int =
        (value ?: DEFAULT_EPISODE_THRESHOLD).coerceIn(MIN_EPISODE_THRESHOLD, MAX_EPISODE_THRESHOLD)
}

/**
 * The settings (`still_watching_enabled`, `still_watching_episode_threshold`, per profile, same names as
 * the TV) and the count of episodes that started by themselves in the current viewing session.
 */
object NotflixStillWatching {
    const val ENABLED_KEY = "still_watching_enabled"
    const val THRESHOLD_KEY = "still_watching_episode_threshold"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Episodes that started by themselves since the user last pressed something. Not saved. */
    var consecutiveAutoPlayCount: Int = 0
        private set

    // Same types as the TV: booleanPreferencesKey and intPreferencesKey.
    fun enabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        runCatching { NotflixProfileStorage.loadBoolean(profileId, ENABLED_KEY) }.getOrNull() ?: false

    fun threshold(profileId: Int = ProfileRepository.activeProfileId): Int =
        NotflixStillWatchingRules.coerceThreshold(runCatching { NotflixProfileStorage.loadInt(profileId, THRESHOLD_KEY) }.getOrNull())

    fun setEnabled(value: Boolean, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveBoolean(profileId, ENABLED_KEY, value) }
        _revision.value++
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    fun setThreshold(value: Int, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveInt(profileId, THRESHOLD_KEY, NotflixStillWatchingRules.coerceThreshold(value)) }
        _revision.value++
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    /** Called when the next episode starts. [automatic] = it started without the user pressing anything. */
    fun noteNextEpisodeStarted(automatic: Boolean) {
        consecutiveAutoPlayCount = NotflixStillWatchingRules.nextConsecutiveAutoPlayCount(consecutiveAutoPlayCount, automatic)
    }

    fun reset() {
        consecutiveAutoPlayCount = 0
    }

    internal fun bump() {
        _revision.value++
    }

    /** Only with the Notflix appearance (the TV's feature); the caller says whether auto-play and the next episode allow it. */
    fun shouldAsk(autoPlayNextEpisodeEnabled: Boolean, nextEpisodeHasAired: Boolean): Boolean =
        NotflixAppearanceRepository.appearance.value == AppAppearance.NOTFLIX &&
            NotflixStillWatchingRules.shouldEnterStillWatchingPrompt(
                stillWatchingEnabled = enabled(),
                autoPlayNextEpisodeEnabled = autoPlayNextEpisodeEnabled,
                nextEpisodeHasAired = nextEpisodeHasAired,
                consecutiveAutoPlayCount = consecutiveAutoPlayCount,
                threshold = threshold(),
            )
}

/** When the end-of-playback recommendations are used (port of the TV's `shouldUsePostPlayRecommendation`). */
object NotflixPostPlayRules {
    const val ENABLED_KEY = "post_play_recommendations_enabled"

    private fun contentType(apiType: String?): String? = when (apiType?.trim()?.lowercase()) {
        "movie", "film" -> "movie"
        "series", "tv", "show", "tvshow" -> "series"
        else -> null
    }

    /** A film always; a series only when there is no playable next episode. Other types never. */
    fun shouldUsePostPlayRecommendation(
        contentType: String?,
        isNextEpisodeMetadataResolved: Boolean,
        nextEpisodeHasAired: Boolean?,
        nextEpisodeAvailable: Boolean? = null,
        nextEpisodeReleased: String? = "",
        enabled: Boolean = true,
    ): Boolean = enabled && when (contentType(contentType)) {
        "movie" -> true
        "series" -> {
            if (!isNextEpisodeMetadataResolved) false
            else if (nextEpisodeHasAired != true) true
            else nextEpisodeReleased.isNullOrBlank() && nextEpisodeAvailable == false
        }
        else -> false
    }

    /** Default on, like the TV. */
    fun enabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        runCatching { NotflixProfileStorage.loadBoolean(profileId, ENABLED_KEY) }.getOrNull() ?: true

    fun setEnabled(value: Boolean, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveBoolean(profileId, ENABLED_KEY, value) }
        NotflixStillWatching.bump()
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }
}

/**
 * Optional "Direct Play (Solo Play)" mode: tapping a movie or series tile on Home starts playback
 * immediately instead of opening the detail page; long-pressing opens the detail page. Off by default.
 */
object NotflixDirectPlay {
    const val ENABLED_KEY = "notflix_direct_play_enabled"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun enabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        runCatching { NotflixProfileStorage.loadBoolean(profileId, ENABLED_KEY) }.getOrNull() ?: false

    fun setEnabled(value: Boolean, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveBoolean(profileId, ENABLED_KEY, value) }
        _revision.value++
    }
}
