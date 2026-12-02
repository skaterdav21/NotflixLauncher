package com.notflix.mobile.sync

import com.notflix.mobile.age.NotflixAgeLimit
import com.notflix.mobile.hidden.HiddenTitleChange
import com.notflix.mobile.hidden.HiddenTitlesCodec
import com.notflix.mobile.hidden.HiddenTitlesData
import com.nuvio.app.core.sync.encodeSyncString
import com.nuvio.app.core.sync.encodeSyncStringSet
import kotlinx.serialization.json.*

internal const val PRESENTATION = "notflix_presentation_local"
internal const val PLAYER = "player_settings"
internal const val HIDDEN = "hidden_titles"
internal const val AGE = "profile_age_limit"
internal const val KEYS = "notflix_keys"
internal const val TRAKT = "trakt_auth_store"
/** The TV's layout store; in notflix_tv only the custom poster source travels (pattern + screens). */
internal const val LAYOUT = "layout_settings"
internal const val POSTER_PATTERN = "custom_poster_url_pattern"
internal const val POSTER_SCREENS = "custom_poster_enabled_screens"
private const val TV_RECOMMENDATIONS = "tv_recommendations"
/** The TV's CustomPosterScreen keys, in its enum order. The phone has all but the launcher one. */
private val tvPosterScreens = listOf("home", "continue_watching", "collections", "library", "search", "details", TV_RECOMMENDATIONS)
private val phonePosterScreens = tvPosterScreens - TV_RECOMMENDATIONS

/**
 * Phone screens (null = all, {"none"} = none) + the TV-only launcher flag -> the TV's stored value:
 * null = all, "none" = none, else comma-separated keys.
 */
internal fun posterScreensToTv(phone: Set<String>?, tvRecommendations: Boolean): String? {
    val phoneOn = if (phone.isNullOrEmpty()) phonePosterScreens.toSet() else phone.intersect(phonePosterScreens.toSet())
    val on = tvPosterScreens.filter { it in phoneOn || (it == TV_RECOMMENDATIONS && tvRecommendations) }
    return when {
        on.size == tvPosterScreens.size -> null
        on.isEmpty() -> "none"
        else -> on.joinToString(",")
    }
}

/** The TV's stored value -> (phone screens to store, TV-only launcher flag). */
internal fun posterScreensFromTv(tv: String?): Pair<Set<String>?, Boolean> {
    val on = when {
        tv == null -> tvPosterScreens.toSet()
        tv.isBlank() || tv == "none" -> emptySet()
        else -> tv.split(",").map(String::trim).toSet()
    }
    val phone = on.intersect(phonePosterScreens.toSet())
    val stored = when {
        phone.size == phonePosterScreens.size -> null
        phone.isEmpty() -> setOf("none")
        else -> phonePosterScreens.filter { it in phone }.toSet()
    }
    return stored to (TV_RECOMMENDATIONS in on)
}

private val localPresentation = setOf("reduce_home_motion", "intro_enabled", "intro_sound_enabled",
    "preview_enabled", "preview_sound_enabled", "wikipedia_enabled")

internal val playerNames = listOf(
    "stream_auto_play_mode", "stream_auto_play_source", "stream_auto_play_selected_addons",
    "stream_auto_play_selected_plugins", "stream_auto_play_regex", "stream_auto_play_timeout_seconds",
    "stream_auto_play_next_episode_enabled", "stream_auto_play_next_episode_fallback_enabled",
    "stream_auto_play_reuse_binge_group", "stream_reuse_last_link_enabled", "stream_reuse_last_link_cache_hours",
    "next_episode_threshold_mode", "next_episode_threshold_percent_v2", "next_episode_threshold_minutes_before_end_v2",
    "preload_next_episode_sources", "preferred_audio_language", "secondary_preferred_audio_language",
    "subtitle_show_only_preferred_languages",
).associateWith { it } + mapOf(
    "preferred_subtitle_language" to "subtitle_preferred_language",
    "secondary_preferred_subtitle_language" to "subtitle_secondary_language",
    "stream_auto_play_prefer_binge_group" to "stream_auto_play_prefer_bingegroup_next_episode",
)

internal val ownPlayerStrings = setOf("stream_auto_play_priority_config", "stream_auto_play_priority_list", "notflix_player_buttons")
internal val ownPlayerBooleans = setOf("still_watching_enabled", "post_play_recommendations_enabled")
internal const val STILL_WATCHING_THRESHOLD = "still_watching_episode_threshold"

internal fun JsonObject.fields(name: String): JsonObject? = get(name) as? JsonObject
internal fun JsonObject.typedValue(key: String, type: String): JsonElement? =
    fields(key)?.takeIf { (it["type"] as? JsonPrimitive)?.contentOrNull == type }?.get("value")
