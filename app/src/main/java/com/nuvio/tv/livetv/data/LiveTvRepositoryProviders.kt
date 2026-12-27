package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.isPlaceholderTitle
import com.nuvio.tv.livetv.data.LiveTvRepository.HttpStatusException
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.PlaylistAccount
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.record.LiveTvNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import com.nuvio.tv.livetv.data.LiveTvRepository.XtreamLoginError
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.DEFAULT_UA
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.GUIDE_PROBE_BYTES
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.HOUR
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.XTREAM_CHANNEL_LINK
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.ZONE_RECHECK_MS
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.ZONE_RETRY_MS
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.isVodEntry
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.normalize
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Loads an Xtream login through the Xtream API (player_api.php), the way TiviMate does:
 * account check, categories, then live streams, written out as an M3U file so the rest of
 * Live TV treats it like any playlist. Much lighter for the provider than the one-shot
 * get.php playlist, which many panels time out on (HTTP 502) or switch off. Falls back to
 * get.php if the API isn't available.
 */
internal suspend fun LiveTvRepository.ensureCurrentStalker(source: PlaylistSource) {
    stalker.assertCurrent(source)
}
internal fun LiveTvRepository.decodeStalkerEntry(value: String): com.nuvio.stalker.StalkerStreamRef? {
    if (!value.startsWith("stalker-ref:")) return null
    return runCatching { com.nuvio.stalker.StalkerStreamRef.decode(String(android.util.Base64.decode(
        value.removePrefix("stalker-ref:"), android.util.Base64.NO_WRAP), Charsets.UTF_8)) }.getOrNull()
}
/** A complete catalogue is obtained before replacing the last usable private cache. */
internal suspend fun LiveTvRepository.downloadStalker(pl: PlaylistSource, file: File) {
    val client = stalker.client(pl)
    val groups = client.liveGroups().associate { it.id to it.name }
    val channels = client.liveChannels()
    val identity = com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    fun attr(value: String) = value.replace('"', '\'').replace('\n', ' ').replace('\r', ' ')
    try {
        java.util.zip.GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { out ->
            out.appendLine("#EXTM3U")
            out.appendLine("#NUVIO-STALKER-CONFIG:" + identity)
            for (c in channels) {
                val group = groups[c.groupId] ?: "Uncategorized"
                val encodedGroup = "stalker-group:" + android.util.Base64.encodeToString(group.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                val encoded = android.util.Base64.encodeToString(c.stream.copy(sourceIdentity = identity).encode().toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                out.append("#EXTINF:-1 tvg-id=\"").append(attr(c.id)).append("\" tvg-name=\"").append(attr(c.name))
                    .append("\" tvg-logo=\"").append(attr(c.logo.orEmpty())).append("\" group-title=\"")
                    .append(encodedGroup).append('"')
                c.number?.toIntOrNull()?.takeIf { it > 0 }?.let { out.append(" tvg-chno=\"").append(it.toString()).append('"') }
                if (c.archiveEnabled) out.append(" catchup=\"stalker\" catchup-days=\"").append(c.archiveDays.coerceAtLeast(1).toString()).append('"')
                out.append(',').append(c.name.replace('\n', ' ').replace('\r', ' ')).append('\n').append("stalker-ref:").append(encoded).append('\n')
            }
        }
        prefs.withCurrentPlaylist(pl) {
            if (!tmp.renameTo(file)) throw java.io.IOException("Could not save the Stalker channel cache.")
            groupOrderFile(pl.id).writeText(groups.values.joinToString("\n") { it.replace('\n', ' ').replace('\r', ' ') })
        }
    } finally { tmp.delete() }
}
/** Feed portal guide data through the same storage, assignment and time-shift pipeline as XMLTV. */
internal suspend fun LiveTvRepository.downloadStalkerGuide(pl: PlaylistSource, file: File, settings: LiveTvSettings): Boolean {
    val client = stalker.client(pl)
    val identity = com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)
    val channels = _channels.value.filter { it.sourceId == pl.id && it.stalkerRef != null }
    if (channels.isEmpty()) return false
    val ids = channels.mapTo(HashSet()) { it.stalkerRef!!.providerId }
    val now = System.currentTimeMillis()
    val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
    val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24L * HOUR
    // A portal added as the first source: no guide has made the folder yet.
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    val time = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    val stampDate = java.util.Date(0L)
    fun timestamp(ms: Long): String { stampDate.time = ms; return time.format(stampDate) }
    try {
        java.util.zip.GZIPOutputStream(tmp.outputStream()).use { output ->
            val xml = android.util.Xml.newSerializer().apply { setOutput(output, "UTF-8") }
            fun text(tag: String, value: String?) { if (!value.isNullOrBlank()) { xml.startTag(null, tag); xml.text(value); xml.endTag(null, tag) } }
            xml.startDocument("UTF-8", true); xml.startTag(null, "tv")
            for (channel in channels) {
                xml.startTag(null, "channel"); xml.attribute(null, "id", channel.stalkerRef!!.providerId)
                text("display-name", channel.name); xml.endTag(null, "channel")
            }
            val populated = client.streamUsableGuide(settings.epgPastHours, settings.epgFutureDays,
                accept = { p -> p.channelId in ids && p.stopMillis > from && p.startMillis < to &&
                    p.title.isNotBlank() && !(p.description.isNullOrBlank() && isPlaceholderTitle(p.title)) },
                report = { LIVE_REPORT.add(it) }
            ) { p ->
                xml.startTag(null, "programme"); xml.attribute(null, "channel", p.channelId)
                xml.attribute(null, "start", timestamp(p.startMillis))
                xml.attribute(null, "stop", timestamp(p.stopMillis))
                p.archiveProgramId?.let { programmeId ->
                    xml.attribute(null, "stalker-id", programmeId)
                    xml.attribute(null, "stalker-source", identity)
                }
                text("title", p.title); text("desc", p.description); text("category", p.category)
                xml.endTag(null, "programme")
            }
            if (!populated) {
                LIVE_REPORT.add("Stalker guide: no usable listings. " +
                    if (file.exists()) "Kept the saved guide." else "No saved guide yet.")
                return false
            }
            xml.endTag(null, "tv"); xml.endDocument(); xml.flush()
        }
        ensureCurrentStalker(pl)
        val unchanged = file.exists() && sameDecoded(file, tmp)
        return prefs.withCurrentPlaylist(pl) {
            if (unchanged) { file.setLastModified(System.currentTimeMillis()); false }
            else {
                if (!tmp.renameTo(file)) throw java.io.IOException("Could not save the Stalker guide cache.")
                markChanged(file)
                true
            }
        }
    } finally { tmp.delete() }
}
internal suspend fun LiveTvRepository.downloadXtream(pl: PlaylistSource, target: File) = withContext(Dispatchers.IO) {
    require(pl.xtreamBase().isNotBlank()) { "No server set" }
    require(pl.xtreamUsername.isNotBlank() && pl.xtreamPassword.isNotBlank()) { "Username and password are required" }
    val api = pl.xtreamApiUrl()
    val apiResult = runCatching {
        // 1. Account
        val info = JSONObject(getText(api, pl.userAgent))
        // Which stream formats this account may use (some panels turn off .ts and only
        // allow .m3u8; asking for .ts then fails on every channel with "bad http status").
        allowedFormats = info.optJSONObject("user_info")?.optJSONArray("allowed_output_formats")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it).lowercase() }.toSet()
        } ?: emptySet()
        // Catch-up links are in the server's local time. When the server's time zone differs
        // from the TV's (say the server runs on UTC and the TV is in London in summer),
        // every replay started an hour off. Remember the server's zone for catch-up.
        // A server that names no time zone: worked out from its clock instead.
        ZoneFinder.fromServerInfo(info.optJSONObject("server_info"))?.let { (tz, _) ->
            if (tz != pl.serverTimezone) {
                prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(serverTimezone = tz) else it } }
            }
            zoneCheckedAt[pl.id] = System.currentTimeMillis()
        }
        info.optJSONObject("user_info")?.let { ui ->
            accountOf(ui)?.let { saveAccount(pl, it) }
            noteDispatcharr(pl, ui)
            if (ui.optString("auth") == "0") throw XtreamLoginError("Login failed: check the username and password")
            val status = ui.optString("status")
            if (status.isNotBlank() && !status.equals("Active", ignoreCase = true)) {
                throw XtreamLoginError("Account $status")
            }
            ui.optString("exp_date").toLongOrNull()?.let { exp ->
                if (exp > 0 && exp * 1000 < System.currentTimeMillis()) {
                    val date = java.text.DateFormat.getDateInstance().format(java.util.Date(exp * 1000))
                    throw XtreamLoginError("Account expired on $date")
                }
            }
        } ?: if (info.has("user_info")) Unit else error("Not an Xtream API response")

        // 2. Categories (in the provider's order, kept for the guide's group list)
        val categories = HashMap<String, String>()
        val categoryOrder = ArrayList<String>()
        runCatching {
            val arr = org.json.JSONArray(getText("$api&action=get_live_categories", pl.userAgent))
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                categories[c.optString("category_id")] = c.optString("category_name")
                c.optString("category_name").ifBlank { null }?.let { categoryOrder += it }
            }
        }
        if (categoryOrder.isNotEmpty()) runCatching {
            groupOrderFile(pl.id).writeText(categoryOrder.joinToString("\n") { it.replace("\n", " ").replace("\"", "'").trim() })
        }

        // 3. Live streams, streamed straight into an M3U file
        writeXtreamPlaylist(pl, "$api&action=get_live_streams", categories, target)
    }
    val error = apiResult.exceptionOrNull() ?: return@withContext
    if (error is XtreamLoginError) throw error
    if (error is HttpStatusException && (error.code == 401 || error.code == 403)) throw error
    Log.w(TAG, "Xtream API failed for ${pl.name}, trying get.php: ${error.message}")
    // Fallback: the classic one-shot playlist. If that fails too, report the API error.
    runCatching { download(pl.resolvedUrl(), target, pl.userAgent) }
        .onFailure { throw IllegalStateException(error.message ?: it.message) }
}
internal fun LiveTvRepository.xtreamExtension(pl: PlaylistSource): String = when (pl.streamFormat) {
    "ts" -> "ts"
    "m3u8" -> "m3u8"
    // Auto: .ts unless the provider only allows HLS.
    else -> if (allowedFormats.isNotEmpty() && "ts" !in allowedFormats && "m3u8" in allowedFormats) "m3u8" else "ts"
}
/**
 * An add-on's channel list, saved like any playlist (zipped M3U). Its channels' links are
 * placeholders the add-on is asked about when a channel is tuned (see [AddonChannels]).
 * Written to a side file first, so a list cut off half-way leaves the saved one as it was.
 */
