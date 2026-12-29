package com.nuvio.tv.data.local

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.nuvio.tv.core.player.SubtitleFonts
import com.nuvio.tv.ui.util.languageCodeToName

/**
 * Available subtitle languages
 */
data class SubtitleLanguage(
    val code: String,
    val name: String
)

val SubtitleLanguage.displayName: String
    get() = languageCodeToName(code)

const val SUBTITLE_LANGUAGE_FORCED = "forced"

object SubtitleLanguageOption {
    const val DEVICE = "device"
}

val AVAILABLE_SUBTITLE_LANGUAGES = listOf(
    SubtitleLanguage("af", "Afrikaans"),
    SubtitleLanguage("sq", "Albanian"),
    SubtitleLanguage("am", "Amharic"),
    SubtitleLanguage("ar", "Arabic"),
    SubtitleLanguage("hy", "Armenian"),
    SubtitleLanguage("az", "Azerbaijani"),
    SubtitleLanguage("eu", "Basque"),
    SubtitleLanguage("be", "Belarusian"),
    SubtitleLanguage("bn", "Bengali"),
    SubtitleLanguage("bs", "Bosnian"),
    SubtitleLanguage("bg", "Bulgarian"),
    SubtitleLanguage("my", "Burmese"),
    SubtitleLanguage("ca", "Catalan"),
    SubtitleLanguage("zh", "Chinese"),
    SubtitleLanguage("zh-CN", "Chinese (Simplified)"),
    SubtitleLanguage("zh-TW", "Chinese (Traditional)"),
    SubtitleLanguage("hr", "Croatian"),
    SubtitleLanguage("cs", "Czech"),
    SubtitleLanguage("da", "Danish"),
    SubtitleLanguage("nl", "Dutch"),
    SubtitleLanguage("en", "English"),
    SubtitleLanguage("et", "Estonian"),
    SubtitleLanguage("tl", "Filipino"),
    SubtitleLanguage("fi", "Finnish"),
    SubtitleLanguage("fr", "French"),
    SubtitleLanguage("gl", "Galician"),
    SubtitleLanguage("ka", "Georgian"),
    SubtitleLanguage("de", "German"),
    SubtitleLanguage("el", "Greek"),
    SubtitleLanguage("gu", "Gujarati"),
    SubtitleLanguage("he", "Hebrew"),
    SubtitleLanguage("hi", "Hindi"),
    SubtitleLanguage("hu", "Hungarian"),
    SubtitleLanguage("is", "Icelandic"),
    SubtitleLanguage("id", "Indonesian"),
    SubtitleLanguage("ga", "Irish"),
    SubtitleLanguage("it", "Italian"),
    SubtitleLanguage("ja", "Japanese"),
    SubtitleLanguage("kn", "Kannada"),
    SubtitleLanguage("kk", "Kazakh"),
    SubtitleLanguage("km", "Khmer"),
    SubtitleLanguage("ko", "Korean"),
    SubtitleLanguage("lo", "Lao"),
    SubtitleLanguage("lv", "Latvian"),
    SubtitleLanguage("lt", "Lithuanian"),
    SubtitleLanguage("mk", "Macedonian"),
    SubtitleLanguage("ms", "Malay"),
    SubtitleLanguage("ml", "Malayalam"),
    SubtitleLanguage("mt", "Maltese"),
    SubtitleLanguage("mr", "Marathi"),
    SubtitleLanguage("mn", "Mongolian"),
    SubtitleLanguage("ne", "Nepali"),
    SubtitleLanguage("no", "Norwegian"),
    SubtitleLanguage("pa", "Punjabi"),
    SubtitleLanguage("fa", "Persian"),
    SubtitleLanguage("pl", "Polish"),
    SubtitleLanguage("pt", "Portuguese (Portugal)"),
    SubtitleLanguage("pt-br", "Portuguese (Brazil)"),
    SubtitleLanguage("ro", "Romanian"),
    SubtitleLanguage("ru", "Russian"),
    SubtitleLanguage("sr", "Serbian"),
    SubtitleLanguage("si", "Sinhala"),
    SubtitleLanguage("sk", "Slovak"),
    SubtitleLanguage("sl", "Slovenian"),
    SubtitleLanguage("es", "Spanish"),
    SubtitleLanguage("es-419", "Spanish (Latin America)"),
    SubtitleLanguage("sw", "Swahili"),
    SubtitleLanguage("sv", "Swedish"),
    SubtitleLanguage("ta", "Tamil"),
    SubtitleLanguage("te", "Telugu"),
    SubtitleLanguage("th", "Thai"),
    SubtitleLanguage("tr", "Turkish"),
    SubtitleLanguage("uk", "Ukrainian"),
    SubtitleLanguage("ur", "Urdu"),
    SubtitleLanguage("uz", "Uzbek"),
    SubtitleLanguage("vi", "Vietnamese"),
    SubtitleLanguage("cy", "Welsh"),
    SubtitleLanguage("zu", "Zulu")
)

