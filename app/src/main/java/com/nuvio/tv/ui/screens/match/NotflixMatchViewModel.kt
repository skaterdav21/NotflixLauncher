package com.nuvio.tv.ui.screens.match

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.match.MatchCard
import com.nuvio.tv.core.match.MatchSnapshot
import com.nuvio.tv.core.match.NotflixMatchRoom
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.profile.ActiveProfileAgeGate
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.profile.isKidsAgeLimit
import com.nuvio.tv.core.server.CompanionCommand
import com.nuvio.tv.core.server.MatchWebStrings
import com.nuvio.tv.core.server.NotflixCompanionBus
import com.nuvio.tv.core.server.NotflixMatchHttp
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.local.hiddenTitleKey
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.repository.HiddenTitlesRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.ui.screens.home.NotflixCountryPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

sealed interface MatchUi {
    data object Loading : MatchUi
    data object NoNetwork : MatchUi
    data object Empty : MatchUi
    data class Ready(val url: String, val deck: List<MatchCard>, val room: MatchSnapshot) : MatchUi
}

/** Interleaves the Top 10 lists, then trending; unique titles only. */
internal fun matchDeckOrder(top: List<List<MetaPreview>>, trending: List<MetaPreview>, max: Int = 40): List<MetaPreview> {
    val interleaved = (0 until (top.maxOfOrNull { it.size } ?: 0)).flatMap { i -> top.mapNotNull { it.getOrNull(i) } }
    return (interleaved + trending)
        .filter { it.name.isNotBlank() && it.poster != null }
        .distinctBy { it.apiType.lowercase() to it.id }
        .take(max)
}