/**
 * An add-on list's own guide (Stremio's native EPG), saved as a guide file like any other, so
 * storing, matching, Assign EPG and time shifts all work the same. Its channels are matched to
 * it by their add-on id. Days from the guide's past hours to its days ahead are asked for.
 */
internal suspend fun LiveTvRepository.downloadAddonGuide(pl: PlaylistSource, file: File, settings: LiveTvSettings): Boolean {
    val now = System.currentTimeMillis()
    val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
    val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    try {
        try {
            tmp.outputStream().use { AddonChannels.writeGuide(pl, from, to, it) }
        } catch (e: AddonChannels.AddonLinkException) {
            val moved = addonListMoved(pl) ?: throw e
            tmp.outputStream().use { AddonChannels.writeGuide(moved, from, to, it) }
        }
        val unchanged = file.exists() && sameDecoded(file, tmp)
        if (unchanged) { file.setLastModified(System.currentTimeMillis()); return false }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true) }
        markChanged(file)
        return true
    } finally { tmp.delete() }
}
/**
 * An add-on list whose add-on changed (reinstalled with a new address, or the list's id
 * renamed): looked for in the saved add-on and the installed ones, and saved where it was
 * found, so the next updates (and other TVs through sync) use it. The playlist stays the same,
 * so its favorites, hidden groups and picked guides are kept. Null when it wasn't found.
 */