val AVAILABLE_TMDB_LANGUAGES = AVAILABLE_SUBTITLE_LANGUAGES + listOf(
    SubtitleLanguage("en-AU", "English (Australia)"),
    SubtitleLanguage("en-CA", "English (Canada)"),
    SubtitleLanguage("en-GB", "English (United Kingdom)"),
)

internal fun isSubtitleLanguageChoice(language: String?): Boolean {
    val normalized = language?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
    return normalized != "none" && normalized != SUBTITLE_LANGUAGE_FORCED
}

/**
 * Data class representing subtitle style settings
 */
data class SubtitleStyleSettings(
    val preferredLanguage: String = "en",
    val isPreferredLanguageSystemDefault: Boolean = true,
    val secondaryPreferredLanguage: String? = null,
    val useForcedSubtitles: Boolean = true,
    val showOnlyPreferredLanguages: Boolean = false,
    val stripSdh: Boolean = true,
    val size: Int = 120, // Percentage (50-200)
    val verticalOffset: Int = 5, // Percentage from bottom (-20 to 50)
    val bold: Boolean = false,
    val textColor: Int = Color.White.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
    val backgroundColor: Int = Color.Transparent.toArgb(),
    val outlineEnabled: Boolean = true,
    val outlineColor: Int = Color.Black.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
    val outlineWidth: Int = OUTLINE_WIDTH_DEFAULT, // 1-5
    val hdrStyleEnabled: Boolean = false,
    val hdrTextColor: Int = Color.White.toArgb(), // theme-check: ok (the user's subtitle colour, not the app's)
    val hdrBrightness: Int = HDR_BRIGHTNESS_DEFAULT, // 0-100, see hdrBrightnessFactor
    val hdrDimPlayerControls: Boolean = false,
    val fontId: String = SubtitleFonts.DEFAULT,
    val backgroundRadius: Int = 0,
    val shadowEnabled: Boolean = false,
    val shadowOpacity: Int = SHADOW_OPACITY_DEFAULT,
    val shadowSize: Int = SHADOW_SIZE_DEFAULT,
    val fileColorBrightness: Float = 1f,
    val customizeAss: Boolean = false,
    /** Short rewinds with subtitles off show them until playback is back where it was. */
    val subtitlesOnRewind: Boolean = false,
    /** Notflix: a font file imported from Notflix Settings (null = the built-in choice above). */
    val customFontId: String? = null
) {
    val hasPreferredSubtitleLanguage: Boolean
        get() = isSubtitleLanguageChoice(preferredLanguage) || isSubtitleLanguageChoice(secondaryPreferredLanguage)

    val filtersToPreferredLanguages: Boolean
        get() = showOnlyPreferredLanguages && hasPreferredSubtitleLanguage

    /**
     * The style to render with: on HDR/Dolby Vision video with the override enabled, the HDR text
     * color replaces the text color and every subtitle color is dimmed by the HDR brightness.
     */
    fun forVideo(isHdrVideo: Boolean): SubtitleStyleSettings {
        if (!isHdrVideo || !hdrStyleEnabled) return this
        val factor = hdrBrightnessFactor(hdrBrightness)
        return copy(
            textColor = scaleColorBrightness(hdrTextColor, factor),
            backgroundColor = scaleColorBrightness(backgroundColor, factor),
            outlineColor = scaleColorBrightness(outlineColor, factor),
            fileColorBrightness = factor
        )
    }

    /**
     * Brightness factor for the player controls and menus drawn over the video: the HDR brightness
     * on HDR/Dolby Vision video when both HDR options are enabled, otherwise full brightness.
     */
    fun playerControlsBrightness(isHdrVideo: Boolean): Float {
        if (!isHdrVideo || !hdrStyleEnabled || !hdrDimPlayerControls) return 1f
        return hdrBrightnessFactor(hdrBrightness)
    }

    /** The style the in-player editors show: on HDR video with the override enabled, its text color is the HDR one. */
    fun editableForVideo(isHdrVideo: Boolean): SubtitleStyleSettings {
        if (!isHdrVideo || !hdrStyleEnabled) return this
        return copy(textColor = hdrTextColor)
    }

    companion object {
        const val ASS_SIZE_DEFAULT = 100
        const val HDR_BRIGHTNESS_MIN = 0
        const val HDR_BRIGHTNESS_MAX = 100
        const val HDR_BRIGHTNESS_DEFAULT = 40
        const val BACKGROUND_RADIUS_MAX = 24
        const val OUTLINE_WIDTH_MIN = 1
        const val OUTLINE_WIDTH_MAX = 5
        const val OUTLINE_WIDTH_DEFAULT = 2
        const val SHADOW_OPACITY_DEFAULT = 75
        const val SHADOW_SIZE_MIN = 1
        const val SHADOW_SIZE_MAX = 8
        const val SHADOW_SIZE_DEFAULT = 2

        /** Maps the 0-100 setting onto 30%-100% of full brightness, so 0 still leaves readable text. */
        private fun hdrBrightnessFactor(brightness: Int): Float =
            (0.7f * brightness.coerceIn(HDR_BRIGHTNESS_MIN, HDR_BRIGHTNESS_MAX) + 30f) / 100f

        private fun scaleColorBrightness(color: Int, factor: Float): Int {
            val alpha = (color ushr 24) and 0xFF
            val red = (((color shr 16) and 0xFF) * factor).toInt()
            val green = (((color shr 8) and 0xFF) * factor).toInt()
            val blue = ((color and 0xFF) * factor).toInt()
            return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }
    }
}