internal fun JsonObject.string(key: String): String? =
    (typedValue(key, "string") as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.number(key: String, type: String): JsonPrimitive? =
    (typedValue(key, type) as? JsonPrimitive)?.takeUnless { it.isString }
internal fun JsonObject.strings(key: String): Set<String> =
    (typedValue(key, "string_set") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }.toSet()
internal fun encodeLong(value: Long): JsonObject = buildJsonObject { put("type", "long"); put("value", value) }

internal fun HiddenTitlesData.encodeHidden() = JsonObject(mapOf(
    HiddenTitlesCodec.KEYS to encodeSyncStringSet(keys),
    HiddenTitlesCodec.METADATA to encodeSyncString(HiddenTitlesCodec.encodeMetadata(metadata.entries.sortedBy { it.key }.associate { it.toPair() })),
    HiddenTitlesCodec.CHANGES to encodeSyncString(HiddenTitlesCodec.encodeChanges(changes.entries.sortedBy { it.key }.associate { it.toPair() })),
))

internal fun JsonObject.decodeHidden() = HiddenTitlesData(
    keys = strings(HiddenTitlesCodec.KEYS),
    metadata = HiddenTitlesCodec.decodeMetadata(string(HiddenTitlesCodec.METADATA)),
    changes = HiddenTitlesCodec.decodeChanges(string(HiddenTitlesCodec.CHANGES)),
)

internal fun mergeHidden(local: HiddenTitlesData, remote: HiddenTitlesData, now: Long): HiddenTitlesData {
    val changes = (local.changes.keys + remote.changes.keys).associateWith { key ->
        listOfNotNull(local.changes[key], remote.changes[key]).maxBy(HiddenTitleChange::t)
    }
    val keys = (local.keys + remote.keys + changes.keys).filterTo(linkedSetOf()) { key ->
        changes[key]?.h ?: true
    }
    val retained = changes.filterValues { it.h || it.t >= now - 180L * 24 * 60 * 60 * 1000 }
    return HiddenTitlesData(keys, (remote.metadata + local.metadata).filterKeys { it in keys }, retained)
}

internal fun settingsEnvelope(features: JsonObject) = buildJsonObject {
    put("version", 1)
    put("features", features)
}

/** The RPC replaces the entire blob. Only replace fields with an actual local edit. */
internal fun reconcileSettings(
    remote: JsonObject,
    baseline: JsonObject,
    local: JsonObject,
    now: Long,
    pendingAgeLimit: Boolean = false,
): JsonObject {
    val features = requireNotNull(remote.fields("features"))
    val merged = features.toMutableMap()
    for (section in listOf(PRESENTATION, PLAYER, AGE, LAYOUT)) {
        val before = baseline.fields(section).orEmpty()
        val after = local.fields(section).orEmpty()
        val incoming = features.fields(section).orEmpty()
        val replacements = incoming.toMutableMap()
        val pendingKey = NotflixAgeLimit.KEY.takeIf { section == AGE && pendingAgeLimit }
        for (key in before.keys + after.keys + listOfNotNull(pendingKey)) {
            if (key != pendingKey && before[key] == after[key]) continue
            val edited = after[key]
            if (edited == null) replacements.remove(key) else replacements[key] = edited
        }
        if (replacements.isNotEmpty() || section in features || replacements != incoming) {
            merged[section] = JsonObject(replacements)
        }
    }
    val hiddenBefore = features.fields(HIDDEN)
    val hidden = mergeHidden(local.fields(HIDDEN)?.decodeHidden() ?: HiddenTitlesData(),
        hiddenBefore?.decodeHidden() ?: HiddenTitlesData(), now)
    if (hiddenBefore != null || hidden != HiddenTitlesData()) {
        if (hidden != hiddenBefore?.decodeHidden()) merged[HIDDEN] = JsonObject(hiddenBefore.orEmpty() + hidden.encodeHidden())
    }
    val localTrakt = local.fields(TRAKT)
    val remoteTrakt = features.fields(TRAKT)
    if (localTrakt != null && localTrakt != baseline.fields(TRAKT) &&
        !localTrakt.string("access_token").isNullOrBlank() &&
        (localTrakt.number("created_at", "long")?.longOrNull ?: 0L) > (remoteTrakt?.number("created_at", "long")?.longOrNull ?: 0L)) {
        val pendingCodes = setOf("device_code", "user_code", "verification_url", "expires_at", "poll_interval", "device_client_id")
        merged[TRAKT] = JsonObject(remoteTrakt.orEmpty().filterKeys { it !in pendingCodes } + localTrakt)
    }
    val localKeys = local.fields(KEYS)
    val remoteKeys = features.fields(KEYS)
    if (localKeys != null && localKeys != baseline.fields(KEYS) &&
        (localKeys.number("updated_at", "long")?.longOrNull ?: 0L) > (remoteKeys?.number("updated_at", "long")?.longOrNull ?: 0L)) {
        merged[KEYS] = JsonObject(remoteKeys.orEmpty() + localKeys)
    }
    if (merged == features) return remote
    (merged[PRESENTATION] as? JsonObject)?.let {
        merged[PRESENTATION] = JsonObject(it.filterKeys { key -> key !in localPresentation })
    }
    return JsonObject(remote + ("features" to JsonObject(merged)))
}