internal suspend fun LiveTvRepository.addonListMoved(pl: PlaylistSource): PlaylistSource? {
    val installed = runCatching {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, AddonListEntryPoint::class.java)
            .addonRepository().getInstalledAddons().first()
    }.getOrDefault(emptyList())
    val moved = runCatching { AddonChannels.relocate(pl, installed) }
        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        .getOrNull() ?: return null
    val updated = pl.copy(url = moved.url, addonType = moved.type, addonCatalog = moved.catalog)
    prefs.updatePlaylists { list ->
        list.map { if (it.id == pl.id) it.copy(url = moved.url, addonType = moved.type, addonCatalog = moved.catalog) else it }
    }
    LIVE_REPORT.add("Add-on list \"${pl.name}\": the add-on changed; found the list again" +
        (if (moved.url != pl.url) " at the installed add-on's new address" else "") +
        (if (moved.catalog != pl.addonCatalog) " under its new id \"${moved.catalog}\"" else "") + " and saved it")
    return updated
}
internal suspend fun LiveTvRepository.downloadAddonList(pl: PlaylistSource, target: File) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, target.name + ".tmp")
    try {
        val result = try {
            fastGzip(tmp.outputStream()).bufferedWriter().use { out -> AddonChannels.download(pl, out) }
        } catch (e: AddonChannels.AddonLinkException) {
            // The add-on changed (new address or list id): found again and saved, then read from there.
            val moved = addonListMoved(pl) ?: throw e
            fastGzip(tmp.outputStream()).bufferedWriter().use { out -> AddonChannels.download(moved, out) }
        }
        val order = result.order
        // Lists that bring their own guide (Stremio's native EPG) get it as their built-in guide.
        runCatching { if (result.guide) addonGuideFile(pl.id).writeText("1") else addonGuideFile(pl.id).delete() }
        if (order.isNotEmpty()) runCatching {
            groupOrderFile(pl.id).writeText(order.joinToString("\n") { it.replace('\n', ' ').replace('\r', ' ') })
        }
        if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}