/**
 * Data class representing buffer settings
 */
data class BufferSettings(
    val minBufferMs: Int = DEFAULT_MIN_BUFFER_MS,
    val maxBufferMs: Int = DEFAULT_MAX_BUFFER_MS,
    val bufferForPlaybackMs: Int = DEFAULT_BUFFER_FOR_PLAYBACK_MS,
    val bufferForPlaybackAfterRebufferMs: Int = DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
    val targetBufferSizeMb: Int = DEFAULT_TARGET_BUFFER_SIZE_MB,
    val backBufferDurationMs: Int = DEFAULT_BACK_BUFFER_DURATION_MS,
    val retainBackBufferFromKeyframe: Boolean = false
) {
    companion object {
        const val DEFAULT_MIN_BUFFER_MS = 15_000
        const val DEFAULT_MAX_BUFFER_MS = 45_000
        /** Fork: 5 seconds until 1.3.0 beta 2; a stall still waits for more ([DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS]). */
        const val DEFAULT_BUFFER_FOR_PLAYBACK_MS = 1_500
        const val DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
        const val DEFAULT_TARGET_BUFFER_SIZE_MB: Int = 50
        const val DEFAULT_BACK_BUFFER_DURATION_MS = 0
    }
}

/**
 * Available audio language options
 */
object AudioLanguageOption {
    const val DEFAULT = "default"  // Use media file default
    const val DEVICE = "device"    // Use device locale
    const val ORIGINAL = "original"  // Use content's original language (from TMDB)
}

enum class AudioOutputChannels(
    val settingValue: String,
    val displayLabel: String,
    val channelCount: Int,
    val ffmpegLayoutName: String
) {
    CHANNELS_2_0("2.0", "2.0", 2, "stereo"),
    CHANNELS_2_1("2.1", "2.1", 3, "2.1"),
    CHANNELS_3_0("3.0", "3.0", 3, "3.0"),
    CHANNELS_3_1("3.1", "3.1", 4, "3.1"),
    CHANNELS_4_0("4.0", "4.0", 4, "4.0"),
    CHANNELS_4_1("4.1", "4.1", 5, "4.1"),
    CHANNELS_5_0("5.0", "5.0", 5, "5.0"),
    CHANNELS_5_1("5.1", "5.1", 6, "5.1"),
    CHANNELS_7_0("7.0", "7.0", 7, "7.0"),
    CHANNELS_7_1("7.1", "7.1", 8, "7.1");

    val hasLfe: Boolean get() = settingValue.endsWith(".1")

    companion object {
        val default = CHANNELS_7_1

        fun fromSettingValue(value: String?): AudioOutputChannels {
            return entries.firstOrNull { it.settingValue == value } ?: default
        }
    }
}

