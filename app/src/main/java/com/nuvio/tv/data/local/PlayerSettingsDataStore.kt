package com.nuvio.tv.data.local

import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.mobile.isPhoneStore
import com.nuvio.tv.mobile.withoutTvPicture
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.player.LastPlaybackDiagnostics
import com.nuvio.tv.core.player.SubtitleFontStore
import com.nuvio.tv.core.player.SubtitleFonts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.ui.util.languageCodeToName
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class PlayerSettingsDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    internal val profileManager: ProfileManager,
    @ApplicationContext internal val context: Context
) {
    companion object {
        private const val FEATURE = "player_settings"
        internal const val DIAGNOSTICS_FEATURE = "playback_diagnostics"
        internal const val AUDIO_AMPLIFICATION_DB_MIN = 0
        internal const val AUDIO_AMPLIFICATION_DB_MAX = 10
        internal const val CENTER_MIX_LEVEL_DB_MIN = -10
        internal const val CENTER_MIX_LEVEL_DB_MAX = 30
    }

    internal fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    private fun diagnosticsStore(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, DIAGNOSTICS_FEATURE)

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Keys
    internal val playerPreferenceKey = stringPreferencesKey("player_preference")
    internal val notflixPlayerButtonsKey = stringPreferencesKey("notflix_player_buttons")
    internal val internalPlayerEngineKey = stringPreferencesKey("internal_player_engine")
    private val autoSwitchInternalPlayerOnErrorKey = booleanPreferencesKey("auto_switch_internal_player_on_error")
    private val useLibassKey = booleanPreferencesKey("use_libass")
    internal val libassRenderTypeKey = stringPreferencesKey("libass_render_type")
    internal val libassRenderScaleKey = stringPreferencesKey("libass_render_scale")
    internal val libassRenderModeKey = stringPreferencesKey("libass_render_mode")
    internal val decoderPriorityKey = intPreferencesKey("decoder_priority")
    internal val downmixEnabledKey = booleanPreferencesKey("downmix_enabled")
    internal val audioOutputChannelsKey = stringPreferencesKey("audio_output_channels")
    internal val maintainOriginalAudioOnDownmixKey =
        booleanPreferencesKey("maintain_original_audio_on_downmix")
    internal val downmixLfeLevelKey = stringPreferencesKey("downmix_lfe_level")
    private val downmixNormalizationEnabledLegacyKey =
        booleanPreferencesKey("downmix_normalization_enabled")
    internal val tunnelingEnabledKey = booleanPreferencesKey("tunneling_enabled")
    internal val forceOpticalPassthroughKey = booleanPreferencesKey("force_optical_passthrough")
    internal val skipSilenceKey = booleanPreferencesKey("skip_silence")
    internal val nightModeKey = stringPreferencesKey("night_mode")
    internal val audioAmplificationDbKey = intPreferencesKey("audio_amplification_db")
    internal val centerMixLevelDbKey = intPreferencesKey("center_mix_level_db")
    internal val persistAudioAmplificationKey = booleanPreferencesKey("persist_audio_amplification")
    internal val rememberAudioDelayPerDeviceKey = booleanPreferencesKey("remember_audio_delay_per_device")
    internal val rememberVideoZoomKey = booleanPreferencesKey("remember_video_zoom")
    internal val preferredAudioLanguageKey = stringPreferencesKey("preferred_audio_language")
    internal val secondaryPreferredAudioLanguageKey = stringPreferencesKey("secondary_preferred_audio_language")
    internal val loadingOverlayEnabledKey = booleanPreferencesKey("loading_overlay_enabled")
    internal val showPlayerLoadingStatusKey = booleanPreferencesKey("show_player_loading_status")
    internal val playbackIssueReportsEnabledKey = booleanPreferencesKey("playback_issue_reports_enabled")
    internal val pauseOverlayEnabledKey = booleanPreferencesKey("pause_overlay_enabled")
    internal val osdClockEnabledKey = booleanPreferencesKey("osd_clock_enabled")
    internal val skipIntroEnabledKey = booleanPreferencesKey("skip_intro_enabled")
    internal val parentalGuideEnabledKey = booleanPreferencesKey("parental_guide_enabled")
    internal val autoSkipSegmentTypesKey = stringSetPreferencesKey("auto_skip_segment_types")

    // DV Keys
    // NOTE: pref-key STRINGS retain the legacy `experimental_*` names so users upgrading
    // from older versions don't lose their saved DV5/preserve-mapping toggle state. Only
    // the Kotlin var names here and the PlayerSettings field names were de-experimentalized.
    internal val dv5ToDv81EnabledKey = booleanPreferencesKey("experimental_dv5_to_dv81_enabled")
    internal val dv7ToDv81PreserveMappingEnabledKey = booleanPreferencesKey("experimental_dv7_to_dv81_preserve_mapping_enabled")
    internal val dv7HandlingModeKey = stringPreferencesKey("dv7_handling_mode")
    // Legacy "DV7 - HEVC" boolean, read only to migrate existing users to HDR10_BASE_LAYER.
    private val legacyMapDv7ToHevcKey = booleanPreferencesKey("map_dv7_to_hevc")
    internal val dv7LibdoviModeOverrideKey = intPreferencesKey("dv7_libdovi_mode_override")
    internal val stripHdr10PlusSeiKey = booleanPreferencesKey("strip_hdr10plus_sei")
    internal val exoChaptersEnabledKey = booleanPreferencesKey("exo_chapters_enabled")
    internal val chapterTitleEnabledKey = booleanPreferencesKey("chapter_title_enabled")
    internal val mpvHi10pGnextSoftwareFallbackEnabledKey =
        booleanPreferencesKey("mpv_hi10p_gnext_software_fallback_enabled")
    internal val mpvHardwareDecodeModeKey = stringPreferencesKey("mpv_hardware_decode_mode")
    internal val frameRateMatchingKey = booleanPreferencesKey("frame_rate_matching")
    internal val frameRateMatchingModeKey = stringPreferencesKey("frame_rate_matching_mode")
    internal val resolutionMatchingEnabledKey = booleanPreferencesKey("resolution_matching_enabled")
    internal val streamAutoPlayModeKey = stringPreferencesKey("stream_auto_play_mode")
    internal val streamAutoPlaySourceKey = stringPreferencesKey("stream_auto_play_source")
    internal val streamAutoPlaySelectedAddonsKey = stringSetPreferencesKey("stream_auto_play_selected_addons")
    internal val streamAutoPlaySelectedPluginsKey = stringSetPreferencesKey("stream_auto_play_selected_plugins")
    internal val streamAutoPlayRegexKey = stringPreferencesKey("stream_auto_play_regex")
    internal val streamAutoPlayPriorityListKey = stringPreferencesKey("stream_auto_play_priority_list")
    internal val streamAutoPlayPriorityConfigKey = stringPreferencesKey("stream_auto_play_priority_config")
    internal val streamListSortKey = stringPreferencesKey("stream_list_sort")
    internal val streamQualityRulesKey = stringPreferencesKey("stream_quality_rules")
    internal val streamLowQualityGroupsKey = stringPreferencesKey("stream_low_quality_groups")
    internal val postPlayRecommendationsEnabledKey = booleanPreferencesKey("post_play_recommendations_enabled")
    internal val postPlayMovieThresholdPercentKey = intPreferencesKey("post_play_movie_threshold_percent")
    internal val streamAutoPlayNextEpisodeEnabledKey = booleanPreferencesKey("stream_auto_play_next_episode_enabled")
    internal val streamAutoPlayNextEpisodeFallbackEnabledKey = booleanPreferencesKey("stream_auto_play_next_episode_fallback_enabled")
    internal val streamAutoPlayFallbackOnFailureKey = booleanPreferencesKey("stream_auto_play_fallback_on_failure")
    internal val streamAutoPlayFallbackMaxSourcesKey = intPreferencesKey("stream_auto_play_fallback_max_sources")
    internal val streamAutoPlayFallbackStartupTimeoutSecondsKey =
        intPreferencesKey("stream_auto_play_fallback_startup_timeout_seconds")
    internal val streamAutoPlayPreferBingeGroupForNextEpisodeKey = booleanPreferencesKey("stream_auto_play_prefer_bingegroup_next_episode")
    internal val streamAutoPlayReuseBingeGroupKey = booleanPreferencesKey("stream_auto_play_reuse_binge_group")
    internal val streamAutoPlayTimeoutSecondsKey = intPreferencesKey("stream_auto_play_timeout_seconds")
    internal val preloadNextEpisodeSourcesKey = booleanPreferencesKey("preload_next_episode_sources")
    // Best Match replaced "Search Sources Before Play"; the old key is read so an earlier "off" carries over.
    internal val bestMatchKey = booleanPreferencesKey("best_match")
    internal val loadBeforePlayKey = booleanPreferencesKey("load_before_play")
    internal val switchSourcesThatStopKey = booleanPreferencesKey("switch_sources_that_stop")
    private val searchSourcesBeforePlayLegacyKey = booleanPreferencesKey("search_sources_before_play")
    private val migrationAutoPlayBestQualityDefaultDoneKey = booleanPreferencesKey("migration_auto_play_best_quality_default_done")
    internal val stillWatchingEnabledKey = booleanPreferencesKey("still_watching_enabled")
    internal val stillWatchingEpisodeThresholdKey = intPreferencesKey("still_watching_episode_threshold")
    internal val nextEpisodeThresholdModeKey = stringPreferencesKey("next_episode_threshold_mode")
    private val nextEpisodeThresholdPercentLegacyKey = intPreferencesKey("next_episode_threshold_percent")
    private val nextEpisodeThresholdMinutesBeforeEndLegacyKey = intPreferencesKey("next_episode_threshold_minutes_before_end")
    internal val nextEpisodeThresholdPercentKey = floatPreferencesKey("next_episode_threshold_percent_v2")
    internal val nextEpisodeThresholdMinutesBeforeEndKey = floatPreferencesKey("next_episode_threshold_minutes_before_end_v2")
    internal val streamReuseLastLinkEnabledKey = booleanPreferencesKey("stream_reuse_last_link_enabled")
    internal val streamReuseLastLinkCacheHoursKey = intPreferencesKey("stream_reuse_last_link_cache_hours")
    internal val externalPlayerForwardSubtitlesKey = booleanPreferencesKey("external_player_forward_subtitles")
    internal val externalPlayerSendSkipSegmentsKey = booleanPreferencesKey("external_player_send_skip_segments")
    internal val subtitleOrganizationModeKey = stringPreferencesKey("subtitle_organization_mode")

    // Network Keys
    internal val vodCacheEnabledKey = booleanPreferencesKey("vod_cache_enabled")
    internal val vodCacheSizeModeKey = stringPreferencesKey("vod_cache_size_mode")
    internal val vodCacheSizeMbKey = intPreferencesKey("vod_cache_size_mb")
    internal val useParallelConnectionsKey = booleanPreferencesKey("use_parallel_connections")
    internal val bufferEngineEnabledKey = booleanPreferencesKey("buffer_engine_enabled")
    internal val adaptiveVodBufferEnabledKey = booleanPreferencesKey("adaptive_vod_buffer_enabled")
    internal val parallelNetworkEnabledKey = booleanPreferencesKey("parallel_network_enabled")
    internal val allowLargeTargetBufferKey = booleanPreferencesKey("allow_large_target_buffer")
    internal val bufferBudgetManagedKey = booleanPreferencesKey("buffer_budget_managed")
    internal val parallelConnectionCountKey = intPreferencesKey("parallel_connection_count")
    internal val parallelChunkSizeMbKey = intPreferencesKey("parallel_chunk_size_mb")
    internal val parallelChunkSizeKbKey = intPreferencesKey("parallel_chunk_size_kb")
    internal val enableHttp2Key = booleanPreferencesKey("enable_http2")
    private val lastPlaybackDiagnosticsKey = stringPreferencesKey("last_playback_diagnostics_json")

    internal val enableBufferLogsKey = booleanPreferencesKey("enable_buffer_logs")
    internal val resizeModeKey = intPreferencesKey("resize_mode")

    // Subtitle style keys
    internal val subtitlePreferredLanguageKey = stringPreferencesKey("subtitle_preferred_language")
    internal val subtitleSecondaryLanguageKey = stringPreferencesKey("subtitle_secondary_language")
    internal val subtitleUseForcedSubtitlesKey = booleanPreferencesKey("subtitle_use_forced_subtitles")
    internal val subtitleShowOnlyPreferredLanguagesKey = booleanPreferencesKey("subtitle_show_only_preferred_languages")
    internal val subtitleStripSdhKey = booleanPreferencesKey("subtitle_strip_sdh")
    internal val subtitlesOnRewindKey = booleanPreferencesKey("subtitles_on_rewind")
    internal val subtitleSizeKey = intPreferencesKey("subtitle_size")
    internal val subtitleVerticalOffsetKey = intPreferencesKey("subtitle_vertical_offset")
    internal val subtitleBoldKey = booleanPreferencesKey("subtitle_bold")
    internal val subtitleTextColorKey = intPreferencesKey("subtitle_text_color")
    internal val subtitleBackgroundColorKey = intPreferencesKey("subtitle_background_color")
    internal val subtitleOutlineEnabledKey = booleanPreferencesKey("subtitle_outline_enabled")
    internal val subtitleOutlineColorKey = intPreferencesKey("subtitle_outline_color")
    internal val subtitleOutlineWidthKey = intPreferencesKey("subtitle_outline_width")
    internal val subtitleHdrStyleEnabledKey = booleanPreferencesKey("subtitle_hdr_style_enabled")
    internal val subtitleHdrTextColorKey = intPreferencesKey("subtitle_hdr_text_color")
    internal val subtitleHdrBrightnessKey = intPreferencesKey("subtitle_hdr_brightness")
    internal val subtitleHdrDimPlayerControlsKey = booleanPreferencesKey("subtitle_hdr_dim_player_controls")
    internal val subtitleFontIdKey = stringPreferencesKey("subtitle_font_id")
    internal val subtitleBackgroundRadiusKey = intPreferencesKey("subtitle_background_radius")
    internal val subtitleShadowEnabledKey = booleanPreferencesKey("subtitle_shadow_enabled")
    internal val subtitleShadowOpacityKey = intPreferencesKey("subtitle_shadow_opacity")
    internal val subtitleShadowSizeKey = intPreferencesKey("subtitle_shadow_size")
    internal val subtitleSecondStyleKey = stringPreferencesKey("subtitle_second_style")
    internal val subtitleSecondAutoLanguageKey = stringPreferencesKey("subtitle_second_auto_language")
    internal val subtitleCustomizeAssKey = booleanPreferencesKey("subtitle_customize_ass")
    internal val assSubtitleSizeKey = intPreferencesKey("ass_subtitle_size")
    internal val assSubtitleVerticalOffsetKey = intPreferencesKey("ass_subtitle_vertical_offset")
    internal val assSubtitleBoldKey = booleanPreferencesKey("ass_subtitle_bold")
    internal val assSubtitleTextColorKey = intPreferencesKey("ass_subtitle_text_color")
    internal val assSubtitleBackgroundColorKey = intPreferencesKey("ass_subtitle_background_color")
    internal val assSubtitleOutlineEnabledKey = booleanPreferencesKey("ass_subtitle_outline_enabled")
    internal val assSubtitleOutlineColorKey = intPreferencesKey("ass_subtitle_outline_color")
    internal val assSubtitleOutlineWidthKey = intPreferencesKey("ass_subtitle_outline_width")
    internal val assSubtitleFontIdKey = stringPreferencesKey("ass_subtitle_font_id")
    internal val assSubtitleBackgroundRadiusKey = intPreferencesKey("ass_subtitle_background_radius")
    internal val assSubtitleShadowEnabledKey = booleanPreferencesKey("ass_subtitle_shadow_enabled")
    internal val assSubtitleShadowOpacityKey = intPreferencesKey("ass_subtitle_shadow_opacity")
    internal val assSubtitleShadowSizeKey = intPreferencesKey("ass_subtitle_shadow_size")
    internal val subtitleCustomFontIdKey = stringPreferencesKey("subtitle_custom_font_id")

    // Buffer settings keys
    internal val minBufferMsKey = intPreferencesKey("min_buffer_ms")
    internal val maxBufferMsKey = intPreferencesKey("max_buffer_ms")
    internal val bufferForPlaybackMsKey = intPreferencesKey("buffer_for_playback_ms")
    internal val bufferForPlaybackAfterRebufferMsKey = intPreferencesKey("buffer_for_playback_after_rebuffer_ms")
    internal val targetBufferSizeMbKey = intPreferencesKey("target_buffer_size_mb")
    internal val backBufferDurationMsKey = intPreferencesKey("back_buffer_duration_ms")
    internal val retainBackBufferFromKeyframeKey = booleanPreferencesKey("retain_back_buffer_from_keyframe")
    internal val nuvioPerformanceModeEnabledKey = booleanPreferencesKey("nuvio_performance_mode_enabled")

    private val migrationLoadControlDefaultsAlignedDoneKey = booleanPreferencesKey("migration_load_control_defaults_aligned_done")
    private val migrationLoadControlDefaultsRetunedDoneKey = booleanPreferencesKey("migration_load_control_defaults_retuned_done")
    private val migrationLoadControlMinBufferRetunedDoneKey = booleanPreferencesKey("migration_load_control_min_buffer_retuned_done")
    private val migrationVodCacheSplitDoneKey = booleanPreferencesKey("migration_vod_cache_split_done")
    private val migrationQuickerStartDoneKey = booleanPreferencesKey("migration_quicker_start_done")
    private val migrationBackBufferDurationBumpedDoneKey = booleanPreferencesKey("migration_back_buffer_duration_bumped_done")
    private val migrationMaxBufferBumpedDoneKey = booleanPreferencesKey("migration_max_buffer_bumped_done")
    private val migrationTargetBufferSizeBumpedDoneKey = booleanPreferencesKey("migration_target_buffer_size_bumped_done")
    private val migrationAfterRebufferLoweredDoneKey = booleanPreferencesKey("migration_after_rebuffer_lowered_done")
    private val migrationBackBufferDurationReducedDoneKey = booleanPreferencesKey("migration_back_buffer_duration_reduced_done")
    private val migrationTargetBufferSizeReducedDoneKey = booleanPreferencesKey("migration_target_buffer_size_reduced_done")
    private val migrationAllowLargeTargetBufferOffDoneKey = booleanPreferencesKey("migration_allow_large_target_buffer_off_done")
    private val migrationBufferBudgetManagedExoDoneKey = booleanPreferencesKey("migration_buffer_budget_managed_exo_done")
    private val migrationVodCacheBackBufferZeroedDoneKey = booleanPreferencesKey("migration_vod_cache_back_buffer_zeroed_done")
    init {
        ioScope.launch {
            profileManager.activeProfileId.collect { pid ->
                migrateProfile(pid)
            }
        }
    }

    /** True until the app is first updated: only a fresh install has these two times equal. */
    private fun isFreshInstall(): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime == info.lastUpdateTime
    }.getOrDefault(false)

    internal suspend fun migrateProfile(profileId: Int) {
        factory.get(profileId, FEATURE).edit { prefs ->
                // Best quality auto-play is the default on a new install; anyone updating keeps what they have.
                if (prefs[migrationAutoPlayBestQualityDefaultDoneKey] != true) {
                    if (prefs[streamAutoPlayModeKey] == null && isFreshInstall()) {
                        prefs[streamAutoPlayModeKey] = StreamAutoPlayMode.QUALITY_RANK.name
                    }
                    prefs[migrationAutoPlayBestQualityDefaultDoneKey] = true
                }

                val loadControlMigrated = prefs[migrationLoadControlDefaultsAlignedDoneKey] ?: false
                if (!loadControlMigrated) {
                    val currentMin = prefs[minBufferMsKey]
                    val currentMax = prefs[maxBufferMsKey]
                    val legacyDefaultsDetected = (currentMin == null && currentMax == null) || (currentMin == 15_000 && currentMax == 25_000)
                    if (legacyDefaultsDetected) {
                        prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
                        prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
                    }
                    prefs[migrationLoadControlDefaultsAlignedDoneKey] = true
                }

                val loadControlRetuned = prefs[migrationLoadControlDefaultsRetunedDoneKey] ?: false
                if (!loadControlRetuned) {
                    val currentMin = prefs[minBufferMsKey]
                    val currentMax = prefs[maxBufferMsKey]
                    val currentPlayback = prefs[bufferForPlaybackMsKey]
                    val currentPlaybackAfterRebuffer = prefs[bufferForPlaybackAfterRebufferMsKey]
                    val currentTargetBuffer = prefs[targetBufferSizeMbKey]

                    val previousDefaultsDetected = currentMin == 50_000 && currentMax == 50_000 && currentPlayback == 2_500 && currentPlaybackAfterRebuffer == 5_000 && currentTargetBuffer == 0
                    val olderDefaultsDetected = currentMin == 15_000 && currentMax == 25_000

                    if (previousDefaultsDetected || olderDefaultsDetected) {
                        prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
                        prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
                        prefs[bufferForPlaybackMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS
                        prefs[bufferForPlaybackAfterRebufferMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                        prefs[targetBufferSizeMbKey] = BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
                    }
                    prefs[migrationLoadControlDefaultsRetunedDoneKey] = true
                }

                val minBufferRetuned = prefs[migrationLoadControlMinBufferRetunedDoneKey] ?: false
                if (!minBufferRetuned) {
                    val currentMin = prefs[minBufferMsKey]
                    val currentMax = prefs[maxBufferMsKey]
                    val currentPlayback = prefs[bufferForPlaybackMsKey]
                    val currentPlaybackAfterRebuffer = prefs[bufferForPlaybackAfterRebufferMsKey]
                    val currentTargetBuffer = prefs[targetBufferSizeMbKey]
                    val currentBackBuffer = prefs[backBufferDurationMsKey]
                    val currentRetainBackBuffer = prefs[retainBackBufferFromKeyframeKey]

                    val previousRetunedDefaultsDetected = currentMin == 50_000 && currentMax == 50_000 && currentPlayback == BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS && currentPlaybackAfterRebuffer == BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS && currentTargetBuffer == BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB && (currentBackBuffer == null || currentBackBuffer == BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS) && (currentRetainBackBuffer == null || !currentRetainBackBuffer)

                    if (previousRetunedDefaultsDetected) prefs[minBufferMsKey] = BufferSettings.DEFAULT_MIN_BUFFER_MS
                    prefs[migrationLoadControlMinBufferRetunedDoneKey] = true
                }

                // Fork: a saved start buffer of 5 seconds is the old default, written by the steps above.
                if (prefs[migrationQuickerStartDoneKey] != true) {
                    if (prefs[bufferForPlaybackMsKey] == 5_000) prefs[bufferForPlaybackMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS
                    prefs[migrationQuickerStartDoneKey] = true
                }

                // VOD cache split: previously the disk cache was implicitly on with the
                // parallel-network section. Now it has its own toggle, defaulting to on.
                val vodCacheSplitMigrated = prefs[migrationVodCacheSplitDoneKey] ?: false
                if (!vodCacheSplitMigrated) {
                    if (prefs[vodCacheEnabledKey] == null) {
                        prefs[vodCacheEnabledKey] = PlayerSettings.DEFAULT_VOD_CACHE_ENABLED
                    }
                    prefs[migrationVodCacheSplitDoneKey] = true
                }

                // Back buffer bump from prior 10s default.
                val backBufferBumped = prefs[migrationBackBufferDurationBumpedDoneKey] ?: false
                if (!backBufferBumped) {
                    val currentBackBuffer = prefs[backBufferDurationMsKey]
                    if (currentBackBuffer == null || currentBackBuffer == 10_000) {
                        prefs[backBufferDurationMsKey] = BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS
                    }
                    prefs[migrationBackBufferDurationBumpedDoneKey] = true
                }

                // Max buffer bump from prior 30s default.
                val maxBufferBumped = prefs[migrationMaxBufferBumpedDoneKey] ?: false
                if (!maxBufferBumped) {
                    val currentMax = prefs[maxBufferMsKey]
                    if (currentMax == null || currentMax == 30_000) {
                        prefs[maxBufferMsKey] = BufferSettings.DEFAULT_MAX_BUFFER_MS
                    }
                    prefs[migrationMaxBufferBumpedDoneKey] = true
                }

                // Target buffer bump from prior 100MB default.
                val targetBufferBumped = prefs[migrationTargetBufferSizeBumpedDoneKey] ?: false
                if (!targetBufferBumped) {
                    val currentTarget = prefs[targetBufferSizeMbKey]
                    if (currentTarget == null || currentTarget == 100) {
                        prefs[targetBufferSizeMbKey] = BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
                    }
                    prefs[migrationTargetBufferSizeBumpedDoneKey] = true
                }

                // After-rebuffer threshold lowered from prior 5s default for faster resume.
                val afterRebufferLowered = prefs[migrationAfterRebufferLoweredDoneKey] ?: false
                if (!afterRebufferLowered) {
                    val currentAfter = prefs[bufferForPlaybackAfterRebufferMsKey]
                    if (currentAfter == null || currentAfter == 5_000) {
                        prefs[bufferForPlaybackAfterRebufferMsKey] = BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                    }
                    prefs[migrationAfterRebufferLoweredDoneKey] = true
                }

                // Back buffer reduced from interim 30s due to heap pressure on high-bitrate content.
                val backBufferReduced = prefs[migrationBackBufferDurationReducedDoneKey] ?: false
                if (!backBufferReduced) {
                    val currentBack = prefs[backBufferDurationMsKey]
                    if (currentBack == null || currentBack == 30_000) {
                        prefs[backBufferDurationMsKey] = BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS
                    }
                    prefs[migrationBackBufferDurationReducedDoneKey] = true
                }

                // Corrects users from a 125 interim build back to the 150 default.
                val targetBufferCorrected = prefs[migrationTargetBufferSizeReducedDoneKey] ?: false
                if (!targetBufferCorrected) {
                    val currentTarget = prefs[targetBufferSizeMbKey]
                    if (currentTarget == 125) {
                        prefs[targetBufferSizeMbKey] = BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB
                    }
                    prefs[migrationTargetBufferSizeReducedDoneKey] = true
                }

                val allowLargeOff = prefs[migrationAllowLargeTargetBufferOffDoneKey] ?: false
                if (!allowLargeOff) {
                    if (prefs[allowLargeTargetBufferKey] == true) {
                        val safeLimitMb =
                            NuvioExoPlayerPerformanceHelper.getSafeNativeMemoryLimitMb(context)
                        val storedTarget = prefs[targetBufferSizeMbKey]
                        if (storedTarget == null || storedTarget <= safeLimitMb) {
                            prefs[allowLargeTargetBufferKey] = false
                        }
                    }
                    prefs[migrationAllowLargeTargetBufferOffDoneKey] = true
                }

                val budgetManagedExo = prefs[migrationBufferBudgetManagedExoDoneKey] ?: false
                if (!budgetManagedExo) {
                    if (!isNativeMemoryActive(prefs) && prefs[bufferBudgetManagedKey] != true) {
                        prefs[bufferBudgetManagedKey] = true
                    }
                    prefs[migrationBufferBudgetManagedExoDoneKey] = true
                }

                val vodBackBufferZeroed = prefs[migrationVodCacheBackBufferZeroedDoneKey] ?: false
                if (!vodBackBufferZeroed) {
                    if (prefs[vodCacheEnabledKey] == true) prefs[backBufferDurationMsKey] = 0
                    prefs[migrationVodCacheBackBufferZeroedDoneKey] = true
                }

                val min = prefs[minBufferMsKey]
                val max = prefs[maxBufferMsKey]
                if (min != null && max != null && max < min) prefs[maxBufferMsKey] = min

                prefs[vodCacheSizeMbKey]?.let { current ->
                    val normalized = current.coerceIn(PlayerSettings.MIN_VOD_CACHE_SIZE_MB, PlayerSettings.MAX_VOD_CACHE_SIZE_MB)
                    if (normalized != current) prefs[vodCacheSizeMbKey] = normalized
                }
                prefs[vodCacheSizeModeKey]?.let { raw ->
                    val normalized = runCatching { VodCacheSizeMode.valueOf(raw) }.getOrDefault(PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MODE).name
                    if (normalized != raw) prefs[vodCacheSizeModeKey] = normalized
                }

                val preferredAudioLanguage = prefs[preferredAudioLanguageKey]
                if (preferredAudioLanguage != null) {
                    val normalizedPreferredAudioLanguage = normalizeSelectableLanguageCode(preferredAudioLanguage)
                    if (normalizedPreferredAudioLanguage != preferredAudioLanguage) {
                        prefs[preferredAudioLanguageKey] = normalizedPreferredAudioLanguage
                    }
                }

                val secondaryPreferredAudioLanguage = prefs[secondaryPreferredAudioLanguageKey]
                if (secondaryPreferredAudioLanguage != null) {
                    val normalizedSecondaryPreferredAudioLanguage = normalizeSecondaryAudioLanguageCode(secondaryPreferredAudioLanguage)
                    if (normalizedSecondaryPreferredAudioLanguage != secondaryPreferredAudioLanguage) {
                        if (normalizedSecondaryPreferredAudioLanguage != null) prefs[secondaryPreferredAudioLanguageKey] = normalizedSecondaryPreferredAudioLanguage
                        else prefs.remove(secondaryPreferredAudioLanguageKey)
                    }
                }

            val preferredSubtitleLanguage = prefs[subtitlePreferredLanguageKey]
            if (preferredSubtitleLanguage != null) {
                val normalizedPreferredSubtitleLanguage =
                    normalizeSelectableLanguageCode(preferredSubtitleLanguage)
                if (normalizedPreferredSubtitleLanguage != preferredSubtitleLanguage) {
                    prefs[subtitlePreferredLanguageKey] = normalizedPreferredSubtitleLanguage
                }
            }

            val secondarySubtitleLanguage = prefs[subtitleSecondaryLanguageKey]
            if (secondarySubtitleLanguage != null) {
                val normalizedSecondarySubtitleLanguage =
                    normalizeSelectableLanguageCode(secondarySubtitleLanguage)
                if (normalizedSecondarySubtitleLanguage != secondarySubtitleLanguage) {
                    prefs[subtitleSecondaryLanguageKey] = normalizedSecondarySubtitleLanguage
                }
            }

            val normalizedPreferredSubtitleLanguage =
                preferredSubtitleLanguage?.let(::normalizeSelectableLanguageCode)
            val normalizedSecondarySubtitleLanguage =
                secondarySubtitleLanguage?.let(::normalizeSelectableLanguageCode)
            when {
                normalizedPreferredSubtitleLanguage == SUBTITLE_LANGUAGE_FORCED -> {
                    prefs[subtitleUseForcedSubtitlesKey] = true
                    val migratedPreferred = normalizedSecondarySubtitleLanguage
                        ?.takeUnless { it == SUBTITLE_LANGUAGE_FORCED || it == "none" }
                        ?: SubtitleLanguageOption.DEVICE
                    prefs[subtitlePreferredLanguageKey] = migratedPreferred
                    prefs.remove(subtitleSecondaryLanguageKey)
                }
                normalizedSecondarySubtitleLanguage == SUBTITLE_LANGUAGE_FORCED -> {
                    prefs[subtitleUseForcedSubtitlesKey] = true
                    prefs.remove(subtitleSecondaryLanguageKey)
                }
            }
        }
    }

    /**
     * Flow of current player settings
     */
    val playerSettings: Flow<PlayerSettings> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.onStart { migrateProfile(pid) }
    }.map { prefs ->
        try {
            PlayerSettings(
                notflixPlayerButtons = com.nuvio.tv.domain.model.NotflixPlayerActions.decode(prefs[notflixPlayerButtonsKey]),
                playerPreference = prefs[playerPreferenceKey]?.let {
                    runCatching { PlayerPreference.valueOf(it) }.getOrDefault(PlayerPreference.INTERNAL)
                } ?: PlayerPreference.INTERNAL,
                internalPlayerEngine = prefs[internalPlayerEngineKey]?.let {
                    runCatching { InternalPlayerEngine.valueOf(it) }.getOrDefault(InternalPlayerEngine.EXOPLAYER)
                } ?: InternalPlayerEngine.EXOPLAYER,
                autoSwitchInternalPlayerOnError = prefs[autoSwitchInternalPlayerOnErrorKey] ?: false,
                useLibass = prefs[useLibassKey] ?: true,
                libassRenderType = prefs[libassRenderTypeKey]?.let {
                    try { LibassRenderType.valueOf(it) } catch (e: Exception) { LibassRenderType.OVERLAY_OPEN_GL }
                } ?: LibassRenderType.OVERLAY_OPEN_GL,
                libassRenderScale = prefs[libassRenderScaleKey]?.let {
                    try { LibassRenderScale.valueOf(it) } catch (e: Exception) { LibassRenderScale.FULL }
                } ?: LibassRenderScale.FULL,
                libassRenderMode = LibassRenderMode.fromStoredString(prefs[libassRenderModeKey]),
                decoderPriority = prefs[decoderPriorityKey] ?: 1,
                downmixEnabled =
                    prefs[downmixEnabledKey]
                        ?: (
                            prefs[audioOutputChannelsKey] != null ||
                                prefs[maintainOriginalAudioOnDownmixKey] != null ||
                                prefs[downmixNormalizationEnabledLegacyKey] != null
                            ),
                audioOutputChannels = AudioOutputChannels.fromSettingValue(
                    prefs[audioOutputChannelsKey]
                ),
                maintainOriginalAudioOnDownmix =
                    prefs[maintainOriginalAudioOnDownmixKey]
                        ?: !(prefs[downmixNormalizationEnabledLegacyKey] ?: false),
                downmixLfeLevel = DownmixLfeLevel.fromSettingValue(prefs[downmixLfeLevelKey]),
                tunnelingEnabled = prefs[tunnelingEnabledKey] ?: false,
                forceOpticalPassthrough = prefs[forceOpticalPassthroughKey] ?: false,
                skipSilence = prefs[skipSilenceKey] ?: false,
                nightMode = NightMode.fromSettingValue(prefs[nightModeKey]),
                audioAmplificationDb = (prefs[audioAmplificationDbKey] ?: 0).coerceIn(
                    AUDIO_AMPLIFICATION_DB_MIN,
                    AUDIO_AMPLIFICATION_DB_MAX
                ),
                centerMixLevelDb = (prefs[centerMixLevelDbKey] ?: 0).coerceIn(
                    CENTER_MIX_LEVEL_DB_MIN,
                    CENTER_MIX_LEVEL_DB_MAX
                ),
                persistAudioAmplification = prefs[persistAudioAmplificationKey] ?: false,
                rememberAudioDelayPerDevice = prefs[rememberAudioDelayPerDeviceKey] ?: true,
                rememberVideoZoom = prefs[rememberVideoZoomKey] ?: true,
                preferredAudioLanguage = normalizeSelectableLanguageCode(
                    prefs[preferredAudioLanguageKey] ?: AudioLanguageOption.DEVICE
                ),
                secondaryPreferredAudioLanguage = prefs[secondaryPreferredAudioLanguageKey]
                    ?.let(::normalizeSecondaryAudioLanguageCode),
                loadingOverlayEnabled = prefs[loadingOverlayEnabledKey] ?: true,
                showPlayerLoadingStatus = prefs[showPlayerLoadingStatusKey] ?: true,
                playbackIssueReportsEnabled = prefs[playbackIssueReportsEnabledKey] ?: false,
                pauseOverlayEnabled = prefs[pauseOverlayEnabledKey] ?: true,
                pauseScreenParts = PauseScreenPart.enabledIn(prefs),
                osdClockEnabled = prefs[osdClockEnabledKey] ?: true,
                skipIntroEnabled = prefs[skipIntroEnabledKey] ?: true,
                parentalGuideEnabled = prefs[parentalGuideEnabledKey] ?: true,
                autoSkipSegmentTypes = prefs[autoSkipSegmentTypesKey]
                    ?.mapNotNull(AutoSkipSegmentType::fromStoredValue)
                    ?.toSet()
                    ?: emptySet(),
                dv5ToDv81Enabled = prefs[dv5ToDv81EnabledKey] ?: false,
                dv7ToDv81PreserveMappingEnabled = prefs[dv7ToDv81PreserveMappingEnabledKey] ?: false,
                dv7HandlingMode = when {
                    prefs[dv7HandlingModeKey] != null ->
                        Dv7HandlingMode.fromStoredString(prefs[dv7HandlingModeKey])
                    prefs[legacyMapDv7ToHevcKey] == true -> Dv7HandlingMode.HDR10_BASE_LAYER
                    else -> Dv7HandlingMode.AUTO
                },
                dv7LibdoviModeOverride = (prefs[dv7LibdoviModeOverrideKey] ?: -1).coerceIn(-1, 4),
                stripHdr10PlusSei = prefs[stripHdr10PlusSeiKey] ?: false,
                exoChaptersEnabled = prefs[exoChaptersEnabledKey] ?: false,
                chapterTitleEnabled = prefs[chapterTitleEnabledKey] ?: true,
                mpvHi10pGnextSoftwareFallbackEnabled =
                    prefs[mpvHi10pGnextSoftwareFallbackEnabledKey] ?: false,
                mpvHardwareDecodeMode = parseMpvHardwareDecodeMode(prefs[mpvHardwareDecodeModeKey]),
                frameRateMatchingMode = prefs[frameRateMatchingModeKey]?.let {
                    runCatching { FrameRateMatchingMode.valueOf(it) }.getOrNull()
                } ?: if (prefs[frameRateMatchingKey] == true) FrameRateMatchingMode.START_STOP else FrameRateMatchingMode.OFF,
                resolutionMatchingEnabled = prefs[resolutionMatchingEnabledKey] ?: false,
                streamAutoPlayMode = prefs[streamAutoPlayModeKey]?.let {
                    runCatching { StreamAutoPlayMode.valueOf(it) }.getOrDefault(StreamAutoPlayMode.MANUAL)
                } ?: StreamAutoPlayMode.MANUAL,
                streamAutoPlaySource = prefs[streamAutoPlaySourceKey]?.let {
                    runCatching { StreamAutoPlaySource.valueOf(it) }.getOrDefault(StreamAutoPlaySource.ALL_SOURCES)
                } ?: StreamAutoPlaySource.ALL_SOURCES,
                streamAutoPlaySelectedAddons = prefs[streamAutoPlaySelectedAddonsKey] ?: emptySet(),
                streamAutoPlaySelectedPlugins = prefs[streamAutoPlaySelectedPluginsKey] ?: emptySet(),
                streamAutoPlayRegex = prefs[streamAutoPlayRegexKey] ?: "",
                streamAutoPlayPriorityList = priorityRulesFrom(prefs),
                streamAutoPlayPriorityConfig = priorityConfigFrom(prefs),
                streamListSort = prefs[streamListSortKey]?.let {
                    runCatching { StreamListSort.valueOf(it) }.getOrNull()
                } ?: StreamListSort.SOURCE_ORDER,
                streamQualityRules = com.nuvio.tv.core.player.QualityRulesJson.decode(prefs[streamQualityRulesKey]),
                streamLowQualityGroups = prefs[streamLowQualityGroupsKey]?.let {
                    runCatching { com.nuvio.tv.core.player.LowQualityGroups.valueOf(it) }.getOrNull()
                } ?: com.nuvio.tv.core.player.LowQualityGroups.PUSH_DOWN,
                postPlayRecommendationsEnabled = prefs[postPlayRecommendationsEnabledKey] ?: true,
                postPlayMovieThresholdPercent = (prefs[postPlayMovieThresholdPercentKey]
                    ?: PlayerSettings.DEFAULT_POST_PLAY_MOVIE_THRESHOLD_PERCENT).coerceIn(
                    PlayerSettings.MIN_POST_PLAY_MOVIE_THRESHOLD_PERCENT,
                    PlayerSettings.MAX_POST_PLAY_MOVIE_THRESHOLD_PERCENT
                ),
                streamAutoPlayNextEpisodeEnabled = prefs[streamAutoPlayNextEpisodeEnabledKey] ?: true,
                streamAutoPlayNextEpisodeFallbackEnabled = prefs[streamAutoPlayNextEpisodeFallbackEnabledKey] ?: true,
                streamAutoPlayFallbackOnFailure = prefs[streamAutoPlayFallbackOnFailureKey]
                    ?: (prefs[autoSwitchInternalPlayerOnErrorKey] != true), // The two exclude each other.
                switchSourcesThatStop = prefs[switchSourcesThatStopKey] ?: true,
                streamAutoPlayFallbackMaxSources = prefs[streamAutoPlayFallbackMaxSourcesKey]
                    ?.coerceIn(
                        PlayerSettings.MIN_SOURCE_FALLBACK_MAX_SOURCES,
                        PlayerSettings.MAX_SOURCE_FALLBACK_MAX_SOURCES
                    )
                    ?: PlayerSettings.DEFAULT_SOURCE_FALLBACK_MAX_SOURCES,
                streamAutoPlayFallbackStartupTimeoutSeconds = prefs[streamAutoPlayFallbackStartupTimeoutSecondsKey]
                    ?.coerceIn(
                        PlayerSettings.MIN_SOURCE_STARTUP_TIMEOUT_SECONDS,
                        PlayerSettings.MAX_SOURCE_STARTUP_TIMEOUT_SECONDS
                    )
                    ?: PlayerSettings.DEFAULT_SOURCE_STARTUP_TIMEOUT_SECONDS,
                streamAutoPlayPreferBingeGroupForNextEpisode =
                    prefs[streamAutoPlayPreferBingeGroupForNextEpisodeKey] ?: true,
                streamAutoPlayReuseBingeGroup =
                    prefs[streamAutoPlayReuseBingeGroupKey] ?: false,
                streamAutoPlayTimeoutSeconds = PlayerSettings.applyLegacyTimeoutSentinelMigration(
                    prefs[streamAutoPlayTimeoutSecondsKey]
                ),
                preloadNextEpisodeSources = prefs[preloadNextEpisodeSourcesKey] ?: true,
                loadBeforePlay = prefs[loadBeforePlayKey] ?: true,
                bestMatch = prefs[bestMatchKey] ?: prefs[searchSourcesBeforePlayLegacyKey] ?: true,
                stillWatchingEnabled = prefs[stillWatchingEnabledKey] ?: false,
                stillWatchingEpisodeThreshold = prefs[stillWatchingEpisodeThresholdKey]
                    ?.coerceIn(
                        PlayerSettings.MIN_STILL_WATCHING_EPISODE_THRESHOLD,
                        PlayerSettings.MAX_STILL_WATCHING_EPISODE_THRESHOLD
                    )
                    ?: PlayerSettings.DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD,
                nextEpisodeThresholdMode = prefs[nextEpisodeThresholdModeKey]?.let {
                    runCatching { NextEpisodeThresholdMode.valueOf(it) }.getOrDefault(NextEpisodeThresholdMode.PERCENTAGE)
                } ?: NextEpisodeThresholdMode.PERCENTAGE,
                nextEpisodeThresholdPercent = normalizeHalfStep(
                    value = prefs[nextEpisodeThresholdPercentKey]
                        ?: prefs[nextEpisodeThresholdPercentLegacyKey]?.toFloat()
                        ?: 99f,
                    min = 80f,
                    max = 100f
                ),
                nextEpisodeThresholdMinutesBeforeEnd = normalizeHalfStep(
                    value = prefs[nextEpisodeThresholdMinutesBeforeEndKey]
                        ?: prefs[nextEpisodeThresholdMinutesBeforeEndLegacyKey]?.toFloat()
                        ?: 2f,
                    min = 0f,
                    max = 3.5f
                ),
                // Notflix (promoter, 08-11-2026): replaying a title reuses the link it last played instead of re-running the autoplay filters.
                streamReuseLastLinkEnabled = prefs[streamReuseLastLinkEnabledKey] ?: true,
                streamReuseLastLinkCacheHours = (prefs[streamReuseLastLinkCacheHoursKey] ?: 168).coerceIn(1, 168),
                externalPlayerForwardSubtitles = prefs[externalPlayerForwardSubtitlesKey] ?: false,
                externalPlayerSendSkipSegments = prefs[externalPlayerSendSkipSegmentsKey] ?: false,
                subtitleOrganizationMode = parseSubtitleOrganizationMode(prefs[subtitleOrganizationModeKey]),
                vodCacheEnabled = prefs[vodCacheEnabledKey] ?: PlayerSettings.DEFAULT_VOD_CACHE_ENABLED,
                vodCacheSizeMode = prefs[vodCacheSizeModeKey]?.let {
                    runCatching { VodCacheSizeMode.valueOf(it) }.getOrDefault(PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MODE)
                } ?: PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MODE,
                vodCacheSizeMb = (prefs[vodCacheSizeMbKey] ?: PlayerSettings.DEFAULT_VOD_CACHE_SIZE_MB).coerceIn(PlayerSettings.MIN_VOD_CACHE_SIZE_MB, PlayerSettings.MAX_VOD_CACHE_SIZE_MB),
                useParallelConnections = prefs[useParallelConnectionsKey] ?: PlayerSettings.DEFAULT_USE_PARALLEL_CONNECTIONS,
                bufferEngineEnabled = prefs[bufferEngineEnabledKey] ?: false,
                adaptiveVodBufferEnabled = prefs[adaptiveVodBufferEnabledKey] ?: false,
                parallelNetworkEnabled = prefs[parallelNetworkEnabledKey] ?: false,
                allowLargeTargetBuffer = prefs[allowLargeTargetBufferKey] ?: PlayerSettings.DEFAULT_ALLOW_LARGE_TARGET_BUFFER,
                bufferBudgetManaged = prefs[bufferBudgetManagedKey] ?: PlayerSettings.DEFAULT_BUFFER_BUDGET_MANAGED,
                parallelConnectionCount = run {
                    val isNativeMemory = isNativeMemoryActive(prefs)
                    val defaultConnectionCount = PlayerSettings.DEFAULT_PARALLEL_CONNECTION_COUNT
                    val maxConnectionCount = if (isNativeMemory) 16 else PlayerSettings.MAX_PARALLEL_CONNECTION_COUNT
                    (prefs[parallelConnectionCountKey] ?: defaultConnectionCount).coerceIn(PlayerSettings.MIN_PARALLEL_CONNECTION_COUNT, maxConnectionCount)
                },
                parallelChunkSizeKb = run {
                    val savedKb = prefs[parallelChunkSizeKbKey]
                    if (savedKb != null) {
                        savedKb.coerceIn(PlayerSettings.MIN_PARALLEL_CHUNK_SIZE_KB, PlayerSettings.MAX_PARALLEL_CHUNK_SIZE_KB)
                    } else {
                        val savedMb = (prefs[parallelChunkSizeMbKey] ?: 16).coerceIn(8, 128)
                        savedMb * 1024
                    }
                },
                enableBufferLogs = prefs[enableBufferLogsKey] ?: false,
                resizeMode = (prefs[resizeModeKey] ?: 0).coerceIn(0, 4),
                enableHttp2 = prefs[enableHttp2Key] ?: PlayerSettings.DEFAULT_ENABLE_HTTP2,
                nuvioPerformanceModeEnabled = (prefs[nuvioPerformanceModeEnabledKey] ?: PlayerSettings.DEFAULT_NUVIO_PERFORMANCE_MODE_ENABLED) &&
                        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O,
                subtitleStyle = run {
                    val resolvedPreferredLanguage = resolveSubtitlePreferredLanguage(
                        prefs[subtitlePreferredLanguageKey],
                        prefs[subtitleSecondaryLanguageKey]
                    )
                    SubtitleStyleSettings(
                        preferredLanguage = resolvedPreferredLanguage.languageCode,
                        isPreferredLanguageSystemDefault = resolvedPreferredLanguage.isSystemDefault,
                        secondaryPreferredLanguage = prefs[subtitleSecondaryLanguageKey]
                            ?.let(::normalizeSelectableLanguageCode)
                            ?.takeUnless { it == SUBTITLE_LANGUAGE_FORCED },
                        useForcedSubtitles = (prefs[subtitleUseForcedSubtitlesKey] ?: true) ||
                            prefs[subtitlePreferredLanguageKey]?.let(::normalizeSelectableLanguageCode) == SUBTITLE_LANGUAGE_FORCED ||
                            prefs[subtitleSecondaryLanguageKey]?.let(::normalizeSelectableLanguageCode) == SUBTITLE_LANGUAGE_FORCED,
                        showOnlyPreferredLanguages = prefs[subtitleShowOnlyPreferredLanguagesKey] ?: false,
                        stripSdh = prefs[subtitleStripSdhKey] ?: false,
                        subtitlesOnRewind = prefs[subtitlesOnRewindKey] ?: false,
                        size = prefs[subtitleSizeKey] ?: 100,
                        verticalOffset = prefs[subtitleVerticalOffsetKey] ?: 5,
                        bold = prefs[subtitleBoldKey] ?: false,
                        textColor = prefs[subtitleTextColorKey] ?: Color.White.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
                        backgroundColor = prefs[subtitleBackgroundColorKey] ?: Color.Transparent.toArgb(),
                        outlineEnabled = prefs[subtitleOutlineEnabledKey] ?: true,
                        outlineColor = prefs[subtitleOutlineColorKey] ?: Color.Black.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
                        outlineWidth = (prefs[subtitleOutlineWidthKey] ?: SubtitleStyleSettings.OUTLINE_WIDTH_DEFAULT)
                            .coerceIn(SubtitleStyleSettings.OUTLINE_WIDTH_MIN, SubtitleStyleSettings.OUTLINE_WIDTH_MAX),
                        hdrStyleEnabled = prefs[subtitleHdrStyleEnabledKey] ?: false,
                        hdrTextColor = prefs[subtitleHdrTextColorKey] ?: Color.White.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
                        hdrBrightness = prefs[subtitleHdrBrightnessKey] ?: SubtitleStyleSettings.HDR_BRIGHTNESS_DEFAULT,
                        hdrDimPlayerControls = prefs[subtitleHdrDimPlayerControlsKey] ?: false,
                        fontId = SubtitleFontStore.get(context).currentId(prefs[subtitleFontIdKey] ?: SubtitleFonts.DEFAULT),
                        backgroundRadius = (prefs[subtitleBackgroundRadiusKey] ?: 0)
                            .coerceIn(0, SubtitleStyleSettings.BACKGROUND_RADIUS_MAX),
                        shadowEnabled = prefs[subtitleShadowEnabledKey] ?: false,
                        shadowOpacity = (prefs[subtitleShadowOpacityKey] ?: SubtitleStyleSettings.SHADOW_OPACITY_DEFAULT)
                            .coerceIn(0, 100),
                        shadowSize = (prefs[subtitleShadowSizeKey] ?: SubtitleStyleSettings.SHADOW_SIZE_DEFAULT)
                            .coerceIn(SubtitleStyleSettings.SHADOW_SIZE_MIN, SubtitleStyleSettings.SHADOW_SIZE_MAX),
                        customFontId = prefs[subtitleCustomFontIdKey]?.takeIf { it.isNotBlank() }
                    )
                },
                secondSubtitleStyle = SecondSubtitleStyle.decode(prefs[subtitleSecondStyleKey]),
                secondSubtitleAutoLanguage = prefs[subtitleSecondAutoLanguageKey],
                bufferSettings = BufferSettings(
                    minBufferMs = prefs[minBufferMsKey] ?: BufferSettings.DEFAULT_MIN_BUFFER_MS,
                    maxBufferMs = prefs[maxBufferMsKey] ?: BufferSettings.DEFAULT_MAX_BUFFER_MS,
                    bufferForPlaybackMs = prefs[bufferForPlaybackMsKey] ?: BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                    bufferForPlaybackAfterRebufferMs = prefs[bufferForPlaybackAfterRebufferMsKey] ?: BufferSettings.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                    targetBufferSizeMb = prefs[targetBufferSizeMbKey]?.coerceAtLeast(0) ?: BufferSettings.DEFAULT_TARGET_BUFFER_SIZE_MB,
                    backBufferDurationMs = prefs[backBufferDurationMsKey] ?: BufferSettings.DEFAULT_BACK_BUFFER_DURATION_MS,
                    retainBackBufferFromKeyframe = prefs[retainBackBufferFromKeyframeKey] ?: false
                )
            ).withAssSubtitleStyle(prefs).withoutTvPicture(isPhoneStore(context))
        } catch (e: ClassCastException) {
            Log.w("PlayerSettingsDataStore", "Corrupt preference value, using defaults", e)
            PlayerSettings()
        }
        }

    val useLibass: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.onStart { migrateProfile(pid) }
    }.map { prefs ->
        prefs[useLibassKey] ?: true
    }

    val libassRenderType: Flow<LibassRenderType> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.onStart { migrateProfile(pid) }
    }.map { prefs ->
        prefs[libassRenderTypeKey]?.let {
            try { LibassRenderType.valueOf(it) } catch (e: Exception) { LibassRenderType.OVERLAY_OPEN_GL }
        } ?: LibassRenderType.OVERLAY_OPEN_GL
    }
    val lastPlaybackDiagnostics: Flow<LastPlaybackDiagnostics> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, DIAGNOSTICS_FEATURE).data
            .catch { e ->
                if (e is IOException) {
                    Log.w("PlayerSettingsDataStore", "Failed to read playback diagnostics, using EMPTY", e)
                    emit(emptyPreferences())
                } else {
                    throw e
                }
            }
            .map { prefs ->
                val json = try {
                    prefs[lastPlaybackDiagnosticsKey]
                } catch (e: ClassCastException) {
                    Log.w("PlayerSettingsDataStore", "Corrupt playback diagnostics preference value, using EMPTY", e)
                    null
                }
                if (json.isNullOrBlank()) LastPlaybackDiagnostics.EMPTY
                else LastPlaybackDiagnostics.fromJson(json)
            }
    }

    // Player preference setter

    suspend fun setAutoSwitchInternalPlayerOnError(enabled: Boolean) {
        store().edit { prefs ->
            prefs[autoSwitchInternalPlayerOnErrorKey] = enabled
        }
    }

    // Audio settings setters

    internal data class ResolvedSubtitlePreferredLanguage(
        val languageCode: String,
        val isSystemDefault: Boolean
    )

    /**
     * Set whether to use libass for ASS/SSA subtitle rendering
     */
    suspend fun setUseLibass(enabled: Boolean) {
        store().edit { prefs ->
            prefs[useLibassKey] = enabled
        }
    }

    // Subtitle styles
    suspend fun setSubtitlePreferredLanguage(language: String) {
        store().edit { prefs ->
            prefs[subtitlePreferredLanguageKey] = normalizeSelectableLanguageCode(language.ifBlank { SubtitleLanguageOption.DEVICE })
            clearShowOnlyPreferredWithoutLanguage(prefs)
        }
    }
    suspend fun setSubtitleSize(size: Int, ass: Boolean = false) {
        store().edit { it[if (ass) assSubtitleSizeKey else subtitleSizeKey] = size.coerceIn(50, 200) }
    }
    private fun PlayerSettings.withAssSubtitleStyle(prefs: Preferences): PlayerSettings {
        val defaults = SubtitleStyleSettings()
        return copy(
            assSubtitleStyle = subtitleStyle.copy(
                size = prefs[assSubtitleSizeKey] ?: SubtitleStyleSettings.ASS_SIZE_DEFAULT,
                verticalOffset = prefs[assSubtitleVerticalOffsetKey] ?: defaults.verticalOffset,
                bold = prefs[assSubtitleBoldKey] ?: defaults.bold,
                textColor = prefs[assSubtitleTextColorKey] ?: defaults.textColor, // theme-check: ok (the user's subtitle colour, not the app's)
                backgroundColor = prefs[assSubtitleBackgroundColorKey] ?: defaults.backgroundColor,
                outlineEnabled = prefs[assSubtitleOutlineEnabledKey] ?: defaults.outlineEnabled,
                outlineColor = prefs[assSubtitleOutlineColorKey] ?: defaults.outlineColor, // theme-check: ok (the user's subtitle colour, not the app's)
                outlineWidth = (prefs[assSubtitleOutlineWidthKey] ?: defaults.outlineWidth)
                    .coerceIn(SubtitleStyleSettings.OUTLINE_WIDTH_MIN, SubtitleStyleSettings.OUTLINE_WIDTH_MAX),
                fontId = SubtitleFontStore.get(context).currentId(prefs[assSubtitleFontIdKey] ?: defaults.fontId),
                backgroundRadius = (prefs[assSubtitleBackgroundRadiusKey] ?: defaults.backgroundRadius)
                    .coerceIn(0, SubtitleStyleSettings.BACKGROUND_RADIUS_MAX),
                shadowEnabled = prefs[assSubtitleShadowEnabledKey] ?: defaults.shadowEnabled,
                shadowOpacity = (prefs[assSubtitleShadowOpacityKey] ?: defaults.shadowOpacity).coerceIn(0, 100),
                shadowSize = (prefs[assSubtitleShadowSizeKey] ?: defaults.shadowSize)
                    .coerceIn(SubtitleStyleSettings.SHADOW_SIZE_MIN, SubtitleStyleSettings.SHADOW_SIZE_MAX),
                customizeAss = prefs[subtitleCustomizeAssKey] ?: false
            )
        )
    }

    suspend fun setLastPlaybackDiagnostics(diagnostics: LastPlaybackDiagnostics) {
        diagnosticsStore().edit { it[lastPlaybackDiagnosticsKey] = diagnostics.toJson() }
    }
    val nuvioPerformanceModeEnabled: Flow<Boolean> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            (prefs[nuvioPerformanceModeEnabledKey] ?: PlayerSettings.DEFAULT_NUVIO_PERFORMANCE_MODE_ENABLED) &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
        }
    }
}
