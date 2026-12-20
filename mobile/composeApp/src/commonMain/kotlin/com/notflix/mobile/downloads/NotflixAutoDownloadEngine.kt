package com.notflix.mobile.downloads

import com.notflix.mobile.streams.NotflixStreamPriority
import com.notflix.mobile.streams.NotflixStreamPriorityRepository
import com.notflix.mobile.streams.StreamAutoPlayQuality
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.streams.InstalledStreamAddonTarget
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamLoadCompletion
import com.nuvio.app.features.streams.StreamSearchSessions
import com.nuvio.app.features.streams.StreamSearchTargets
import com.nuvio.app.features.streams.streamAddonInstanceId
import com.nuvio.app.features.streams.supportsStream
import com.nuvio.app.features.streams.toPluginProviderGroups
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_smart_downloads_next_queued
import org.jetbrains.compose.resources.getString

internal data class DownloadSourcePreference(
    val bingeGroup: String? = null,
    val addonId: String? = null,
    val addonName: String? = null,
    val quality: StreamAutoPlayQuality? = null,
    val audioLanguages: Set<String> = emptySet(),
) {
    companion object {
        fun fromStream(stream: StreamItem): DownloadSourcePreference {
            val audio = NotflixStreamPriority.classifyPriorityAudio(stream)
            val langs = buildSet {
                addAll(audio.languages)
                if (audio.englishFallback) add("en")
            }
            return DownloadSourcePreference(
                bingeGroup = stream.behaviorHints.bingeGroup?.trim()?.takeIf { it.isNotBlank() },
                addonId = stream.addonId.trim().takeIf { it.isNotBlank() },
                addonName = stream.addonName.trim().takeIf { it.isNotBlank() },
                quality = NotflixStreamPriority.streamPriorityQuality(stream)
                    .takeIf { it != StreamAutoPlayQuality.OTHER },
                audioLanguages = langs,
            )
        }

        fun fromDownloadItem(item: DownloadItem): DownloadSourcePreference {
            val synthetic = StreamItem(
                name = item.streamTitle,
                description = item.streamSubtitle,
                addonName = item.providerName,
                addonId = item.providerAddonId.orEmpty(),
            )
            val audio = NotflixStreamPriority.classifyPriorityAudio(synthetic)
            val langs = buildSet {
                addAll(audio.languages)
                if (audio.englishFallback) add("en")
            }
            return DownloadSourcePreference(
                bingeGroup = item.bingeGroup?.trim()?.takeIf { it.isNotBlank() },
                addonId = item.providerAddonId?.trim()?.takeIf { it.isNotBlank() },
                addonName = item.providerName.trim().takeIf { it.isNotBlank() },
                quality = NotflixStreamPriority.streamPriorityQuality(synthetic)
                    .takeIf { it != StreamAutoPlayQuality.OTHER },
                audioLanguages = langs,
            )
        }
    }
}

internal object NotflixAutoDownloadEngine {
    private const val STREAM_SEARCH_TIMEOUT_MS = 18_000L

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val triggeredSmartNextKeys = mutableSetOf<String>()

    /**
     * Fetches downloadable stream candidates for a single episode without disturbing
     * [com.nuvio.app.features.streams.StreamsRepository.uiState].
     */
    suspend fun fetchDownloadableStreamsForEpisode(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
    ): List<StreamItem> {
        val activeProviderId = DebridSettingsRepository.snapshot().activeResolverProviderId
        val embedded = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (embedded.isNotEmpty()) {
            return embedded.filterDownloadable(activeProviderId)
        }

        val isNativeServerRequest = ServerStreams.isNativeRequest(videoId)
        val serverSources = ServerStreams.sources(type, videoId, season, episode, forceRefresh = false)
        val installedAddons = if (isNativeServerRequest) {
            emptyList()
        } else {
            AddonRepository.uiState.value.addons.enabledAddons()
        }
        val streamAddons = installedAddons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            if (!manifest.supportsStream(type, videoId)) return@mapNotNull null
            InstalledStreamAddonTarget(
                addonName = addon.displayTitle.ifBlank { manifest.name },
                addonId = addon.streamAddonInstanceId(manifest.id),
                manifest = manifest,
            )
        }
        val pluginUiState = PluginRepository.uiState.value
        val pluginScrapers = if (AppFeaturePolicy.pluginsEnabled && !isNativeServerRequest) {
            PluginRepository.getEnabledScrapersForType(type)
        } else {
            emptyList()
        }
        val pluginProviderGroups = pluginScrapers.toPluginProviderGroups(
            repositories = pluginUiState.repositories,
            groupByRepository = pluginUiState.groupStreamsByRepository,
        )

        if (streamAddons.isEmpty() && serverSources.isEmpty() && pluginProviderGroups.isEmpty()) {
            return emptyList()
        }

        val targets = StreamSearchTargets(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            streamAddons = streamAddons,
            serverSources = serverSources,
            pluginProviderGroups = pluginProviderGroups,
        )