/** LFE share mixed into the other channels when the downmix layout has no LFE channel. */
enum class DownmixLfeLevel(val settingValue: String, val level: Float) {
    OFF("off", 0f),
    HALF("50", 0.5f),
    FULL("100", 1f);

    companion object {
        fun fromSettingValue(value: String?): DownmixLfeLevel {
            return entries.firstOrNull { it.settingValue == value } ?: OFF
        }
    }
}

enum class NightMode(val settingValue: String) {
    OFF("off"),
    LIGHT("light"),
    MEDIUM("medium"),
    STRONG("strong");

    companion object {
        fun fromSettingValue(value: String?): NightMode {
            return entries.firstOrNull { it.settingValue == value } ?: OFF
        }
    }
}

/**
 * Data class representing player settings
 */
data class PlayerSettings(
    val playerPreference: PlayerPreference = PlayerPreference.INTERNAL,
    val internalPlayerEngine: InternalPlayerEngine = InternalPlayerEngine.EXOPLAYER,
    val autoSwitchInternalPlayerOnError: Boolean = false,
    val useLibass: Boolean = true,
    val libassRenderType: LibassRenderType = LibassRenderType.OVERLAY_OPEN_GL,
    val libassRenderScale: LibassRenderScale = LibassRenderScale.FULL,
    val libassRenderMode: LibassRenderMode = LibassRenderMode.DEFAULT,
    val subtitleStyle: SubtitleStyleSettings = SubtitleStyleSettings(),
    /** Dual subtitles: the second line's own look (follows the main style where left null). */
    val secondSubtitleStyle: SecondSubtitleStyle = SecondSubtitleStyle(),
    /** Dual subtitles: turn the second line on in this language when a video has it (ours). */
    val secondSubtitleAutoLanguage: String? = null,
    val assSubtitleStyle: SubtitleStyleSettings = SubtitleStyleSettings(size = SubtitleStyleSettings.ASS_SIZE_DEFAULT),
    val bufferSettings: BufferSettings = BufferSettings(),
    // Audio settings
    val decoderPriority: Int = 1, // EXTENSION_RENDERER_MODE_ON (0=off, 1=on, 2=prefer)
    val downmixEnabled: Boolean = false,
    val audioOutputChannels: AudioOutputChannels = AudioOutputChannels.default,
    val maintainOriginalAudioOnDownmix: Boolean = true,
    val downmixLfeLevel: DownmixLfeLevel = DownmixLfeLevel.OFF,
    val tunnelingEnabled: Boolean = false,
    val forceOpticalPassthrough: Boolean = false,
    val skipSilence: Boolean = false,
    val nightMode: NightMode = NightMode.OFF,
    val audioAmplificationDb: Int = 0,
    val centerMixLevelDb: Int = 0,
    val persistAudioAmplification: Boolean = false,
    val rememberAudioDelayPerDevice: Boolean = true,
    /** Manual zoom is saved per show/title, so the next episode opens with the same zoom. */
    val rememberVideoZoom: Boolean = true,
    val preferredAudioLanguage: String = AudioLanguageOption.DEVICE,
    val secondaryPreferredAudioLanguage: String? = null,
    val loadingOverlayEnabled: Boolean = true,
    val showPlayerLoadingStatus: Boolean = true,
    val playbackIssueReportsEnabled: Boolean = false,
    val pauseOverlayEnabled: Boolean = true,
    val pauseScreenParts: Set<PauseScreenPart> = PauseScreenPart.entries.toSet(),
    val osdClockEnabled: Boolean = true,
    val skipIntroEnabled: Boolean = true,
    val parentalGuideEnabled: Boolean = true,
    val autoSkipSegmentTypes: Set<AutoSkipSegmentType> = emptySet(),
    // Dolby Vision settings (libdovi conversion). dv7HandlingMode == HDR10_BASE_LAYER
    // replaces the legacy mapDV7ToHevc boolean (strip DV7, play HEVC base layer).
    val dv5ToDv81Enabled: Boolean = false,
    val dv7ToDv81PreserveMappingEnabled: Boolean = false,
    val dv7HandlingMode: Dv7HandlingMode = Dv7HandlingMode.AUTO,
    // Experimental libdovi conversion-mode override. -1 = auto (use the
    // profile-driven auto-pick); 0..4 = force that exact libdovi mode
    // (0 copy, 1 MEL, 2 8.1 no-op, 3 8.4 static, 4 8.1 preserve-mapping).
    // Only honored when dv7HandlingMode is OFF or DV81_LIBDOVI.
    val dv7LibdoviModeOverride: Int = -1,
    val stripHdr10PlusSei: Boolean = false,
    /**
     * Chapters on the progress bar and in the chapters panel, for both engines. ExoPlayer reads
     * Matroska chapters itself over HTTP; mpv lists them. Chapters still feed skip intro when off.
     */
    val exoChaptersEnabled: Boolean = false,
    /** The current chapter's title above the progress bar, when chapters are shown. */
    val chapterTitleEnabled: Boolean = true,
    val mpvHi10pGnextSoftwareFallbackEnabled: Boolean = false,
    val mpvHardwareDecodeMode: MpvHardwareDecodeMode = MpvHardwareDecodeMode.HARDWARE_DIRECT,
    // Display settings
    val frameRateMatchingMode: FrameRateMatchingMode = FrameRateMatchingMode.OFF,
    val resolutionMatchingEnabled: Boolean = false,
    // Stream selection settings
    val streamAutoPlayMode: StreamAutoPlayMode = StreamAutoPlayMode.MANUAL,
    val streamAutoPlaySource: StreamAutoPlaySource = StreamAutoPlaySource.ALL_SOURCES,
    val streamAutoPlaySelectedAddons: Set<String> = emptySet(),
    val streamAutoPlaySelectedPlugins: Set<String> = emptySet(),
    val streamAutoPlayRegex: String = "",
    val streamAutoPlayPriorityList: List<StreamAutoPlayPriorityRule> = emptyList(),
    val streamAutoPlayPriorityConfig: StreamAutoPlayPriorityConfig = StreamAutoPlayPriorityConfig(),
    // Best quality auto-play and the source list order (Quality rules apply to every source).
    val streamListSort: StreamListSort = StreamListSort.SOURCE_ORDER,
    val streamQualityRules: com.nuvio.tv.domain.model.DebridStreamPreferences = com.nuvio.tv.core.player.QualityRules.DEFAULT,
    val streamLowQualityGroups: com.nuvio.tv.core.player.LowQualityGroups = com.nuvio.tv.core.player.LowQualityGroups.PUSH_DOWN,
    val postPlayRecommendationsEnabled: Boolean = true,
    val postPlayMovieThresholdPercent: Int = DEFAULT_POST_PLAY_MOVIE_THRESHOLD_PERCENT,
    val streamAutoPlayNextEpisodeEnabled: Boolean = true, // Notflix: the next episode starts by itself, as on Netflix.
    val streamAutoPlayNextEpisodeFallbackEnabled: Boolean = true,
    // Fork: on, so a source that fails makes way for the next. Upstream has it off.
    val streamAutoPlayFallbackOnFailure: Boolean = true,
    /** A source that keeps stopping while it plays makes way for a smoother one. */
    val switchSourcesThatStop: Boolean = true,
    val streamAutoPlayFallbackMaxSources: Int = DEFAULT_SOURCE_FALLBACK_MAX_SOURCES,
    val streamAutoPlayFallbackStartupTimeoutSeconds: Int = DEFAULT_SOURCE_STARTUP_TIMEOUT_SECONDS,
    val streamAutoPlayPreferBingeGroupForNextEpisode: Boolean = true,
    val streamAutoPlayReuseBingeGroup: Boolean = false,
    val streamAutoPlayTimeoutSeconds: Int = 10,
    val preloadNextEpisodeSources: Boolean = true,
    val bestMatch: Boolean = true,
    val loadBeforePlay: Boolean = true,
    val stillWatchingEnabled: Boolean = false,
    val stillWatchingEpisodeThreshold: Int = DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD,
    val nextEpisodeThresholdMode: NextEpisodeThresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
    val nextEpisodeThresholdPercent: Float = 99f,
    val nextEpisodeThresholdMinutesBeforeEnd: Float = 2f,
    val streamReuseLastLinkEnabled: Boolean = true,
    val streamReuseLastLinkCacheHours: Int = 168,
    val externalPlayerForwardSubtitles: Boolean = false,
    val externalPlayerSendSkipSegments: Boolean = false,
    val subtitleOrganizationMode: SubtitleOrganizationMode = SubtitleOrganizationMode.NONE,

    // Networking
    val bufferEngineEnabled: Boolean = false,
    val adaptiveVodBufferEnabled: Boolean = false,
    val parallelNetworkEnabled: Boolean = false,
    /** When true the device memory budget caps the buffer; when false Target Buffer Size drives it. */
    val bufferBudgetManaged: Boolean = DEFAULT_BUFFER_BUDGET_MANAGED,
    /** When true, target buffer slider max is raised to 2GB regardless of device memory. */
    val allowLargeTargetBuffer: Boolean = DEFAULT_ALLOW_LARGE_TARGET_BUFFER,
    val vodCacheEnabled: Boolean = DEFAULT_VOD_CACHE_ENABLED,
    val vodCacheSizeMode: VodCacheSizeMode = DEFAULT_VOD_CACHE_SIZE_MODE,
    val vodCacheSizeMb: Int = DEFAULT_VOD_CACHE_SIZE_MB,
    val useParallelConnections: Boolean = DEFAULT_USE_PARALLEL_CONNECTIONS,
    val parallelConnectionCount: Int = DEFAULT_PARALLEL_CONNECTION_COUNT,
    val parallelChunkSizeKb: Int = DEFAULT_PARALLEL_CHUNK_SIZE_KB,
    val enableHttp2: Boolean = DEFAULT_ENABLE_HTTP2,
    val enableBufferLogs: Boolean = false,
    val resizeMode: Int = 0,
    // Nuvio ExoPlayer Performance Mode
    val nuvioPerformanceModeEnabled: Boolean = DEFAULT_NUVIO_PERFORMANCE_MODE_ENABLED,
    val notflixPlayerButtons: List<String> = com.nuvio.tv.domain.model.NotflixPlayerActions.defaults
) {
    /** Prefer FFmpeg/extension audio decoder (EXTENSION_RENDERER_MODE_PREFER). */
    val isPreferAppDecoder: Boolean
        get() = decoderPriority == 2

    /**
     * Falling back to the next matching source applies only while auto source selection picks the
     * stream and the internal player plays it.
     */
    val streamAutoPlayFallbackActive: Boolean
        get() = streamAutoPlayFallbackOnFailure &&
            streamAutoPlayMode != StreamAutoPlayMode.MANUAL &&
            playerPreference != PlayerPreference.EXTERNAL

    /** FFmpeg downmix only runs when the app decoder is preferred. */
    val effectiveDownmixEnabled: Boolean
        get() = downmixEnabled && isPreferAppDecoder

    /**
     * Tunneled playback cannot share the FFmpeg audio path. Prefer-app decoder
     * (required for downmix) plus tunneling races at startup and playback never begins.
     */
    val isTunnelingCompatible: Boolean
        get() = !isPreferAppDecoder

    val effectiveTunnelingEnabled: Boolean
        get() = tunnelingEnabled && isTunnelingCompatible

    /** Tunneled playback bypasses the video effects pipeline, so overlay is the only option. */
    val effectiveLibassRenderMode: LibassRenderMode
        get() = if (effectiveTunnelingEnabled) LibassRenderMode.OVERLAY else libassRenderMode

    companion object {
        /** How many further sources falling back may try after the auto-selected one fails. */
        const val DEFAULT_SOURCE_FALLBACK_MAX_SOURCES = 3
        const val MIN_SOURCE_FALLBACK_MAX_SOURCES = 1
        const val MAX_SOURCE_FALLBACK_MAX_SOURCES = 10
        /** How long a source may take to start before falling back treats it as failed, in seconds. */
        const val DEFAULT_SOURCE_STARTUP_TIMEOUT_SECONDS = 15
        const val MIN_SOURCE_STARTUP_TIMEOUT_SECONDS = 5
        const val MAX_SOURCE_STARTUP_TIMEOUT_SECONDS = 45
        const val SOURCE_STARTUP_TIMEOUT_SECONDS_STEP = 5
        const val DEFAULT_STILL_WATCHING_EPISODE_THRESHOLD = 3
        const val MIN_STILL_WATCHING_EPISODE_THRESHOLD = 2
        const val MAX_STILL_WATCHING_EPISODE_THRESHOLD = 6
        const val DEFAULT_POST_PLAY_MOVIE_THRESHOLD_PERCENT = 96
        const val MIN_POST_PLAY_MOVIE_THRESHOLD_PERCENT = 80
        const val MAX_POST_PLAY_MOVIE_THRESHOLD_PERCENT = 100

        const val STREAM_AUTOPLAY_TIMEOUT_UNLIMITED = Int.MAX_VALUE

        val STREAM_AUTOPLAY_TIMEOUT_VALUES: List<Int> =
            listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 20, 25, 30, STREAM_AUTOPLAY_TIMEOUT_UNLIMITED)

        fun applyLegacyTimeoutSentinelMigration(stored: Int?): Int {
            val raw = stored ?: 3
            if (raw == 11) return STREAM_AUTOPLAY_TIMEOUT_UNLIMITED
            if (raw in STREAM_AUTOPLAY_TIMEOUT_VALUES) return raw
            return STREAM_AUTOPLAY_TIMEOUT_VALUES
                .filter { it != STREAM_AUTOPLAY_TIMEOUT_UNLIMITED }
                .minBy { kotlin.math.abs(it.toLong() - raw.toLong()) }
        }

        fun isBoundedTimeout(timeoutSeconds: Int): Boolean =
            timeoutSeconds > 0 && timeoutSeconds != STREAM_AUTOPLAY_TIMEOUT_UNLIMITED

        const val DEFAULT_BUFFER_BUDGET_MANAGED = false
        const val DEFAULT_ALLOW_LARGE_TARGET_BUFFER = false
        const val LARGE_TARGET_BUFFER_MAX_MB = 2048
        const val DEFAULT_VOD_CACHE_ENABLED = false
        const val DEFAULT_VOD_CACHE_SIZE_MB = 500
        const val MIN_VOD_CACHE_SIZE_MB = 100
        const val MAX_VOD_CACHE_SIZE_MB = 65_536
        val DEFAULT_VOD_CACHE_SIZE_MODE: VodCacheSizeMode = VodCacheSizeMode.AUTO
        const val DEFAULT_USE_PARALLEL_CONNECTIONS = false
        const val DEFAULT_PARALLEL_CONNECTION_COUNT = 2
        const val DEFAULT_PARALLEL_CHUNK_SIZE_KB = 16 * 1024
        const val MIN_PARALLEL_CONNECTION_COUNT = 2
        const val MAX_PARALLEL_CONNECTION_COUNT = 4
        const val MIN_PARALLEL_CHUNK_SIZE_KB = 256
        const val MAX_PARALLEL_CHUNK_SIZE_KB = 128 * 1024
        const val DEFAULT_ENABLE_HTTP2 = false
        const val DEFAULT_NUVIO_PERFORMANCE_MODE_ENABLED = false
    }
}

