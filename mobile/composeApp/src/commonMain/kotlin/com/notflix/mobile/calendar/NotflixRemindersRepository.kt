package com.notflix.mobile.calendar

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class NotflixReleaseReminder(
    val key: String,
    val contentId: String,
    val contentType: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val airDateIso: String? = null,
    val airEpochMs: Long? = null,
    val poster: String? = null,
)

/**
 * Profile-scoped store for "Avísame" release reminders on Mobile.
 * Persisted via [NotflixProfileStorage] so each profile (including Kids) keeps its own reminders.
 */
object NotflixRemindersRepository {
    private const val STORAGE_KEY = "release_reminders_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _reminders = MutableStateFlow<Map<String, NotflixReleaseReminder>>(emptyMap())
    val reminders: StateFlow<Map<String, NotflixReleaseReminder>> = _reminders.asStateFlow()

    private var loadedProfileId: Int = -1

    fun keyOf(contentId: String, season: Int?, episode: Int?): String =
        "${contentId.trim().lowercase()}:S${season ?: 0}E${episode ?: 0}"

    fun ensureLoaded(profileId: Int = ProfileRepository.activeProfileId): Map<String, NotflixReleaseReminder> {
        if (loadedProfileId == profileId) return _reminders.value
        loadedProfileId = profileId
        val raw = runCatching { NotflixProfileStorage.load(profileId, STORAGE_KEY) }.getOrNull()
        val parsed = raw?.let {
            runCatching { json.decodeFromString<List<NotflixReleaseReminder>>(it) }.getOrNull()
        }.orEmpty().associateBy { it.key }
        _reminders.value = parsed
        return parsed
    }

    fun isReminded(contentId: String, season: Int?, episode: Int?, profileId: Int = ProfileRepository.activeProfileId): Boolean =
        keyOf(contentId, season, episode) in ensureLoaded(profileId)

    fun toggle(reminder: NotflixReleaseReminder, profileId: Int = ProfileRepository.activeProfileId): Boolean {
        val current = ensureLoaded(profileId)
        val added = reminder.key !in current
        val updated = if (added) current + (reminder.key to reminder) else current - reminder.key
        _reminders.value = updated
        runCatching {
            NotflixProfileStorage.save(profileId, STORAGE_KEY, json.encodeToString(updated.values.toList()))
        }
        return added
    }

    fun all(profileId: Int = ProfileRepository.activeProfileId): List<NotflixReleaseReminder> =
        ensureLoaded(profileId).values.toList()
}
