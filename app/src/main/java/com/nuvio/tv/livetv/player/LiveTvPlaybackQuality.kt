package com.nuvio.tv.livetv.player

import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.C

fun LiveTvPlaybackController.audioTracks(): List<LiveTrackOption> = tracksOf(C.TRACK_TYPE_AUDIO)

/** The video's available resolutions (one entry per height, highest first), for the Quality menu. */
fun LiveTvPlaybackController.videoTracks(): List<LiveTrackOption> {
    val p = _player ?: return emptyList()
    val byHeight = linkedMapOf<Int, LiveTrackOption>()
    p.currentTracks.groups.forEachIndexed { gi, group ->
        if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
        for (ti in 0 until group.length) {
            if (!group.isTrackSupported(ti)) continue
            val h = group.getTrackFormat(ti).height
            if (h <= 0) continue
            val existing = byHeight[h]
            if (existing == null || group.isTrackSelected(ti)) {
                byHeight[h] = LiveTrackOption(gi, ti, "${h}p", group.isTrackSelected(ti))
            }
        }
    }
    return byHeight.entries.sortedByDescending { it.key }.map { it.value }
}

/** True when no video resolution is pinned: the player adapts on its own (the Quality menu's Auto). */
fun LiveTvPlaybackController.isVideoQualityAuto(): Boolean {
    val p = _player ?: return true
    val overrides = p.trackSelectionParameters.overrides
    return p.currentTracks.groups.none { group ->
        group.type == C.TRACK_TYPE_VIDEO && overrides.containsKey(group.mediaTrackGroup)
    }
}

/** Picked in the Quality menu: that resolution stays; null is Auto (the player adapts on its own). */
fun LiveTvPlaybackController.pickVideoQuality(option: LiveTrackOption?) {
    val p = _player ?: return
    val builder = p.trackSelectionParameters.buildUpon()
    if (option == null) {
        builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
    } else {
        val group = p.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
    }
    p.trackSelectionParameters = builder.build()
}

/** The picture qualities the playing YouTube video was published in (one per height), or empty. */
fun LiveTvPlaybackController.videoQualityOptions(): List<com.nuvio.tv.data.trailer.YouTubeVideoQuality> {
    val url = currentUrl ?: return emptyList()
    if (currentChannel?.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return emptyList()
    return com.nuvio.tv.livetv.sports.SportsVideos.videoQualities(url)
}

/**
 * Switch the playing YouTube video to another published height, keeping the same
 * sound file and picking up where it left off.
 */
fun LiveTvPlaybackController.switchVideoQuality(quality: com.nuvio.tv.data.trailer.YouTubeVideoQuality) {
    val p = _player ?: return
    val ch = currentChannel ?: return
    val oldUrl = currentUrl ?: return
    if (quality.url == oldUrl) return
    // The sound file goes with the new picture file, or the switch plays silent.
    com.nuvio.tv.livetv.sports.SportsVideos.soundFor(oldUrl)?.let { sound ->
        com.nuvio.tv.livetv.sports.SportsVideos.setSound(quality.url, sound)
    }
    val position = p.currentPosition.coerceAtLeast(0L)
    currentUrl = quality.url
    p.setMediaSource(buildMediaSource(quality.url, ch.headers, isLive = _state.value.catchupTitle == null))
    p.prepare()
    p.seekTo(position)
    p.playWhenReady = true
}
