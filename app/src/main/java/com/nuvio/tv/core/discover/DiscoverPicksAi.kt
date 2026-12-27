package com.nuvio.tv.core.discover

import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.discover.ask.AskCandidate
import com.nuvio.tv.core.discover.ask.AskFailure
import com.nuvio.tv.core.discover.ask.AskKeyVault
import com.nuvio.tv.core.discover.ask.AskService
import com.nuvio.tv.core.discover.ask.AskTaste
import com.nuvio.tv.core.discover.ask.AskTasteSource
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverRating
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val SORT_EVERY_MS = 7L * 24 * 60 * 60 * 1000
private const val LIKED_MAX = 30
private const val DISLIKED_MAX = 10

@JsonClass(generateAdapter = true)
data class DiscoverAiSorted(val key: String, val reason: String)

@JsonClass(generateAdapter = true)
data class DiscoverAiState(
    val summary: String? = null,
    val sortOn: Boolean = false,
    val sortedAt: Long = 0L,
    val sorted: List<DiscoverAiSorted> = emptyList(),
    val quickStartOffered: Boolean = false
)

@Singleton
class DiscoverAiStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileManager: ProfileManager
) {
    private val adapter = Moshi.Builder().build().adapter(DiscoverAiState::class.java)

    private fun file() = File(context.filesDir, "discover/ai_${profileManager.activeProfileId.value}.json")

    @Synchronized
    fun read(): DiscoverAiState = runCatching { adapter.fromJson(file().readText()) }.getOrNull() ?: DiscoverAiState()

    @Synchronized
    fun update(transform: (DiscoverAiState) -> DiscoverAiState): DiscoverAiState {
        val next = transform(read())
        runCatching { file().apply { parentFile?.mkdirs() }.writeText(adapter.toJson(next)) }
        return next
    }
}

/** The AI's chosen titles first, each with its reason; everything else stays in Discover's own order. */
fun discoverApplySorted(picks: List<DiscoverPick>, sorted: List<DiscoverAiSorted>): List<DiscoverPick> {
    if (sorted.isEmpty()) return picks
    val byKey = picks.associateBy { it.key }
    val first = sorted.mapNotNull { entry -> byKey[entry.key]?.copy(aiReason = entry.reason, stretch = false) }
    val used = first.map { it.key }.toSet()
    return first + picks.filter { it.key !in used }
}

fun discoverSortDue(state: DiscoverAiState, now: Long): Boolean =
    state.sortOn && (now - state.sortedAt >= SORT_EVERY_MS || now < state.sortedAt)

/** Only runs when the profile has a key and has switched AI sorting on. A failure leaves Discover's own order. */
@Singleton
class DiscoverPicksAi @Inject constructor(
    private val store: DiscoverAiStore,
    private val vault: AskKeyVault,
    private val service: dagger.Lazy<AskService>
) {
    suspend fun sort(picks: List<DiscoverPick>, now: Long): List<DiscoverPick> {
        val hasKey = vault.current().activeConfig != null
        var state = store.read()
        if (!state.sortOn || !hasKey) return picks
        if (discoverSortDue(state, now)) {
            val candidates = picks.take(com.nuvio.tv.core.discover.ask.ASK_SORT_CANDIDATES).map {
                AskCandidate(it.key, it.name, it.released?.take(4)?.toIntOrNull(), it.tv, it.language)
            }
            val ranked = service.get().sortPicks(candidates)
            if (!ranked.isNullOrEmpty()) {
                state = store.update { old ->
                    old.copy(sortedAt = now, sorted = ranked.map { DiscoverAiSorted(it.key, it.reason) })
                }
            }
        }
        return discoverApplySorted(picks, state.sorted)
    }

    suspend fun writeSummary(): AskFailure? = when (val outcome = service.get().writeSummary()) {
        is com.nuvio.tv.core.discover.ask.AskSummaryOutcome.Written -> {
            store.update { it.copy(summary = outcome.text) }
            null
        }
        is com.nuvio.tv.core.discover.ask.AskSummaryOutcome.Failed -> outcome.failure
    }
}

/** What Ask may tell the AI: rated titles only, never what was merely watched. */
@Singleton
class DiscoverAskTasteSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val discoverStore: DiscoverStore,
    private val aiStore: DiscoverAiStore
) : AskTasteSource {
    override suspend fun taste(): AskTaste {
        val profile = discoverStore.current()
        val rated = profile.ratings.values.sortedByDescending { it.ratedAt }
        val liked = rated.filter { it.rating == DiscoverRating.LOVE } + rated.filter { it.rating == DiscoverRating.LIKE }
        return AskTaste(
            likedTitles = liked.take(LIKED_MAX).map { it.title.name },
            dislikedTitles = rated.filter { it.rating == DiscoverRating.NOT_FOR_ME }.take(DISLIKED_MAX).map { it.title.name },
            leaveOutGenres = profile.settings.leaveOutGenres.mapNotNull { id ->
                DiscoverSlices.byId("genre_$id")?.titleRes?.takeIf { it != 0 }?.let(context::getString)
            },
            summary = aiStore.read().summary
        )
    }
}

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
abstract class DiscoverPicksModule {
    @dagger.Binds
    @dagger.multibindings.IntoSet
    abstract fun bindTaste(source: DiscoverAskTasteSource): AskTasteSource
}
