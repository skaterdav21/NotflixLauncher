package com.nuvio.tv.ui.screens.curio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.curio.CurioCatalogFeed
import com.nuvio.tv.core.curio.CurioWatchStats
import com.nuvio.tv.core.curio.buildCurioWatchStats
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.remote.supabase.AvatarRepository
import com.nuvio.tv.data.repository.MemberAccessRepository
import com.nuvio.tv.domain.model.CosmeticEntitlement
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the Watch stats page is showing. [stats] is null until the first pass over the history is done. */
data class WatchStatsUiState(
    val loading: Boolean = true,
    val stats: CurioWatchStats? = null,
    val profile: WatchStatsProfile? = null,
)

/** The active profile's name, avatar colour and picture, shown at the top of the stats page. */
data class WatchStatsProfile(
    val name: String,
    val avatarColorHex: String,
    val avatarImageUrl: String?,
)

/**
 * The Watch stats page: watch time, Taste DNA and the viewing level, all worked out from the active profile's history.
 *
 * Genres come from the catalogues Home has loaded, the same source Curio ranks from, so a title Curio cannot
 * see the genres of adds to the watch time and XP but not to the Taste DNA.
 */
@HiltViewModel
class WatchStatsViewModel @Inject constructor(
    private val watchProgressRepository: WatchProgressRepository,
    private val catalogFeed: CurioCatalogFeed,
    private val profileManager: ProfileManager,
    private val avatarRepository: AvatarRepository,
    private val memberAccessRepository: MemberAccessRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WatchStatsUiState())
    val uiState: StateFlow<WatchStatsUiState> = _uiState.asStateFlow()

    init {
        // Reloads for whichever profile is active, so a second person never sees the first person's numbers.
        viewModelScope.launch {
            profileManager.activeProfileId.collectLatest { load() }
        }
    }

    /** The active profile's name, colour and picture. The picture is looked up the same way Home's sidebar does it. */
    private suspend fun resolveProfile(): WatchStatsProfile? {
        val profile = profileManager.activeProfile ?: return null
        val hasAvatarAccess = memberAccessRepository.access.value.entitlements
            .includes(CosmeticEntitlement.PROFILE_AVATARS)
        val imageUrl = profile.avatarUrl?.takeIf { it.isNotBlank() }
            ?: profile.avatarId?.let { avatarId ->
                val catalog = runCatching { avatarRepository.getAvatarCatalog(hasAvatarAccess) }
                    .getOrDefault(emptyList())
                avatarRepository.getAvatarImageUrl(avatarId, catalog)
            }
        return WatchStatsProfile(
            name = profile.name.trim(),
            avatarColorHex = profile.avatarColorHex,
            avatarImageUrl = imageUrl,
        )
    }

    private suspend fun load() {
        _uiState.value = WatchStatsUiState(loading = true)
        val profile = resolveProfile()
        val progress = runCatching { watchProgressRepository.allProgress.first() }.getOrDefault(emptyList())
        val genresById = HashMap<String, List<String>>()
        for (row in catalogFeed.rows.value) {
            for (item in row.items) {
                if (item.genres.isEmpty()) continue
                genresById.getOrPut(item.id.trim().lowercase()) { item.genres }
            }
        }
        val stats = withContext(Dispatchers.Default) { buildCurioWatchStats(progress, genresById) }
        _uiState.value = WatchStatsUiState(loading = false, stats = stats, profile = profile)
    }
}