@HiltViewModel
class NotflixMatchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdbService: TmdbService,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore,
    private val ageGate: ActiveProfileAgeGate,
    private val profileManager: ProfileManager,
    private val hiddenTitlesRepository: HiddenTitlesRepository,
    private val companionBus: NotflixCompanionBus,
    private val metaRepository: MetaRepository,
    private val streamRepository: StreamRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow<MatchUi>(MatchUi.Loading)
    val ui: StateFlow<MatchUi> = _ui.asStateFlow()
    private var room: NotflixMatchRoom? = null
    private val preloadedCards = mutableSetOf<String>()

    init {
        NotflixMatchHttp.strings = ::webStrings
        viewModelScope.launch { open() }
    }

    private suspend fun open() {
        val deck = runCatching { buildDeck() }.getOrDefault(emptyList())
        if (deck.isEmpty()) {
            _ui.value = MatchUi.Empty
            return
        }
        var base = companionBus.activeUrl
        repeat(10) {
            if (base != null) return@repeat
            delay(300)
            base = companionBus.activeUrl
        }
        val url = base ?: run {
            _ui.value = MatchUi.NoNetwork
            return
        }
        val created = NotflixMatchRoom(NotflixMatchRoom.newId(8), deck)
        room = created
        NotflixMatchHttp.room = created
        val link = "$url/match?m=${created.token}"
        while (viewModelScope.isActive) {
            created.tick()
            val snapshot = created.snapshot()
            _ui.value = MatchUi.Ready(link, deck, snapshot)
            snapshot.matchIndex?.let { idx -> deck.getOrNull(idx)?.let(::preloadCard) }
            if (snapshot.results.isNotEmpty()) {
                snapshot.results.take(3).forEach { idx -> deck.getOrNull(idx)?.let(::preloadCard) }
            }
            delay(400)
        }
    }

    /**
     * Warms metadata and starts the addon stream search session as soon as a title matches
     * (or lands in the Top 3 results) so pressing Play starts immediately or attaches to the
     * already-in-flight StreamSearchSessionCache entry.
     */
    private fun preloadCard(card: MatchCard) {
        val key = "${card.type.lowercase()}:${card.id}"
        if (!preloadedCards.add(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val meta = metaRepository.getCachedMeta(card.type, card.id)
                    ?: withTimeoutOrNull(8_000L) {
                        (metaRepository.getMetaFromAllAddons(type = card.type, id = card.id)
                            .first { it !is NetworkResult.Loading } as? NetworkResult.Success)?.data
                    }
                val isSeries = meta != null && (meta.type == ContentType.SERIES || meta.videos.isNotEmpty())
                val firstEpisode = if (isSeries) {
                    meta!!.videos
                        .filter { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
                        .minWithOrNull(compareBy({ it.season }, { it.episode }))
                        ?: meta.videos.firstOrNull()
                } else null
                val streamType = meta?.apiType ?: card.type
                val streamVideoId = firstEpisode?.id
                    ?: meta?.imdbId?.takeIf { it.isNotBlank() }
                    ?: meta?.id
                    ?: card.id
                withTimeoutOrNull(15_000L) {
                    streamRepository.getStreamsFromAllAddons(
                        type = streamType,
                        videoId = streamVideoId,
                        season = firstEpisode?.season,
                        episode = firstEpisode?.episode,
                        forceRefresh = false,
                    ).collect { /* Session stays cached in StreamSearchSessionCache */ }
                }
            }
        }
    }

    private suspend fun buildDeck(): List<MatchCard> {
        val settings = tmdbSettingsDataStore.settings.first()
        val locale = java.util.Locale.getDefault()
        val lang = settings.language.takeIf { it.isNotBlank() } ?: locale.toLanguageTag()
        val country = NotflixCountryPreference.resolveCountryCode(locale)
        val limit = ageGate.currentLimitFromStore()
        val top = if (isKidsAgeLimit(limit)) {
            listOf(tmdbService.fetchTop10ByCountry("movie", country, lang, kidsOnly = true))
        } else {
            listOf(
                tmdbService.fetchTop10ByCountry("movie", country, lang),
                tmdbService.fetchTop10ByCountry("tv", country, lang),
            )
        }
        val trending = if (isKidsAgeLimit(limit)) emptyList() else tmdbService.fetchTrendingWeek(lang)
        val hidden = hiddenTitlesRepository.observe(profileManager.activeProfileId.value).first()
        val ordered = matchDeckOrder(top, trending, max = 60)
            .filterNot { hiddenTitleKey(it.apiType, it.id) in hidden }
        val allowed = if (limit == null) ordered else ageGate.filterForLimit(ordered, limit)
        return allowed.take(40).map {
            MatchCard(it.id, it.apiType, it.name, it.releaseInfo, it.poster, it.background, it.description, it.genres.take(3))
        }
    }

    fun start() {
        room?.start()
    }

    fun keepLooking() {
        room?.keepLooking()
    }

    /** Leaves the room and plays through the same path as «Send to TV» (age check included). */
    fun play(card: MatchCard) {
        room?.end()
        companionBus.emit(CompanionCommand.Cast(card.id, card.type, card.title, null, null, null, autoPlay = true))
    }

    override fun onCleared() {
        room?.end()
        super.onCleared()
    }

    private fun webStrings(): MatchWebStrings {
        val c = context.withAppLocale()
        return MatchWebStrings(
            langTag = c.resources.configuration.locales[0]?.toLanguageTag() ?: "en",
            namePrompt = c.getString(R.string.notflix_match_web_name),
            join = c.getString(R.string.notflix_match_web_join),
            waiting = c.getString(R.string.notflix_match_web_waiting),
            inRoom = c.getString(R.string.notflix_match_web_in_room),
            yes = c.getString(R.string.notflix_match_web_yes),
            no = c.getString(R.string.notflix_match_web_no),
            done = c.getString(R.string.notflix_match_web_done),
            match = c.getString(R.string.notflix_match_web_match),
            lookTv = c.getString(R.string.notflix_match_web_look_tv),
            ended = c.getString(R.string.notflix_match_web_ended),
            gone = c.getString(R.string.notflix_match_web_gone),
            movie = c.getString(R.string.notflix_match_web_movie),
            series = c.getString(R.string.notflix_match_web_series),
            top = c.getString(R.string.notflix_match_web_top),
            full = c.getString(R.string.notflix_match_web_full),
        )
    }
}