enum class StreamAutoPlayMode {
    MANUAL, FIRST_STREAM, REGEX_MATCH, PRIORITY_LIST, QUALITY_RANK
}

/** Source list order: as the sources send them, or best quality first (Quality rules). */
enum class StreamListSort {
    SOURCE_ORDER, BEST_QUALITY_FIRST
}

enum class StreamAutoPlaySource {
    ALL_SOURCES, INSTALLED_ADDONS_ONLY, ENABLED_PLUGINS_ONLY
}

enum class VodCacheSizeMode {
    AUTO, MANUAL
}

enum class FrameRateMatchingMode {
    OFF, START, START_STOP
}

enum class NextEpisodeThresholdMode {
    PERCENTAGE, MINUTES_BEFORE_END
}

enum class SubtitleOrganizationMode {
    NONE, BY_LANGUAGE, BY_ADDON
}

enum class MpvHardwareDecodeMode {
    LEGACY_DIRECT_COPY, AUTO_SAFE, HARDWARE_COPY, HARDWARE_DIRECT, DISABLED
}

enum class AutoSkipSegmentType(val storedValue: String) {
    INTRO("intro"),
    RECAP("recap"),
    OUTRO("outro"),
    MOVIE_CREDITS("movie-credits");

    companion object {
        fun fromStoredValue(value: String): AutoSkipSegmentType? =
            values().firstOrNull { it.storedValue == value }

        fun fromSkipIntervalType(type: String): AutoSkipSegmentType? = when (type.trim().lowercase()) {
            "op", "opening", "mixed-op", "intro" -> INTRO
            "recap" -> RECAP
            "ed", "ending", "mixed-ed", "outro", "credits" -> OUTRO
            "movie-credits" -> MOVIE_CREDITS
            else -> null
        }
    }
}

