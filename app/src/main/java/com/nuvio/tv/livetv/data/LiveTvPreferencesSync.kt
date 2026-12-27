package com.nuvio.tv.livetv.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nuvio.tv.livetv.sync.UsenetBackup
import com.nuvio.tv.livetv.sync.DeviceSettingsBackup
import com.nuvio.tv.livetv.sync.PlaybackSettingsBackup
import com.nuvio.tv.livetv.sync.TvSharedSettingsSync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

/** Kept identical for change detection and the portable backup payload. */
internal fun LiveTvPreferences.syncString(name: String, value: String): String = when (name) {
    Keys.playlists.name -> encodePlaylists(decodePlaylists(value).map {
        it.copy(lastUpdatedMs = 0, lastError = null, channelCount = 0, serverTimezone = "", catchupNoHlsSince = 0L)
    })
    Keys.epgs.name -> encodeEpgs(decodeEpgs(value).map {
        it.copy(lastUpdatedMs = 0, lastError = null, programCount = 0, fallbackUserAgent = "")
    })
    else -> value
}
internal fun LiveTvPreferences.isExternalBackupKey(name: String): Boolean =
    name == com.nuvio.tv.settings.sharing.SharingBackup.KEY || name == com.nuvio.tv.settings.sharing.SharingPolicy.KEY || name.startsWith(com.nuvio.tv.settings.sharing.SharingTransfer.PREFIX + "tv_") ||
    TvSharedSettingsSync.isFamily(name) || name == com.nuvio.vpn.android.VpnBackup.KEY || name == DeviceSettingsBackup.KEY ||
        name == DeviceSettingsBackup.NETWORK_FOLDER || UsenetBackup.isKey(name) || PlaybackSettingsBackup.isKey(name)
/** Older clients can preserve unknown keys in DataStore. Move secrets into their owner. */
internal suspend fun LiveTvPreferences.migrateLegacyUsenet() {
    val legacy = JSONObject()
    store.data.first().asMap().forEach { (key, value) ->
        if (UsenetBackup.isKey(key.name) && value is String) {
            legacy.put(key.name, JSONObject().put("t", "str").put("v", value))
        }
    }
    if (legacy.length() == 0) return
    // Never stops sync: entries that can't be adopted yet stay here (they aren't synced from here).
    val keep = runCatching { usenetBackup.migrateLegacy(legacy) }.getOrElse { return }
    store.edit { p ->
        p.asMap().keys.filter { UsenetBackup.isKey(it.name) && it.name !in keep }.forEach {
            @Suppress("UNCHECKED_CAST")
            p.remove(it as Preferences.Key<Any>)
        }
    }
}
/**
 * Everything worth carrying to another TV, as JSON: sources, settings, favorites, hidden
 * channels, groups, renames and EPG assignments. Left out: what this TV last watched, and
 * download status (last updated, errors, counts), which differs per TV and changes constantly.
 */
