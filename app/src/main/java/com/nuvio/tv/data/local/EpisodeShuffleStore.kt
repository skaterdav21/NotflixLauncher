package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.launcher.LauncherInFront
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.EpisodeShuffleSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class EpisodeShuffleProfile(
    val profileId: Int,
    val shows: Map<String, EpisodeShuffleSettings> = emptyMap()
) {
    fun settings(contentId: String, contentType: String): EpisodeShuffleSettings {
        val saved = shows[contentId] ?: EpisodeShuffleSettings()
        return saved.copy(enabled = saved.enabled &&
            (contentType.equals("series", true) || contentType.equals("tv", true)))
    }
}

@Singleton
class EpisodeShuffleStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    /** The shuffled shows of each profile. Never saved: a shuffle lasts until it is stopped, the TV sleeps or the app restarts. */
    private val shuffled = MutableStateFlow<Map<Int, Map<String, EpisodeShuffleSettings>>>(emptyMap())

    val profiles = profileManager.activeProfileId.flatMapLatest(::observeProfile)

    fun observeProfile(profileId: Int): Flow<EpisodeShuffleProfile> =
        shuffled.map { EpisodeShuffleProfile(profileId, it[profileId].orEmpty()) }.distinctUntilChanged()

    init {
        CoroutineScope(Dispatchers.Default).launch {
            LauncherInFront.screenIsOn.collect { on -> if (!on) shuffled.value = emptyMap() }
        }
    }

    /** Episodes whose latest play was in a Mix; Continue watching leaves them out. */
    suspend fun mixPlayed(profileId: Int): Set<String> =
        factory.get(profileId, MIX_PLAYED_FEATURE).data.map { it[MIX_PLAYED].orEmpty() }.first()

    suspend fun setMixPlayed(profileId: Int, key: String, played: Boolean) {
        factory.get(profileId, MIX_PLAYED_FEATURE).edit { prefs ->
            val current = prefs[MIX_PLAYED].orEmpty()
            val next = if (played) (current + key).toList().takeLast(MIX_PLAYED_LIMIT).toSet() else current - key
            if (next != current) prefs[MIX_PLAYED] = next
        }
    }

    fun set(contentId: String, settings: EpisodeShuffleSettings, profileId: Int) {
        if (contentId.isBlank()) return
        shuffled.update { all ->
            val shows = all[profileId].orEmpty()
            all + (profileId to if (settings.enabled) shows + (contentId to settings) else shows - contentId)
        }
    }
}

private const val MIX_PLAYED_FEATURE = "mix_continue_watching"
private val MIX_PLAYED = stringSetPreferencesKey("mix_played")
private const val MIX_PLAYED_LIMIT = 300

/** One episode across local and tracker progress: the show's id and the episode's number. */
fun mixPlayKey(contentId: String, season: Int?, episode: Int?): String = "$contentId|${season ?: ""}|${episode ?: ""}"