enum class PlayerPreference {
    INTERNAL, EXTERNAL, ASK_EVERY_TIME
}

enum class InternalPlayerEngine {
    EXOPLAYER,
    MVP_PLAYER,
    AUTO
}

enum class LibassRenderType {
    // Legacy values kept for backward compatibility with persisted preferences.
    // The new libass module always uses the SurfaceView atlas pipeline.
    CUES, EFFECTS_CANVAS, EFFECTS_OPEN_GL, OVERLAY_CANVAS, OVERLAY_OPEN_GL;

    companion object {
        val DEFAULT = OVERLAY_OPEN_GL
    }
}

/**
 * Subtitle render resolution for the libass atlas pipeline. Lowering the scale
 * reduces rasterization cost (proportional to pixel area) at the expense of
 * sharpness - GL upscales the result to the full surface. Useful on weak TV
 * hardware where heavy typesetting exceeds the frame budget at full resolution.
 */
enum class LibassRenderScale(val scale: Float, val label: String) {
    FULL(1.0f, "1:1"),
    THREE_QUARTER(0.75f, "\u00BE"),
    HALF(0.5f, "\u00BD"),
    THIRD(0.33f, "\u2153"),
    QUARTER(0.25f, "\u00BC")
}

/**
 * How libass subtitles are rendered relative to the video surface.
 *
 * setVideoEffects forces DefaultVideoFrameProcessor into the ExoPlayer pipeline.
 * On devices that support HDR output (e.g. TCL MediaTek API 34), this processor
 * tone-maps HDR to SDR. Skipping setVideoEffects keeps the default video path
 * and preserves HDR passthrough.
 *
 * - VIDEO_EFFECT: subtitles drawn onto each video frame (frame-accurate timing).
 *   HDR content is tone-mapped to SDR because DefaultVideoFrameProcessor is active.
 * - OVERLAY: subtitles rendered on a separate SurfaceView layer. HDR passthrough
 *   is preserved but subtitle timing may not be perfectly accurate on some TVs.
 */