        val collected = mutableListOf<StreamItem>()
        withTimeoutOrNull(STREAM_SEARCH_TIMEOUT_MS) {
            StreamSearchSessions.search(
                profileId = ProfileRepository.activeProfileId,
                targets = targets,
                forceRefresh = false,
            ).collect { completion ->
                when (completion) {
                    is StreamLoadCompletion.Addon -> collected += completion.group.streams
                    is StreamLoadCompletion.PluginScraper -> collected += completion.streams
                }
            }
        }
        return collected.filterDownloadable(activeProviderId)
    }

    /**
     * Picks the best downloadable stream using a deterministic cascade:
     * 1. Exact bingeGroup match (preferring same addon)
     * 2. Same addon + same quality + matching audio language
     * 3. Same addon + matching audio language or same quality
     * 4. Notflix stream priority rules / preferred audio language
     * 5. First downloadable candidate
     */
    fun selectBestDownloadableStream(
        candidates: List<StreamItem>,
        preference: DownloadSourcePreference? = null,
    ): StreamItem? {
        if (candidates.isEmpty()) return null

        val rules = NotflixStreamPriorityRepository.rules()
        val orderedByRules = if (rules.isNotEmpty()) {
            NotflixStreamPriority.orderByRules(candidates, rules)
        } else {
            candidates
        }

        if (preference != null) {
            // 1. Exact bingeGroup match
            preference.bingeGroup?.let { targetGroup ->
                val sameGroup = orderedByRules.filter { stream ->
                    stream.behaviorHints.bingeGroup?.trim().equals(targetGroup, ignoreCase = true)
                }
                if (sameGroup.isNotEmpty()) {
                    return sameGroup.firstOrNull { matchesAddon(it, preference) } ?: sameGroup.first()
                }
            }

            // 2. Same addon + same quality + matching audio language
            val sameAddon = orderedByRules.filter { matchesAddon(it, preference) }
            if (sameAddon.isNotEmpty()) {
                val hasLang = preference.audioLanguages.isNotEmpty()
                val hasQuality = preference.quality != null
                if (hasLang && hasQuality) {
                    sameAddon.firstOrNull { stream ->
                        NotflixStreamPriority.streamPriorityQuality(stream) == preference.quality &&
                            NotflixStreamPriority.matchesAudioLanguages(stream, preference.audioLanguages)
                    }?.let { return it }
                }
                if (hasLang) {
                    sameAddon.firstOrNull { stream ->
                        NotflixStreamPriority.matchesAudioLanguages(stream, preference.audioLanguages)
                    }?.let { return it }
                }
                if (hasQuality) {
                    sameAddon.firstOrNull { stream ->
                        NotflixStreamPriority.streamPriorityQuality(stream) == preference.quality
                    }?.let { return it }
                }
                return sameAddon.first()
            }

            // 3. Different addon, but same quality + audio language
            if (preference.audioLanguages.isNotEmpty() && preference.quality != null) {
                orderedByRules.firstOrNull { stream ->
                    NotflixStreamPriority.streamPriorityQuality(stream) == preference.quality &&
                        NotflixStreamPriority.matchesAudioLanguages(stream, preference.audioLanguages)
                }?.let { return it }
            }
            if (preference.audioLanguages.isNotEmpty()) {
                orderedByRules.firstOrNull { stream ->
                    NotflixStreamPriority.matchesAudioLanguages(stream, preference.audioLanguages)
                }?.let { return it }
            }
        }

        // 4. Preferred audio language fallback if no explicit rules matched
        if (rules.isEmpty()) {
            val preferredLang = PlayerSettingsRepository.uiState.value.preferredAudioLanguage
                .trim()
                .takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
            if (preferredLang != null) {
                orderedByRules.firstOrNull { stream ->
                    NotflixStreamPriority.matchesAudioLanguages(stream, setOf(preferredLang.lowercase()))
                }?.let { return it }
            }
        }

        return orderedByRules.firstOrNull()
    }

    suspend fun resolveAndEnqueueEpisode(
        contentType: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        episode: MetaVideo,
        preference: DownloadSourcePreference?,
        wifiOnly: Boolean,
        preResolvedStream: StreamItem? = null,
    ): DownloadEnqueueResult? {
        val seasonNum = episode.season ?: return null
        val episodeNum = episode.episode ?: return null
        val videoId = buildPlaybackVideoId(parentMetaId, seasonNum, episodeNum, episode.id)

        if (DownloadsRepository.hasAvailableDownload(parentMetaId, seasonNum, episodeNum)) {
            return DownloadEnqueueResult.AlreadyAvailable
        }

        val chosen = preResolvedStream ?: run {
            val candidates = fetchDownloadableStreamsForEpisode(
                type = contentType,
                videoId = videoId,
                season = seasonNum,
                episode = episodeNum,
            )
            selectBestDownloadableStream(candidates, preference)
        } ?: return null

        val directStream = if (chosen.isNotflixDownloadFile()) {
            chosen
        } else {
            val providerId = DebridSettingsRepository.snapshot().activeResolverProviderId
            if (!chosen.isConfirmedCachedDownload(providerId)) return null
            when (val resolved = DirectDebridPlaybackResolver.resolveToPlayableStream(
                chosen, seasonNum, episodeNum,
            )) {
                is DirectDebridPlayableResult.Success -> resolved.stream
                else -> return null
            }
        }

        if (!directStream.isNotflixDownloadFile()) return null

        return DownloadsRepository.enqueueFromStream(
            contentType = contentType,
            videoId = videoId,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            title = title,
            logo = logo,
            poster = poster,
            background = background,
            seasonNumber = seasonNum,
            episodeNumber = episodeNum,
            episodeTitle = episode.title,
            episodeThumbnail = episode.thumbnail,
            stream = directStream,
            allowMobileData = !wifiOnly,
        )
    }

    fun findNextEpisode(
        episodes: List<MetaVideo>,
        currentSeason: Int,
        currentEpisode: Int,
    ): MetaVideo? {
        val ordered = episodes
            .filter { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
            .sortedWith(compareBy<MetaVideo>({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }))
        val currentIdx = ordered.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        return if (currentIdx in 0 until ordered.lastIndex) {
            ordered[currentIdx + 1]
        } else {
            ordered.firstOrNull { ep ->
                val s = ep.season ?: return@firstOrNull false
                val e = ep.episode ?: return@firstOrNull false
                (s == currentSeason && e > currentEpisode) || s > currentSeason
            }
        }
    }

    /**
     * Called during playback (at >= 70% progress, or on completion as safety net).
     * Strictly triggers ONLY when:
     * 1. Smart Downloads is enabled
     * 2. The episode currently being watched has a local completed download (offline playback)
     * 3. The next episode exists, is not yet downloaded/queued, and is not watched
     */
    fun triggerSmartNextEpisodeIfNeeded(
        contentType: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        currentVideoId: String?,
        currentSeason: Int?,
        currentEpisode: Int?,
        episodes: List<MetaVideo>,
    ) {
        if (currentSeason == null || currentEpisode == null) return
        val settings = NotflixSmartDownloads.ensureLoaded()
        if (!settings.enabled) return

        // Strictly only when the episode being watched is actually downloaded!
        val currentDownload = DownloadsRepository.findPlayableDownload(
            parentMetaId = parentMetaId,
            seasonNumber = currentSeason,
            episodeNumber = currentEpisode,
            videoId = currentVideoId,
        ) ?: return

        val profileId = ProfileRepository.activeProfileId
        val dedupeKey = "$profileId|${parentMetaId.trim()}|$currentSeason|$currentEpisode"
        if (!triggeredSmartNextKeys.add(dedupeKey)) return

        val nextEp = findNextEpisode(episodes, currentSeason, currentEpisode) ?: return
        val nextSeason = nextEp.season ?: return
        val nextEpisodeNum = nextEp.episode ?: return

        if (DownloadsRepository.hasAvailableDownload(parentMetaId, nextSeason, nextEpisodeNum)) return
        if (WatchedRepository.isWatched(
                id = parentMetaId,
                type = parentMetaType,
                season = nextSeason,
                episode = nextEpisodeNum,
            )
        ) {
            return
        }

        val preference = DownloadSourcePreference.fromDownloadItem(currentDownload)
        val currentKey = currentDownload.logicalContentKey
        val nextKey = "${parentMetaId.trim()}|$nextSeason|$nextEpisodeNum"

        backgroundScope.launch {
            try {
                val result = resolveAndEnqueueEpisode(
                    contentType = contentType,
                    parentMetaId = parentMetaId,
                    parentMetaType = parentMetaType,
                    title = title,
                    logo = logo,
                    poster = poster,
                    background = background,
                    episode = nextEp,
                    preference = preference,
                    wifiOnly = settings.wifiOnly,
                )
                if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) {
                    DownloadsRepository.enforceSmartStorageCap(
                        protectedKeys = setOf(currentKey, nextKey),
                    )
                    NuvioToastController.show(
                        getString(Res.string.extras_smart_downloads_next_queued, nextSeason, nextEpisodeNum),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Silent background failure — never disrupt playback
            }
        }
    }

    private fun List<StreamItem>.filterDownloadable(activeProviderId: String?): List<StreamItem> =
        filter { stream ->
            stream.isNotflixDownloadFile() ||
                (stream.isConfirmedCachedDownload(activeProviderId) &&
                    DirectDebridPlaybackResolver.shouldResolveToPlayableStream(stream))
        }.distinct()

    private fun matchesAddon(stream: StreamItem, pref: DownloadSourcePreference): Boolean {
        if (!pref.addonId.isNullOrBlank() && stream.addonId.equals(pref.addonId, ignoreCase = true)) {
            return true
        }
        return !pref.addonName.isNullOrBlank() && stream.addonName.equals(pref.addonName, ignoreCase = true)
    }
}
