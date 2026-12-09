package com.notflix.mobile.settings

import com.notflix.mobile.appearance.NotflixAccent
import com.notflix.mobile.appearance.NotflixAccentColor
import com.notflix.mobile.home.NotflixCountryPreference
import com.notflix.mobile.home.NotflixHomeRowsPreference
import com.notflix.mobile.personal.NotflixDirectPlay
import com.notflix.mobile.personal.NotflixPostPlayRules
import com.notflix.mobile.personal.NotflixStillWatching
import com.notflix.mobile.personal.NotflixStillWatchingRules
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Local JSON preferences export/import (`notflix-config-v1`) for Notflix Mobile.
 *
 * Security invariant: exports and imports ONLY non-sensitive Notflix UI/playback preferences.
 * Never exports or imports add-on URLs (which may contain base64/encrypted Debrid keys such as
 * Comet, AIOStreams, MediaFusion, or StremThru), credentials, API keys, tokens, or profile PINs.
 */
object NotflixConfigTransfer {
    const val SCHEMA = "notflix-config-v1"

    private val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

    data class Snapshot(
        val accent: String? = null,
        val countryCode: String? = null,
        val directPlayEnabled: Boolean? = null,
        val stillWatchingEnabled: Boolean? = null,
        val stillWatchingThreshold: Int? = null,
        val postPlayRecommendationsEnabled: Boolean? = null,
        val showTop10: Boolean? = null,
        val showMyList: Boolean? = null,
        val showForYou: Boolean? = null,
        val showAddonName: Boolean? = null,
    )

    data class ExportResult(
        val json: String,
    )

    data class ParseResult(
        val snapshot: Snapshot?,
        val error: String? = null,
    )

    data class ImportResult(
        val appliedPreferences: Int,
        val error: String? = null,
    )

    fun encode(snapshot: Snapshot, source: String = "notflix-mobile"): ExportResult {
        val root = buildJsonObject {
            put("schema", SCHEMA)
            put("source", source)
            put("preferences", buildJsonObject {
                snapshot.accent?.let { put("accent", it) }
                snapshot.countryCode?.let { put("countryCode", it) }
                snapshot.directPlayEnabled?.let { put("directPlayEnabled", it) }
                snapshot.stillWatchingEnabled?.let { put("stillWatchingEnabled", it) }
                snapshot.stillWatchingThreshold?.let {
                    put("stillWatchingThreshold", NotflixStillWatchingRules.coerceThreshold(it))
                }
                snapshot.postPlayRecommendationsEnabled?.let { put("postPlayRecommendationsEnabled", it) }
                snapshot.showTop10?.let { put("showTop10", it) }
                snapshot.showMyList?.let { put("showMyList", it) }
                snapshot.showForYou?.let { put("showForYou", it) }
                snapshot.showAddonName?.let { put("showAddonName", it) }
            })
        }
        return ExportResult(
            json = prettyJson.encodeToString(JsonObject.serializer(), root),
        )
    }

    fun decode(rawJson: String): ParseResult {
        val text = rawJson.trim()
        if (text.isEmpty()) return ParseResult(null, "Empty configuration")
        val root = runCatching { prettyJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: return ParseResult(null, "Invalid JSON format")
        val schema = (root["schema"] as? JsonPrimitive)?.contentOrNull
        if (schema != SCHEMA) return ParseResult(null, "Unsupported configuration schema")
        val prefs = root["preferences"] as? JsonObject ?: JsonObject(emptyMap())
        return ParseResult(
            Snapshot(
                accent = (prefs["accent"] as? JsonPrimitive)?.contentOrNull,
                countryCode = (prefs["countryCode"] as? JsonPrimitive)?.contentOrNull,
                directPlayEnabled = (prefs["directPlayEnabled"] as? JsonPrimitive)?.booleanOrNull,
                stillWatchingEnabled = (prefs["stillWatchingEnabled"] as? JsonPrimitive)?.booleanOrNull,
                stillWatchingThreshold = (prefs["stillWatchingThreshold"] as? JsonPrimitive)?.intOrNull
                    ?.let(NotflixStillWatchingRules::coerceThreshold),
                postPlayRecommendationsEnabled = (prefs["postPlayRecommendationsEnabled"] as? JsonPrimitive)?.booleanOrNull,
                showTop10 = (prefs["showTop10"] as? JsonPrimitive)?.booleanOrNull,
                showMyList = (prefs["showMyList"] as? JsonPrimitive)?.booleanOrNull,
                showForYou = (prefs["showForYou"] as? JsonPrimitive)?.booleanOrNull,
                showAddonName = (prefs["showAddonName"] as? JsonPrimitive)?.booleanOrNull,
            ),
        )
    }

    fun exportCurrent(profileId: Int = ProfileRepository.activeProfileId): ExportResult {
        val snapshot = Snapshot(
            accent = runCatching { NotflixAccent.selected.name }.getOrNull(),
            countryCode = runCatching { NotflixCountryPreference.selectedCountry.value.takeIf(String::isNotBlank) }.getOrNull(),
            directPlayEnabled = NotflixDirectPlay.enabled(profileId),
            stillWatchingEnabled = NotflixStillWatching.enabled(profileId),
            stillWatchingThreshold = NotflixStillWatching.threshold(profileId),
            postPlayRecommendationsEnabled = NotflixPostPlayRules.enabled(profileId),
            showTop10 = NotflixHomeRowsPreference.showTop10(profileId),
            showMyList = NotflixHomeRowsPreference.showMyList(profileId),
            showForYou = NotflixHomeRowsPreference.showForYou(profileId),
            showAddonName = NotflixHomeRowsPreference.showAddonName(profileId),
        )
        return encode(snapshot, source = "notflix-mobile")
    }

    fun importJson(rawJson: String, profileId: Int = ProfileRepository.activeProfileId): ImportResult {
        val parsed = decode(rawJson)
        val snap = parsed.snapshot ?: return ImportResult(0, parsed.error)
        var applied = 0
        snap.accent?.let { name ->
            NotflixAccentColor.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let {
                NotflixAccent.select(it)
                applied++
            }
        }
        snap.countryCode?.let { code ->
            if (code.length == 2 && code.all(Char::isLetter)) {
                NotflixCountryPreference.select(code.uppercase())
                applied++
            }
        }
        snap.directPlayEnabled?.let { NotflixDirectPlay.setEnabled(it, profileId); applied++ }
        snap.stillWatchingEnabled?.let { NotflixStillWatching.setEnabled(it, profileId); applied++ }
        snap.stillWatchingThreshold?.let { NotflixStillWatching.setThreshold(it, profileId); applied++ }
        snap.postPlayRecommendationsEnabled?.let { NotflixPostPlayRules.setEnabled(it, profileId); applied++ }
        snap.showTop10?.let { NotflixHomeRowsPreference.setShowTop10(profileId, it); applied++ }
        snap.showMyList?.let { NotflixHomeRowsPreference.setShowMyList(profileId, it); applied++ }
        snap.showForYou?.let { NotflixHomeRowsPreference.setShowForYou(profileId, it); applied++ }
        snap.showAddonName?.let { NotflixHomeRowsPreference.setShowAddonName(profileId, it); applied++ }
        return ImportResult(appliedPreferences = applied)
    }
}
