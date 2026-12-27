package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

internal fun LiveTvPreferences.decodePlaylists(raw: String?): List<PlaylistSource> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PlaylistSource(
                id = o.optString("id"),
                name = o.optString("name"),
                url = o.optString("url"),
                enabled = o.optBoolean("enabled", true),
                userAgent = o.optString("userAgent"),
                fallbackUserAgent = o.optString("fallbackUserAgent"),
                useEmbeddedEpg = o.optBoolean("useEmbeddedEpg", true),
                xtreamServer = o.optString("xtreamServer"),
                xtreamUsername = o.optString("xtreamUsername"),
                xtreamPassword = o.optString("xtreamPassword"),
                xtreamBackupHosts = o.optJSONArray("xtreamBackupHosts")?.let { hosts ->
                    (0 until hosts.length()).map { hosts.optString(it) }
                }.orEmpty(),
                lastUpdatedMs = o.optLong("lastUpdatedMs"),
                lastError = o.optString("lastError").ifBlank { null },
                channelCount = o.optInt("channelCount"),
                // Logins from before On Demand existed stay off until you switch them on.
                importVod = o.optBoolean("importVod", false),
                importLive = o.optBoolean("importLive", true),
                sportsOnly = o.optBoolean("sportsOnly", false),
                streamFormat = o.optString("streamFormat").ifBlank { "auto" },
                serverTimezone = o.optString("serverTimezone"),
                catchupTimezone = o.optString("catchupTimezone"),
                catchupNoHlsSince = o.optLong("catchupNoHlsSince", 0L),
                catchupFormat = o.optString("catchupFormat"),
                logoSource = o.optString("logoSource").ifBlank { "playlist" },
                guideShiftMinutes = o.optInt("guideShiftMinutes", 0),
                catchupShiftMinutes = o.optInt("catchupShiftMinutes", 0),
                guidesOff = o.optJSONArray("guidesOff")?.let { a -> (0 until a.length()).mapNotNullTo(HashSet()) { a.optString(it).ifBlank { null } } }.orEmpty(),
                sourceType = o.optString("sourceType").ifBlank { o.optString("providerKind").ifBlank { if (o.optJSONObject("stalkerConfig") != null || o.optJSONObject("stalker") != null) "stalker" else "" } },
                stalkerConfig = (o.optJSONObject("stalkerConfig") ?: o.optJSONObject("stalker"))?.let { value ->
                    runCatching { com.nuvio.stalker.StalkerConfig.fromJson(kotlinx.serialization.json.Json.parseToJsonElement(value.toString()) as kotlinx.serialization.json.JsonObject) }.getOrNull()
                },
                linkServer = o.optString("linkServer"),
                linkUsername = o.optString("linkUsername"),
                linkPassword = o.optString("linkPassword"),
                vodInPlaylist = o.optBoolean("vodInPlaylist", false),
                vodSwitchSet = o.optBoolean("vodSwitchSet", false),
                addonType = o.optString("addonType"),
                addonCatalog = o.optString("addonCatalog"),
                guideNameMatch = o.optBoolean("guideNameMatch", true),
                dispatcharr = o.optBoolean("dispatcharr", false),
                lineupM3uUrl = if (o.has("lineupM3uUrl")) o.optString("lineupM3uUrl") else null,
                ownerProfileId = o.optInt("owner", 0)
            )
        }
    }.getOrDefault(emptyList())
}
internal fun LiveTvPreferences.encodePlaylists(list: List<PlaylistSource>): String {
    val arr = JSONArray()
    list.forEach { s ->
        arr.put(
            JSONObject()
                .put("id", s.id).put("name", s.name).put("url", s.url)
                .put("enabled", s.enabled).put("userAgent", s.userAgent)
                .put("fallbackUserAgent", s.fallbackUserAgent)
                .put("useEmbeddedEpg", s.useEmbeddedEpg)
                .put("xtreamServer", s.xtreamServer).put("xtreamUsername", s.xtreamUsername)
                .put("xtreamPassword", s.xtreamPassword)
                .apply { if (s.xtreamBackupHosts.isNotEmpty()) put("xtreamBackupHosts", org.json.JSONArray(s.xtreamBackupHosts)) }
                .put("linkServer", s.linkServer).put("linkUsername", s.linkUsername)
                .put("linkPassword", s.linkPassword).put("vodInPlaylist", s.vodInPlaylist).put("vodSwitchSet", s.vodSwitchSet)
                .put("lastUpdatedMs", s.lastUpdatedMs).put("lastError", s.lastError ?: "")
                .put("channelCount", s.channelCount)
                .put("importVod", s.importVod)
                .put("importLive", s.importLive)
                .apply { if (s.sportsOnly) put("sportsOnly", true) }
                .put("streamFormat", s.streamFormat)
                .put("serverTimezone", s.serverTimezone)
                .put("catchupTimezone", s.catchupTimezone)
                .put("catchupNoHlsSince", s.catchupNoHlsSince)
                .apply { if (s.catchupFormat.isNotBlank()) put("catchupFormat", s.catchupFormat) }
                .put("logoSource", s.logoSource)
                .put("guideShiftMinutes", s.guideShiftMinutes)
                .put("catchupShiftMinutes", s.catchupShiftMinutes)
                .apply {
                    if (s.dispatcharr) put("dispatcharr", true)
                    if (s.isXtream) s.lineupM3uUrl?.let { put("lineupM3uUrl", it) }
                    if (s.ownerProfileId > 0) put("owner", s.ownerProfileId)
                    if (s.addonCatalog.isNotBlank()) put("addonType", s.addonType).put("addonCatalog", s.addonCatalog)
                    if (!s.guideNameMatch) put("guideNameMatch", false)
                    if (s.guidesOff.isNotEmpty()) put("guidesOff", JSONArray(s.guidesOff.sorted()))
                    val type = if (s.isStalker) "stalker" else s.sourceType
                    if (type.isNotBlank()) put("sourceType", type)
                    s.stalkerConfig?.let { put("stalkerConfig", JSONObject(it.toJson().toString())) }
                }
        )
    }
    return arr.toString()
}
internal fun LiveTvPreferences.decodeEpgs(raw: String?): List<EpgSource> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            EpgSource(
                id = o.optString("id"),
                name = o.optString("name"),
                url = o.optString("url"),
                enabled = o.optBoolean("enabled", true),
                lastUpdatedMs = o.optLong("lastUpdatedMs"),
                lastError = o.optString("lastError").ifBlank { null },
                programCount = o.optInt("programCount"),
                shiftMinutes = o.optInt("shiftMinutes", 0),
                userAgent = o.optString("userAgent"),
                fallbackUserAgent = o.optString("fallbackUserAgent"),
                ownerProfileId = o.optInt("owner", 0)
            )
        }
    }.getOrDefault(emptyList())
}
internal fun LiveTvPreferences.encodeEpgs(list: List<EpgSource>): String {
    val arr = JSONArray()
    list.forEach { s ->
        arr.put(
            JSONObject()
                .put("id", s.id).put("name", s.name).put("url", s.url)
                .put("enabled", s.enabled).put("lastUpdatedMs", s.lastUpdatedMs)
                .put("lastError", s.lastError ?: "").put("programCount", s.programCount)
                .put("shiftMinutes", s.shiftMinutes)
                .put("userAgent", s.userAgent).put("fallbackUserAgent", s.fallbackUserAgent)
                .apply { if (s.ownerProfileId > 0) put("owner", s.ownerProfileId) }
        )
    }
    return arr.toString()
}
internal fun LiveTvPreferences.decodeStringList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())
}
internal fun LiveTvPreferences.encodeStringList(list: List<String>): String = JSONArray(list).toString()
internal fun LiveTvPreferences.decodeListMap(raw: String?): Map<String, List<String>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val o = JSONObject(raw)
        o.keys().asSequence().associateWith { k ->
            val arr = o.optJSONArray(k) ?: JSONArray()
            (0 until arr.length()).map { arr.getString(it) }
        }
    }.getOrDefault(emptyMap())
}
internal fun LiveTvPreferences.encodeListMap(map: Map<String, List<String>>): String {
    val o = JSONObject()
    map.forEach { (k, v) -> o.put(k, JSONArray(v)) }
    return o.toString()
}
internal fun LiveTvPreferences.decodeStringMap(raw: String?): Map<String, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val o = JSONObject(raw)
        o.keys().asSequence().associateWith { o.optString(it) }
    }.getOrDefault(emptyMap())
}
internal fun LiveTvPreferences.encodeStringMap(map: Map<String, String>): String {
    val o = JSONObject()
    map.forEach { (k, v) -> o.put(k, v) }
    return o.toString()
}
internal fun LiveTvPreferences.decodeCustomGroups(raw: String?): List<CustomGroup> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val keys = o.optJSONArray("keys")
            CustomGroup(
                id = o.optString("id"),
                name = o.optString("name"),
                channelKeys = if (keys == null) emptyList() else (0 until keys.length()).map { keys.getString(it) }
            )
        }
    }.getOrDefault(emptyList())
}
internal fun LiveTvPreferences.encodeCustomGroups(list: List<CustomGroup>): String {
    val arr = JSONArray()
    list.forEach { g ->
        arr.put(JSONObject().put("id", g.id).put("name", g.name).put("keys", JSONArray(g.channelKeys)))
    }
    return arr.toString()
}
