package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.StreamBadge

/**
 * Badges the player shows without any badge pack: resolution, HDR, video codec, audio format, audio codec and channels, read from
 * what the decoder reports. When the user's own imported pack matches the playing video, the
 * player shows that pack's badges instead (see [rememberPlayerBadges]).
 */
internal fun builtInPlayerBadges(info: PlayerMediaInfo): List<StreamBadge> = buildList {
    builtInResolutionLabel(info.videoWidth, info.videoHeight)?.let { add(textBadge(it)) }
    builtInHdrLabel(info.hdr)?.let { add(textBadge(it)) }
    info.videoCodec?.takeIf { it.isNotBlank() }?.let { add(textBadge(it)) }
    builtInAudioLabel(info.audioProfiles)?.let { add(textBadge(it)) }
    info.audioCodec?.takeIf { it.isNotBlank() }?.let { add(textBadge(it)) }
    builtInChannelLabel(info.audioChannels)?.let { add(textBadge(it)) }
}

private fun textBadge(label: String): StreamBadge = StreamBadge(name = label)

// Same thresholds as the resolution tokens in PlaybackMatchText, so a width or height that is
// slightly off a standard size (cropped or letterboxed video) still lands in the right tier.
private fun builtInResolutionLabel(width: Int?, height: Int?): String? {
    if (width == null && height == null) return null
    val w = width ?: 0
    val h = height ?: 0
    return when {
        w >= 3800 || h >= 2100 -> "4K"
        w >= 2500 || h >= 1400 -> "1440p"
        w >= 1900 || h >= 1000 -> "1080p"
        w >= 1260 || h >= 700 -> "720p"
        h > 0 -> "SD"
        else -> null
    }
}

private fun builtInHdrLabel(hdr: List<String>): String? = when {
    "DV" in hdr -> "Dolby Vision"
    "HDR10" in hdr -> "HDR10"
    "HLG" in hdr -> "HLG"
    else -> null
}

// Only the audio formats worth calling out, on top of the audio codec badge.
private fun builtInAudioLabel(profiles: List<String>): String? =
    listOf("Atmos", "DTS:X", "DTS-HD MA", "DTS-HD").firstOrNull { it in profiles }

// Speaker layout, like "5.1". Unusual counts fall back to "<n> channels".
private fun builtInChannelLabel(channels: Int?): String? = when (channels) {
    null, 0 -> null
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channels channels"
}
