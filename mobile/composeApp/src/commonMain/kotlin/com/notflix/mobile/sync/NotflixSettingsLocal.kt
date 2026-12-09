package com.notflix.mobile.sync

import com.notflix.mobile.age.NotflixAgeLimit
import com.notflix.mobile.age.ageLimitFromStored
import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.notflix.mobile.hidden.NotflixHiddenTitles
import com.notflix.mobile.personal.NotflixStillWatching
import com.notflix.mobile.player.NotflixPlayerButtonsRepository
import com.notflix.mobile.streams.NotflixProfileStorage
import com.notflix.mobile.streams.NotflixStreamPriorityRepository
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.CustomPosterUrlStorage
import com.nuvio.app.core.sync.*
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.TmdbSettingsStorage
import com.nuvio.app.features.trakt.TraktAuthRepository
import kotlinx.serialization.json.*

internal object NotflixSettingsLocal {
    const val TMDB_UPDATED = "notflix_tmdb_key_updated_at"
    /** The TV's launcher-recommendations poster flag; the phone has no such screen but must not drop it. */
    private const val TV_RECOMMENDATIONS_KEY = "notflix_custom_poster_tv_recommendations"

    fun export(profile: Int) = buildJsonObject {
        val hidden = NotflixHiddenTitles.dataFor(profile)
        put(HIDDEN, hidden.encodeHidden())
        put(AGE, buildJsonObject {
            NotflixProfileStorage.load(profile, NotflixAgeLimit.KEY)?.let { put(NotflixAgeLimit.KEY, encodeSyncString(it)) }
        })
        put(PRESENTATION, buildJsonObject {
            put("schema_version", encodeSyncInt(1))
            put("appearance", encodeSyncString(NotflixAppearanceRepository.forProfile(profile).storageKey))
        })
        val native = PlayerSettingsStorage.exportToSyncPayload()
        put(PLAYER, buildJsonObject {
            playerNames.forEach { (mobile, tv) -> native[mobile]?.let { put(tv, it) } }
            ownPlayerStrings.forEach { key -> NotflixProfileStorage.load(profile, key)?.let { put(key, encodeSyncString(it)) } }
            ownPlayerBooleans.forEach { key -> NotflixProfileStorage.loadBoolean(profile, key)?.let { put(key, encodeSyncBoolean(it)) } }
            NotflixProfileStorage.loadInt(profile, STILL_WATCHING_THRESHOLD)?.let { put(STILL_WATCHING_THRESHOLD, encodeSyncInt(it)) }
        })
        put(LAYOUT, buildJsonObject {
            put(POSTER_PATTERN, encodeSyncString(CustomPosterUrlStorage.loadPattern().orEmpty().trim()))
            val tvRecommendations = NotflixProfileStorage.loadBoolean(profile, TV_RECOMMENDATIONS_KEY) ?: true
            posterScreensToTv(CustomPosterUrlStorage.loadEnabledScreens(), tvRecommendations)?.let { put(POSTER_SCREENS, encodeSyncString(it)) }
        })
        TraktAuthRepository.exportNotflixSession(profile)?.let { put(TRAKT, it) }
        val stamp = NotflixProfileStorage.load(profile, TMDB_UPDATED)?.toLongOrNull() ?: 0L
        if (stamp > 0) put(KEYS, buildJsonObject {
            put("updated_at", encodeLong(stamp))
            put("tmdb_api_key", encodeSyncString(TmdbSettingsStorage.loadApiKey().orEmpty()))
        })
    }

    fun apply(profile: Int, features: JsonObject) {
        features.fields(HIDDEN)?.decodeHidden()?.let { NotflixHiddenTitles.applyFromSync(profile, it) }
        features.fields(AGE)?.let { age ->
            val level = if (NotflixAgeLimit.KEY in age) ageLimitFromStored(age.string(NotflixAgeLimit.KEY) ?: "?") else null
            if (NotflixAgeLimit.limit(profile) != level) NotflixAgeLimit.applyFromSync(profile, level)
        }
        features.fields(PRESENTATION)?.string("appearance")?.let { raw ->
            AppAppearance.entries.firstOrNull { it.storageKey == raw }?.let {
                NotflixAppearanceRepository.applyFromSync(profile, it)
            }
        }
        features.fields(PLAYER)?.let { importPlayer(profile, it) }
        features.fields(KEYS)?.let { keys ->
            val remoteTime = keys.number("updated_at", "long")?.longOrNull ?: 0
            val localTime = NotflixProfileStorage.load(profile, TMDB_UPDATED)?.toLongOrNull() ?: 0
            val tmdb = keys.string("tmdb_api_key")
            if (tmdb != null && remoteTime > localTime) {
                TmdbSettingsStorage.saveApiKey(tmdb)
                NotflixProfileStorage.save(profile, TMDB_UPDATED, remoteTime.toString())
                TmdbSettingsRepository.onProfileChanged()
            }
        }
        features.fields(TRAKT)?.let { TraktAuthRepository.applyNotflixSession(profile, it) }
        features.fields(LAYOUT)?.let { importPosters(profile, it) }
    }