internal fun LiveTvRepository.writeXtreamPlaylist(pl: PlaylistSource, url: String, categories: Map<String, String>, target: File) {
    val ext = xtreamExtension(pl)
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, target.name + ".tmp")
    val base = pl.xtreamBase()
    val user = java.net.URLEncoder.encode(pl.xtreamUsername.trim(), "UTF-8")
    val pass = java.net.URLEncoder.encode(pl.xtreamPassword.trim(), "UTF-8")
    var count = 0
    val request = Request.Builder().url(url).header("User-Agent", pl.userAgent.ifBlank { DEFAULT_UA }).build()
    // An import cut off part-way leaves nothing half-written behind (the saved list stays).
    try {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, httpError(response.code))
            val body = response.body ?: error(statusText(R.string.iptv_repository_empty_response))
            // Written zipped straight away (like downloads), instead of saved plain and zipped
            // again afterwards, which read and wrote the whole list a second time.
            fastGzip(tmp.outputStream()).bufferedWriter().use { out ->
                out.write("#EXTM3U\n")
                android.util.JsonReader(body.charStream()).use { reader ->
                    // Most panels send a list; some send the channels keyed by number instead
                    // ({"0": {...}, "1": {...}}), which failed with "Expected BEGIN_ARRAY but was
                    // BEGIN_OBJECT". Both are read.
                    val keyed = reader.peek() == android.util.JsonToken.BEGIN_OBJECT
                    if (keyed) reader.beginObject() else reader.beginArray()
                    while (reader.hasNext()) {
                        if (keyed) {
                            reader.nextName()
                            if (reader.peek() != android.util.JsonToken.BEGIN_OBJECT) { reader.skipValue(); continue }
                        }
                        val f = HashMap<String, String>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val name = reader.nextName()
                            when (reader.peek()) {
                                android.util.JsonToken.STRING -> f[name] = reader.nextString()
                                android.util.JsonToken.NUMBER -> f[name] = reader.nextString()
                                android.util.JsonToken.BOOLEAN -> f[name] = reader.nextBoolean().toString()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        val streamId = f["stream_id"]
                        if (streamId.isNullOrBlank()) continue
                        val title = (f["name"] ?: "Channel $streamId").replace("\n", " ").trim()
                        val attrs = buildString {
                            fun attr(k: String, v: String?) {
                                if (!v.isNullOrBlank()) append(" $k=\"${v.replace("\"", "'")}\"")
                            }
                            attr("tvg-id", f["epg_channel_id"])
                            attr("tvg-name", title)
                            attr("tvg-logo", f["stream_icon"])
                            attr("group-title", categories[f["category_id"]] ?: "Uncategorized")
                            attr("tvg-chno", f["num"])
                            attr("tvg-language", sequenceOf("audio_language", "tvg_language", "language")
                                .mapNotNull(f::get).firstOrNull { it.isNotBlank() }
                                ?.take(256)?.replace('\n', ' ')?.replace('\r', ' '))
                            if (f["tv_archive"] == "1") {
                                attr("catchup", "xc")
                                attr("catchup-days", f["tv_archive_duration"]?.takeIf { it != "0" } ?: "1")
                            }
                        }
                        out.write("#EXTINF:-1$attrs,$title\n")
                        out.write("$base/live/$user/$pass/$streamId.$ext\n")
                        count++
                        if (count % 500 == 0) setStatus(loading = true, message = statusText(R.string.iptv_repository_status_loading_channels, pl.name, count))
                    }
                    if (keyed) reader.endObject() else reader.endArray()
                }
            }
        }
    } catch (e: Throwable) {
        tmp.delete()
        throw e
    }
    if (count == 0) {
        tmp.delete()
        error("The provider returned no live channels")
    }
    if (!tmp.renameTo(target)) {
        tmp.copyTo(target, overwrite = true)
        tmp.delete()
    }
}
/**
 * The server's time zone for catch-up, for playlists that don't know it yet. Tried in turn:
 * the zone the server reports (player_api.php), the gap between the server's clock and the
 * real time (same answer, for servers that don't name a zone), and the time zone written in
 * the provider's own guide (xmltv.php on the same server). The first answer is saved with
 * the playlist, so later replays don't ask again.
 *
 * The lookup runs on its own, so a caller that stops waiting (slow server) doesn't stop it:
 * the zone is still saved when the answer comes. A lookup that failed is tried again after
 * [ZONE_RETRY_MS].
 */
