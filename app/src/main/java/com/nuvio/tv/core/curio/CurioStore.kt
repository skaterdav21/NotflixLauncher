package com.nuvio.tv.core.curio

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What this profile has told Curio: reactions, the chosen mood, and what it has already asked
 * about, stored per profile so two people on one TV keep separate opinions.
 *
 * A [StateFlow] rather than a one-shot read, because the shelf on Home and the Curio page must
 * always agree: hiding a title on the page has to remove it from the row immediately.
 */
@Singleton
class CurioStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    private fun flowFor(profileId: Int): Flow<CurioState> =
        store(profileId).data.map { prefs ->
            prefs[key]?.let { raw ->
                runCatching { gson.fromJson(raw, CurioState::class.java) }.getOrNull()
            } ?: CurioState()
        }

    /**
     * Follows the active profile, so switching profiles switches reactions and mood with it. Pinning
     * this to the profile that was active at launch would show one person's opinions to the next.
     */
    val state: StateFlow<CurioState> = profileManager.activeProfileId
        .flatMapLatest { flowFor(it) }
        .stateIn(scope, SharingStarted.Eagerly, CurioState())

    /** The reactions in the form the engine wants. */
    val reactions: StateFlow<CurioReactions> = state
        .map { it.reactions() }
        .stateIn(scope, SharingStarted.Eagerly, CurioReactions())

    /** The mood as an enum, falling back to For you when nothing valid is stored. */
    val mood: StateFlow<CurioMood> = state
        .map { CurioMood.fromStorageKey(it.mood) }
        .stateIn(scope, SharingStarted.Eagerly, CurioMood.ForYou)

    suspend fun setMood(mood: CurioMood) = update { it.copy(mood = mood.storageKey) }

    suspend fun react(key: String, reaction: CurioReaction, promptKey: String? = null) =
        update { state ->
            val changed = state.reactions().withReaction(key, reaction)
            state.copy(
                loved = changed.loved.toList(),
                liked = changed.liked.toList(),
                dismissed = changed.hidden.toList(),
                // Answering a rating prompt counts as being asked, so it is never asked again.
                prompted = if (promptKey != null) (state.prompted + promptKey).distinct() else state.prompted,
            )
        }

    suspend fun markPrompted(promptKey: String) = update { state ->
        if (promptKey in state.prompted) state
        else state.copy(prompted = (state.prompted + promptKey).distinct())
    }

    /**
     * Whether the end-of-playback prompt is due.
     *
     * Never for something already answered: a title that was loved, liked, hidden or asked about
     * is not asked about again, which is what keeps the prompt from nagging.
     */
    fun isPromptDue(state: CurioState, promptKey: String, reactionKey: String = promptKey): Boolean =
        state.isPromptDue(promptKey, reactionKey)

    private suspend fun update(transform: (CurioState) -> CurioState) {
        val profileId = profileManager.activeProfileId.value
        store(profileId).edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { gson.fromJson(raw, CurioState::class.java) }.getOrNull()
            } ?: CurioState()
            prefs[key] = gson.toJson(transform(current))
        }
    }

    /** Kept as plain lists so an older build reading the file does not break on a new field. */
    data class CurioState(
        val loved: List<String> = emptyList(),
        val liked: List<String> = emptyList(),
        val dismissed: List<String> = emptyList(),
        val prompted: List<String> = emptyList(),
        val mood: String? = null,
    ) {
        fun reactions(): CurioReactions = CurioReactions(
            loved = loved.toSet(),
            liked = liked.toSet(),
            hidden = dismissed.toSet(),
        )

        /**
         * Whether the end-of-playback prompt is due for [promptKey].
         *
         * [reactionKey] is the whole show for a season prompt, because rating season three says
         * something about the show: once answered, no later season asks again.
         */
        fun isPromptDue(promptKey: String, reactionKey: String = promptKey): Boolean =
            promptKey !in prompted &&
                reactionKey !in loved &&
                reactionKey !in liked &&
                reactionKey !in dismissed
    }

    private companion object {
        const val FEATURE = "curio"
        val key = stringPreferencesKey("state")
    }
}
