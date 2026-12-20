package com.nuvio.tv.core.player



internal fun ExternalPlaybackTracker.persistMetadata(m: ExternalPlaybackMetadata, cloudSessionToken: String?) {
    persistedPrefs.edit()
        .putString("contentId", m.contentId)
        .putString("contentType", m.contentType)
        .putString("contentName", m.contentName)
        .putString("poster", m.poster)
        .putString("backdrop", m.backdrop)
        .putString("logo", m.logo)
        .putString("videoId", m.videoId)
        .putInt("season", m.season ?: Int.MIN_VALUE)
        .putInt("episode", m.episode ?: Int.MIN_VALUE)
        .putString("episodeTitle", m.episodeTitle)
        .putString("year", m.year)
        .putInt("profileId", m.profileId)
        .putString("cloudSessionToken", cloudSessionToken)
        .putLong("startPositionMs", 0L)
        .apply()
}
/**
 * The result can arrive after the player killed our process, so the start position has to
 * survive next to the metadata. Without it a resumed viewing above the bar looks like one that
 * began from zero and can open a rewatch for a watch the account already has.
 */
internal fun ExternalPlaybackTracker.persistStartPosition(positionMs: Long) {
    persistedPrefs.edit().putLong("startPositionMs", positionMs).apply()
}
internal fun ExternalPlaybackTracker.loadPersistedCloudSessionToken(): String? =
    persistedPrefs.getString("cloudSessionToken", null)
internal fun ExternalPlaybackTracker.persistAutoNextState(
    snapshot: ExternalNextEpisodeSnapshot,
    autoNextEnabled: Boolean?
) {
    persistedPrefs.edit()
        .putBoolean("autoNextEnabledPresent", autoNextEnabled != null)
        .putBoolean("autoNextEnabled", autoNextEnabled == true)
        .putBoolean("nextEpisodeSnapshotPresent", true)
        .putBoolean("nextEpisodeMetadataResolved", snapshot.metadataResolved)
        .putBoolean("nextEpisodeShufflePlayback", snapshot.shufflePlayback)
        .putString("nextEpisodeVideoId", snapshot.nextVideoId)
        .putInt("nextEpisodeSeason", snapshot.nextSeason ?: Int.MIN_VALUE)
        .putInt("nextEpisodeNumber", snapshot.nextEpisode ?: Int.MIN_VALUE)
        .apply()
}
internal fun ExternalPlaybackTracker.loadPersistedAutoNextEnabled(): Boolean? {
    val p = persistedPrefs
    if (!p.getBoolean("autoNextEnabledPresent", false)) return null
    return p.getBoolean("autoNextEnabled", false)
}
internal fun ExternalPlaybackTracker.loadPersistedNextEpisodeSnapshot(): ExternalNextEpisodeSnapshot {
    val p = persistedPrefs
    if (!p.getBoolean("nextEpisodeSnapshotPresent", false)) {
        return ExternalNextEpisodeSnapshot.Unknown
    }
    return ExternalNextEpisodeSnapshot(
        metadataResolved = p.getBoolean("nextEpisodeMetadataResolved", false),
        nextVideoId = p.getString("nextEpisodeVideoId", null),
        shufflePlayback = p.getBoolean("nextEpisodeShufflePlayback", false),
        nextSeason = p.getInt("nextEpisodeSeason", Int.MIN_VALUE)
            .takeIf { it != Int.MIN_VALUE },
        nextEpisode = p.getInt("nextEpisodeNumber", Int.MIN_VALUE)
            .takeIf { it != Int.MIN_VALUE }
    )
}
internal fun ExternalPlaybackTracker.loadPersistedMetadata(): ExternalPlaybackMetadata? {
    val p = persistedPrefs
    val contentId = p.getString("contentId", null) ?: return null
    if (!p.contains("profileId")) return null
    val profileId = p.getInt("profileId", Int.MIN_VALUE).takeIf { it > 0 } ?: return null
    val season = p.getInt("season", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
    val episode = p.getInt("episode", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
    return ExternalPlaybackMetadata(
        contentId = contentId,
        contentType = p.getString("contentType", "movie") ?: "movie",
        contentName = p.getString("contentName", "") ?: "",
        poster = p.getString("poster", null),
        backdrop = p.getString("backdrop", null),
        logo = p.getString("logo", null),
        videoId = p.getString("videoId", contentId) ?: contentId,
        season = season,
        episode = episode,
        episodeTitle = p.getString("episodeTitle", null),
        year = p.getString("year", null),
        profileId = profileId
    )
}
internal fun ExternalPlaybackTracker.clearPersistedMetadata() {
    persistedPrefs.edit().clear().apply()
}

// ===================== Completion + auto-next =====================