suspend fun LiveTvRepository.learnServerZone(channel: LiveChannel): String? {
    val pl = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId } ?: return null
    pl.serverTimezone.takeIf { it.isNotBlank() }?.let { return it }
    val failed = zoneFailedAt[pl.id]
    if (failed != null && System.currentTimeMillis() - failed < ZONE_RETRY_MS) return null
    return startZoneLookup(pl, channel.url).await()
}
/**
 * A time zone worked out from the server's clock or guide is a fixed offset, which goes wrong
 * when the clocks change: looked up again in the background, at most every [ZONE_RECHECK_MS].
 * Zones the server names (Europe/Amsterdam) follow the clock changes themselves; Xtream
 * logins re-read theirs on every playlist update anyway.
 */
fun LiveTvRepository.recheckServerZone(channel: LiveChannel) {
    scope.launch {
        val pl = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId } ?: return@launch
        if (!ZoneFinder.isWorkedOut(pl.serverTimezone)) return@launch
        val now = System.currentTimeMillis()
        val last = zoneCheckedAt.putIfAbsent(pl.id, now) ?: return@launch // first replay this session: just found or loaded
        if (now - last < ZONE_RECHECK_MS) return@launch
        zoneCheckedAt[pl.id] = now
        startZoneLookup(pl, channel.url)
    }
}
internal fun LiveTvRepository.startZoneLookup(pl: PlaylistSource, channelUrl: String): kotlinx.coroutines.Deferred<String?> =
    synchronized(zoneLookups) {
        zoneLookups[pl.id] ?: scope.async {
            try {
                lookupServerZone(pl, channelUrl)
            } finally {
                synchronized(zoneLookups) { zoneLookups.remove(pl.id) }
            }
        }.also { zoneLookups[pl.id] = it }
    }