enum class LibassRenderMode {
    /** Preserves HDR output; subtitles may have a timing offset on TV hardware. */
    OVERLAY,
    /** Frame-accurate subtitles; HDR tone-mapped to SDR. */
    VIDEO_EFFECT;

    companion object {
        val DEFAULT = OVERLAY

        fun fromStoredString(value: String?): LibassRenderMode = when (value) {
            VIDEO_EFFECT.name -> VIDEO_EFFECT
            OVERLAY.name -> OVERLAY
            else -> DEFAULT
        }
    }
}
/**
 * How DV7 streams should be handled at playback time.
 *
 * AUTO is the recommended default; it queries display capabilities and
 * routes via [com.nuvio.tv.core.player.DolbyVisionBaseLayerPolicy].
 *
 * The other three values bypass the policy and apply unconditionally:
 * - HDR10_BASE_LAYER: ignore DV metadata, play HEVC base layer
 * - DV81_LIBDOVI: libdovi DV7 to DV8.1 conversion
 *   STRIP_DV: libdovi DV stripping
 * - OFF: pass DV7 through untouched (may glitch on hardware lacking DV7 support)
 */
enum class Dv7HandlingMode {
    AUTO,
    HDR10_BASE_LAYER,
    DV81_LIBDOVI,
    STRIP_DV,
    OFF;

    companion object {
        /** Tolerant string parser used by the DataStore. */
        fun fromStoredString(value: String?): Dv7HandlingMode = when (value) {
            AUTO.name -> AUTO
            HDR10_BASE_LAYER.name -> HDR10_BASE_LAYER
            DV81_LIBDOVI.name -> DV81_LIBDOVI
            STRIP_DV.name -> STRIP_DV
            OFF.name -> OFF
            else -> AUTO
        }
    }
}