internal suspend fun LiveTvPreferences.sharingRead(profile: Int, fields: List<com.nuvio.tv.settings.sharing.SharingField>): Map<String,kotlinx.serialization.json.JsonElement> {
    val raw = rawStore.data.first()
    val visible = withMyMenu(profileView(raw,profile),profile).toMutablePreferences()
    fun value(p: Preferences,key: String) = p.asMap().entries.firstOrNull { it.key.name == key }?.value?.let(com.nuvio.tv.settings.sharing.SharingValue::encode)
    com.nuvio.tv.settings.sharing.SharingLiveRouting.project(profile,{value(raw,it)},{value(visible,it)}) { key,v -> com.nuvio.tv.settings.sharing.SharingNative.put(visible,key,v) }
    return fields.mapNotNull { f -> com.nuvio.tv.settings.sharing.SharingSnapshot.read(value(visible,f.key),f)?.let { f.id to it } }.toMap()
}
internal suspend fun LiveTvPreferences.sharingWrite(profile: Int, fields: List<com.nuvio.tv.settings.sharing.SharingField>, values: Map<String,kotlinx.serialization.json.JsonElement>,guard:()->Unit={},shared:Boolean=false) {
    rawStore.edit { p ->
        guard()
        for ((key,group) in fields.groupBy { it.key }) {
            val target = if(group.all { !it.profiled }) key else com.nuvio.tv.settings.sharing.SharingLiveRouting.slot(key,profile,if(shared) com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES else com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE)
            val old = p.asMap().entries.firstOrNull { it.key.name == target }?.value?.let(com.nuvio.tv.settings.sharing.SharingValue::encode)
            val value=com.nuvio.tv.settings.sharing.SharingSnapshot.patch(old,group,values)
            com.nuvio.tv.settings.sharing.SharingNative.put(p,target,value)
        }
    }
}
internal suspend fun LiveTvPreferences.sharingExport(out: JSONObject,backup:Boolean=false) {
    val rules=com.nuvio.tv.settings.sharing.SharingPolicy.current
    for(profile in sharingNative.profileList().map { it.id }.ifEmpty { listOf(1) }) {
        val fields = com.nuvio.tv.settings.sharing.SharingCatalog.fields.filter {
            (it.profiled || profile == 1) &&
                (if (backup) !it.ownerManaged && (it.owner != "live" || it.profiled) else it.canBridge) &&
                (backup || rules.canSync(it, profile)) &&
                (backup || rules.isManaged(it, profile) || it.directBridge)
        }
        val values=sharingNative.read(profile,fields.filter { it.owner!="live" })+sharingRead(profile,fields.filter { it.owner=="live" })
        for(field in fields) {
            val value=values[field.id]
            out.put(com.nuvio.tv.settings.sharing.SharingTransfer.wire(field,profile),JSONObject(com.nuvio.tv.settings.sharing.SharingTransfer.entry(field,profile,value).toString()))
        }
    }
}
internal suspend fun LiveTvPreferences.sharingRestore(data: JSONObject,backup:Boolean=false) {
    val available=sharingNative.profileList().mapTo(HashSet()) { it.id }.ifEmpty { setOf(1) }
    val entries=data.keys().asSequence().mapNotNull { key ->
        com.nuvio.tv.settings.sharing.SharingTransfer.incoming(key,kotlinx.serialization.json.Json.parseToJsonElement(data.get(key).toString()),backup)
    }.toList().filter { it.profile in available && sharingNative.alive(it.profile) }
    if(entries.isEmpty()) return
    var rules=com.nuvio.tv.settings.sharing.SharingPolicy.current
    val prior=rules
    val pinned=if(backup) emptyList() else entries.filter {it.field.profiled && it.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES}
        .flatMap {e->prior.privateSyncOverrides(e.field,available).map {e.field to it}}.distinct()
    for((field,profile) in pinned) {
        val values=if(field.owner=="live") sharingRead(profile,listOf(field)) else sharingNative.read(profile,listOf(field))
        if(field.owner=="live") sharingWrite(profile,listOf(field),values) else sharingNative.write(profile,listOf(field),values)
        rules=rules.withScope(field,profile,com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE).manage(field,profile)
    }
    for(e in entries) if(e.field.profiled) rules=if(e.shared) rules.copy(allProfiles=rules.allProfiles+e.field.id,revision=rules.revision+1) else if(e.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES) rules.join(e.field,e.profile) else rules.withScope(e.field,e.profile,com.nuvio.tv.settings.sharing.SharingScope.THIS_PROFILE).manage(e.field,e.profile)
    for((slot,group) in entries.groupBy {it.profile to (it.scope==com.nuvio.tv.settings.sharing.SharingScope.ALL_PROFILES)}) {
        val values=group.mapNotNull {e->e.value?.let {e.field.id to it}}.toMap()
        val live=group.filter {it.field.owner=="live"}.map {it.field}
        val native=group.filter {it.field.owner!="live"}.map {it.field}
        if(live.isNotEmpty()) sharingWrite(slot.first,live,values,shared=slot.second)
        sharingNative.write(slot.first,native,values,shared=slot.second)
    }
    if(rules.encode()!=com.nuvio.tv.settings.sharing.SharingPolicy.current.encode()) com.nuvio.tv.settings.sharing.SharingPolicy.save(rules)
}