internal suspend fun LiveTvRepository.lookupServerZone(pl: PlaylistSource, channelUrl: String): String? {
    // Where to ask: an Xtream login's own server; for an M3U, the server its channel links point to.
    val (host, user, pass) = if (pl.isXtream) {
        Triple(pl.xtreamBase(), pl.xtreamUsername.trim(), pl.xtreamPassword.trim())
    } else {
        val m = Regex("""^(https?://[^?#\s]+?)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE)
            .find(channelUrl) ?: return null
        Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
    }
    val ua = pl.effectiveUserAgent.ifBlank { DEFAULT_UA }
    val login = "username=" + java.net.URLEncoder.encode(user, "UTF-8") + "&password=" + java.net.URLEncoder.encode(pass, "UTF-8")
    val notes = ArrayList<String>()
    // 1 and 2: the server's account info (its time zone, else its clock).
    var found: Pair<String, String>? = runCatching {
        val info = JSONObject(getText("$host/player_api.php?$login", ua)).optJSONObject("server_info")
        ZoneFinder.fromServerInfo(info).also {
            if (it == null) notes += if (info == null) "server: no server details in its reply" else "server: names no time zone or clock"
        }
    }.getOrElse { notes += "server: " + zoneError(it); null }
    // 3: the provider's own guide, on the same server.
    if (found == null) {
        found = runCatching {
            ZoneFinder.fromGuide(firstBytes("$host/xmltv.php?$login", ua, GUIDE_PROBE_BYTES)).also {
                if (it == null) notes += "guide: no times in the first part of it"
            }
        }.getOrElse { notes += "guide: " + zoneError(it); null }
    }
    // 4: a guide already downloaded for this provider (its file is on this box, so the server
    // can't refuse it): one on the provider's own site, an Xtream panel guide, or one named
    // after the playlist. Other guides (third-party sites) are written in their own zone.
    if (found == null) {
        found = runCatching { zoneFromAddedGuides(pl, listOf(host, pl.url, channelUrl)) }.getOrNull()
        if (found == null) notes += "added guides: none from this provider with a time zone in it"
    }
    if (found != null) {
        val (tz, how) = found
        LIVE_REPORT.add("Server time zone for \"${pl.name}\": $tz ($how)")
        zoneFailedAt.remove(pl.id)
        zoneCheckedAt[pl.id] = System.currentTimeMillis()
        prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(serverTimezone = tz) else it } }
        return tz
    }
    LIVE_REPORT.add("Server time zone for \"${pl.name}\": unknown (${notes.joinToString("; ")})")
    zoneFailedAt[pl.id] = System.currentTimeMillis()
    return null
}
/** Step 4 of [lookupServerZone]: the time zone written in a guide of this provider's already on this box. */
internal suspend fun LiveTvRepository.zoneFromAddedGuides(pl: PlaylistSource, links: List<String>): Pair<String, String>? {
    fun site(link: String): String? = runCatching {
        java.net.URI(link.trim()).host?.lowercase()?.split('.')?.filter { it.isNotEmpty() }?.takeLast(2)?.joinToString(".")
    }.getOrNull()?.takeIf { it.contains('.') }
    val sites = links.mapNotNull { site(it) }.toSet()
    val name = normalize(pl.name)
    val guides = prefs.currentEpgSources().filter { it.enabled && it.url.isNotBlank() }.filter { g ->
        site(g.url) in sites || g.url.contains("xmltv.php", ignoreCase = true) ||
            (name.length >= 3 && normalize(g.name).contains(name))
    }
    for (g in guides) {
        val file = epgFile(g.id)
        if (!file.isFile) continue
        val text = withContext(Dispatchers.IO) {
            openMaybeGzip(file).use { String(it.readNBytesCompat(GUIDE_PROBE_BYTES), Charsets.UTF_8) }
        }
        ZoneFinder.fromGuide(text)?.let { (tz, _) -> return tz to "from the guide \"${g.name}\"" }
    }
    return null
}
/** Why a time zone lookup failed, in a few words for the Start-Up Report. */
internal fun LiveTvRepository.zoneError(e: Throwable): String = when (e) {
    is org.json.JSONException -> "its reply wasn't the usual account details"
    is java.net.SocketTimeoutException -> "no answer in time"
    is java.net.UnknownHostException -> "server not found"
    is javax.net.ssl.SSLException -> "secure connection failed"
    is java.io.IOException -> e.message?.takeIf { it.isNotBlank() } ?: "connection failed"
    else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
}
/** Xtream user_info → the account details worth showing. */
internal fun LiveTvRepository.accountOf(ui: JSONObject): PlaylistAccount? {
    if (ui.optString("auth") == "0") return null
    val exp = ui.optString("exp_date").toLongOrNull()?.takeIf { it > 0 }?.times(1000) ?: 0L
    return PlaylistAccount(
        expiresAtMs = exp,
        status = ui.optString("status"),
        maxConnections = ui.connectionCount("max_connections") ?: 0,
        activeConnections = ui.connectionCount("active_cons") ?: 0,
        checkedAtMs = System.currentTimeMillis()
    )
}
internal suspend fun LiveTvRepository.saveAccount(pl: PlaylistSource, a: PlaylistAccount) {
    prefs.setPlaylistAccount(pl.id, a)
    a.expiryLabel()?.let { LIVE_REPORT.add("Account for \"${pl.name}\": expires $it") }
    warnIfExpiring(pl.id, pl.name, a)
}
internal fun LiveTvRepository.warnIfExpiring(id: String, name: String, a: PlaylistAccount) {
    if (!a.expiringSoon() || !expiryWarned.add(id)) return
    val days = a.daysLeft() ?: return
    com.nuvio.tv.livetv.record.LiveTvNotice.show(
        when {
            a.expiresAtMs <= System.currentTimeMillis() -> statusText(R.string.iptv_repository_status_expired, name)
            days == 0L -> statusText(R.string.iptv_repository_status_expires_today, name)
            days == 1L -> statusText(R.string.iptv_repository_status_expires_tomorrow, name)
            else -> context.withAppLocale().resources.getQuantityString(R.plurals.iptv_repository_status_expires_days, days.toInt(), name, days)
        }
    )
}
/**
 * What an M3U playlist offers besides its channels. Its own movie and episode entries (read
 * into On Demand straight from the playlist), and, for playlists from an Xtream provider, the
 * account: the same server's player_api.php has the expiry date and connections, and fuller
 * movie and series details. The login comes from the link itself (…/get.php?username=…) or,
 * for short links that hide it, from the playlist's channel links (…/live/user/pass/123.ts);
 * one found in the channel links is only kept once the provider accepts it.
 */
/** Remembers whether a playlist's server is Dispatcharr (from its Xtream login reply). */
internal suspend fun LiveTvRepository.noteDispatcharr(pl: PlaylistSource, userInfo: JSONObject) {
    val isIt = PlaylistSource.isDispatcharrReply(userInfo)
    if (isIt == pl.dispatcharr) return
    prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(dispatcharr = isIt) else it } }
}
internal suspend fun LiveTvRepository.refreshM3uAccount(pl: PlaylistSource) = withContext(Dispatchers.IO) {
    if (pl.hasCatalog) return@withContext
    val file = playlistFile(pl.id)
    val scan = if (file.exists()) scanPlaylistLinks(file) else null
    val hasVodEntries = scan?.second ?: pl.vodInPlaylist
    val login = pl.loginInLink() ?: scan?.first
    // The login kept for the channel links: the accepted one, the last accepted one when the
    // provider can't be asked right now, or none when the links no longer carry one.
    var kept: Triple<String, String, String>? =
        if (scan != null && scan.first == null) null
        else pl.linkServer.takeIf { it.isNotBlank() }?.let { Triple(it, pl.linkUsername, pl.linkPassword) }
    if (login != null) {
        val (server, user, pass) = login
        fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val ua = pl.effectiveUserAgent.ifBlank { DEFAULT_UA }
        val checked = runCatching {
            val ui = JSONObject(getText("$server/player_api.php?username=${enc(user)}&password=${enc(pass)}", ua)).optJSONObject("user_info")
                ?: error("the provider's answer had no account details")
            if (ui.has("auth") && ui.optInt("auth", 1) == 0) error("the provider didn't accept the login")
            ui
        }
        checked.onSuccess { ui ->
            kept = login
            accountOf(ui)?.let { saveAccount(pl, it) }
            noteDispatcharr(pl, ui)
        }.onFailure { e ->
            LIVE_REPORT.add(
                "Playlist \"${pl.name}\": couldn't check the Xtream login with ${server.substringAfter("://")} (${e.message ?: e.javaClass.simpleName})" +
                    if (hasVodEntries) "; movies and series come from the playlist itself" else ""
            )
        }
    }
    val keptNow = kept
    val loginChanged = (keptNow?.first ?: "") != pl.linkServer || (keptNow?.second ?: "") != pl.linkUsername || (keptNow?.third ?: "") != pl.linkPassword
    if (!loginChanged && hasVodEntries == pl.vodInPlaylist) return@withContext
    prefs.updatePlaylists { list ->
        list.map {
            if (it.id != pl.id) it
            else {
                // Movies and series found for the first time: switched on, like a new Xtream
                // login (playlists saved before On Demand existed had them off, which meant
                // nothing for an M3U playlist until now). Not when the user switched them off.
                val hadVod = it.vodInPlaylist || it.linkServer.isNotBlank() || it.loginInLink() != null
                val hasVod = hasVodEntries || keptNow != null || it.loginInLink() != null
                it.copy(
                    linkServer = keptNow?.first ?: "", linkUsername = keptNow?.second ?: "", linkPassword = keptNow?.third ?: "",
                    vodInPlaylist = hasVodEntries,
                    importVod = if (!hadVod && hasVod && !it.vodSwitchSet) true else it.importVod
                )
            }
        }
    }
    if (loginChanged) LIVE_REPORT.add(
        if (keptNow == null) "Playlist \"${pl.name}\": no Xtream login in its links any more"
        else "Playlist \"${pl.name}\": Xtream login found in its links and accepted"
    )
    if (hasVodEntries != pl.vodInPlaylist) LIVE_REPORT.add(
        "Playlist \"${pl.name}\": " + if (hasVodEntries) "lists movies or episodes, added to On Demand" else "no longer lists movies or episodes"
    )
}
/**
 * Reads a playlist's links for two things: the Xtream login in its channel links (the first
 * ".../live/user/pass/123.ts", /movie/, /series/ or short ".../user/pass/123" link) and
 * whether it lists movies or episodes. Stops as soon as it has both.
 */
internal fun LiveTvRepository.scanPlaylistLinks(file: File): Pair<Triple<String, String, String>?, Boolean>? = runCatching {
    var login: Triple<String, String, String>? = null
    var vod = false
    val loginMatcher = XTREAM_CHANNEL_LINK.toPattern().matcher("")
    openMaybeGzip(file).reader(Charsets.UTF_8).buffered(64 * 1024).useLines { lines ->
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line[0] == '#') continue
            val link = line.substringBefore('|')
            if (!vod && isVodEntry(link)) vod = true
            if (login == null && loginMatcher.reset(link).matches()) {
                fun dec(v: String) = runCatching { java.net.URLDecoder.decode(v.replace("+", "%2B"), "UTF-8") }.getOrDefault(v)
                val server = PlaylistSource.cleanXtreamServer(loginMatcher.group(1).orEmpty())
                val user = dec(loginMatcher.group(2).orEmpty())
                val pass = dec(loginMatcher.group(3).orEmpty())
                if (server.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) login = Triple(server, user, pass)
            }
            if (vod && login != null) break
        }
    }
    login to vod
}.getOrNull()