    /**
     * An untouched copy (key absent) never removes this phone's pattern,
     * while an explicit clear (empty string) propagates across TV and mobile.
     */
    private fun importPosters(profile: Int, wire: JsonObject) {
        if (POSTER_PATTERN !in wire) return
        val pattern = wire.string(POSTER_PATTERN)?.trim().orEmpty()
        if (pattern.isEmpty()) {
            val current = CustomPosterUrlStorage.loadPattern()?.trim().orEmpty()
            if (current.isNotEmpty()) {
                CustomPosterUrlStorage.savePattern(null)
                CustomPosterUrlRepository.onProfileChanged()
                HomeRepository.applyCurrentSettings()
            }
            return
        }
        val rawScreens = wire.string(POSTER_SCREENS)
        if (rawScreens == null && POSTER_SCREENS in wire) return
        val (screens, tvRecommendations) = posterScreensFromTv(rawScreens)
        var changed = false
        if (CustomPosterUrlStorage.loadPattern()?.trim()?.takeIf(String::isNotBlank) != pattern) {
            CustomPosterUrlStorage.savePattern(pattern); changed = true
        }
        val currentScreens = CustomPosterUrlStorage.loadEnabledScreens()
        if (posterScreensToTv(currentScreens, true) != posterScreensToTv(screens, true)) {
            CustomPosterUrlStorage.saveEnabledScreens(screens); changed = true
        }
        if ((NotflixProfileStorage.loadBoolean(profile, TV_RECOMMENDATIONS_KEY) ?: true) != tvRecommendations) {
            NotflixProfileStorage.saveBoolean(profile, TV_RECOMMENDATIONS_KEY, tvRecommendations)
        }
        if (changed) {
            CustomPosterUrlRepository.onProfileChanged()
            HomeRepository.applyCurrentSettings()
        }
    }

    private fun importPlayer(profile: Int, wire: JsonObject) {
        val native = PlayerSettingsStorage.exportToSyncPayload()
        val translated = buildMap {
            playerNames.forEach { (mobile, tv) ->
                val value = wire.fields(tv)
                if (value == null && tv in wire) error("Malformed player field")
                if (value != null) {
                    require(validTypedValue(mobile, value))
                    put(mobile, value)
                }
            }
            for (suffix in listOf("percent", "minutes_before_end")) {
                val key = "next_episode_threshold_$suffix"
                val legacy = wire.number(key, "int")?.intOrNull
                if ("${key}_v2" !in this && legacy != null) put("${key}_v2", encodeSyncFloat(legacy.toFloat()))
            }
        }
        val replacement = JsonObject(native.filterKeys { it !in playerNames } + translated)
        if (replacement != native) {
            val intro = PlayerSettingsStorage.loadIntroDbApiKey()
            PlayerSettingsStorage.replaceFromSyncPayload(replacement)
            intro?.let(PlayerSettingsStorage::saveIntroDbApiKey)
            PlayerSettingsRepository.onProfileChanged()
            ProfileSettingsSync.onNotflixPlayerSettingsImported()
        }
        var priorityChanged = false
        var buttonsChanged = false
        var personalChanged = false
        for (key in ownPlayerStrings) {
            val raw = wire.string(key)
            if (raw == null && key in wire) continue
            if (NotflixProfileStorage.load(profile, key) == raw) continue
            if (raw == null) NotflixProfileStorage.remove(profile, key) else NotflixProfileStorage.save(profile, key, raw)
            if (key == NotflixPlayerButtonsRepository.KEY) buttonsChanged = true else priorityChanged = true
        }
        for (key in ownPlayerBooleans) {
            val raw = wire.number(key, "boolean")?.booleanOrNull
            if (raw == null && key in wire) continue
            if (NotflixProfileStorage.loadBoolean(profile, key) == raw) continue
            if (raw == null) NotflixProfileStorage.remove(profile, key) else NotflixProfileStorage.saveBoolean(profile, key, raw)
            personalChanged = true
        }
        val threshold = wire.number(STILL_WATCHING_THRESHOLD, "int")?.intOrNull
        if ((threshold != null || STILL_WATCHING_THRESHOLD !in wire) && threshold != NotflixProfileStorage.loadInt(profile, STILL_WATCHING_THRESHOLD)) {
            if (threshold == null) NotflixProfileStorage.remove(profile, STILL_WATCHING_THRESHOLD)
            else NotflixProfileStorage.saveInt(profile, STILL_WATCHING_THRESHOLD, threshold)
            personalChanged = true
        }
        if (priorityChanged) NotflixStreamPriorityRepository.notifyChanged()
        if (buttonsChanged) NotflixPlayerButtonsRepository.notifyChanged()
        if (personalChanged) NotflixStillWatching.bump()
    }

    private fun validTypedValue(key: String, field: JsonObject): Boolean {
        val type = when (key) {
            "stream_auto_play_mode", "stream_auto_play_source", "stream_auto_play_regex",
            "next_episode_threshold_mode", "preferred_audio_language", "secondary_preferred_audio_language",
            "preferred_subtitle_language", "secondary_preferred_subtitle_language" -> "string"
            "stream_auto_play_selected_addons", "stream_auto_play_selected_plugins" -> "string_set"
            "stream_auto_play_timeout_seconds", "stream_reuse_last_link_cache_hours" -> "int"
            "next_episode_threshold_percent_v2", "next_episode_threshold_minutes_before_end_v2" -> "float"
            else -> "boolean"
        }
        if ((field["type"] as? JsonPrimitive)?.contentOrNull != type) return false
        val value = field["value"]
        val primitive = value as? JsonPrimitive
        return when (type) {
            "string" -> primitive?.isString == true
            "boolean" -> primitive?.booleanOrNull != null && !primitive.isString
            "int" -> primitive?.intOrNull != null && !primitive.isString
            "float" -> primitive?.floatOrNull?.isFinite() == true && !primitive.isString
            "string_set" -> value is JsonArray && value.all { (it as? JsonPrimitive)?.isString == true }
            else -> false
        }
    }
}
