package com.nuvio.tv.livetv.sync

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import android.os.Build
import android.util.Base64
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.livetv.data.ForkHttp

/** What the settings screen shows. */
data class DriveSyncState(
    val available: Boolean = false,
    val connected: Boolean = false,
    val email: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Set while signing in: show this code and address to the user. */
    val signIn: SignInPrompt? = null
)

/** [qrUrl] is what the QR code opens: a link with the code filled in if Google gives one. */
data class SignInPrompt(val userCode: String, val url: String, val qrUrl: String, val expiresAtMs: Long)

/** The Google account this device is connected to. [id] tells accounts apart; [email] is what the person sees. */
data class DriveAccount(val id: String, val email: String?)

/**
 * This device's connection to the person's own Google Drive, where [LiveTvCloudSync] keeps their Nuvio setup.
 *
 * The saved file lives in the app's private folder in their Drive, and nothing is stored anywhere else. Sign-in is
 * Google's "TVs and Limited Input devices" flow: a code here, approved on a phone.
 */
@Singleton
class LiveTvDriveSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val repository: LiveTvRepository
) : SetupStore {
    private fun text(@StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = context.applicationContext.getSharedPreferences("livetv_drive_sync", Context.MODE_PRIVATE)
    private val http = ForkHttp.builder()
        // IPv4 first, like Nuvio's own connections: many VPNs (and some routers) leave IPv6
        // half working, and each Google address then hung until it timed out.
        .dns(com.nuvio.tv.core.network.IPv4FirstDns(com.nuvio.tv.livetv.data.ForkDns.app))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val clientId = BuildConfig.GOOGLE_DRIVE_CLIENT_ID
    private val clientSecret = BuildConfig.GOOGLE_DRIVE_CLIENT_SECRET

    private val _state = MutableStateFlow(loadState())
    override val state: StateFlow<DriveSyncState> = _state.asStateFlow()

    private var signInJob: Job? = null
    // A late Drive response belongs only to the sign-in that started the operation.
    @kotlin.concurrent.Volatile private var connection = Any()
    private var accessToken: String? = null
    private var accessTokenExpiresAt = 0L
    private fun loadState() = DriveSyncState(
        available = clientId.isNotBlank() && clientSecret.isNotBlank(),
        connected = store.getString(KEY_REFRESH, null) != null,
        email = store.getString(KEY_EMAIL, null)
    )

    private val _account = MutableStateFlow(savedAccount())
    override val account: StateFlow<DriveAccount?> = _account.asStateFlow()

    private fun savedAccount(): DriveAccount? {
        if (!_state.value.available || store.getString(KEY_REFRESH, null) == null) return null
        val email = store.getString(KEY_EMAIL, null)
        return DriveAccount("drive_" + sha(email ?: store.getString(KEY_NO_EMAIL_ID, null).orEmpty()).take(24), email)
    }

    @Volatile override var onNewSignIn: ((DriveAccount) -> Unit)? = null

    // ------------------------------------------------------------------ sign-in

    override fun beginSignIn() {
        if (!_state.value.available) return
        signInJob?.cancel()
        signInJob = scope.launch {
            _state.value = _state.value.copy(busy = true, message = null, signIn = null)
            // Ask for the private app folder (plus the email, to show which account is connected).
            // If Google won't allow that set for this project, fall back step by step, ending with
            // a normal Drive file the app creates ("Nuvio Live TV backup").
            var codes = JSONObject()
            var mode = MODE_APPDATA
            for ((scopes, m) in SCOPE_ATTEMPTS) {
                codes = runCatching {
                    postForm("https://oauth2.googleapis.com/device/code", mapOf("client_id" to clientId, "scope" to scopes))
                }.getOrElse {
                    _state.value = _state.value.copy(busy = false, message = text(R.string.iptv_status_google_unreachable))
                    return@launch
                }
                mode = m
                Log.w(TAG, "device/code ($m): error=${codes.optString("error")} desc=${codes.optString("error_description")} client=${clientId.take(12)}..${clientId.takeLast(24)} len=${clientId.length}")
                if (codes.optString("error") != "invalid_scope") break
                Log.w(TAG, "Scopes refused ($scopes): ${codes.optString("error_description")}")
            }
            val deviceCode = codes.optString("device_code")
            val userCode = codes.optString("user_code")
            if (deviceCode.isBlank() || userCode.isBlank()) {
                Log.w(TAG, "sign-in code request failed: ${codes.optString("error")} (${codes.optString("error_description")})")
                _state.value = _state.value.copy(busy = false, message = googleError(codes))
                return@launch
            }
            val url = codes.optString("verification_url").ifBlank { "https://www.google.com/device" }
            val qrUrl = codes.optString("verification_uri_complete").ifBlank { url }
            val expiresAt = System.currentTimeMillis() + codes.optLong("expires_in", 1800) * 1000
            var interval = codes.optLong("interval", 5).coerceAtLeast(5)
            _state.value = _state.value.copy(busy = false, signIn = SignInPrompt(userCode, url, qrUrl, expiresAt))

            while (System.currentTimeMillis() < expiresAt) {
                delay(interval * 1000)
                val token = runCatching {
                    postForm(
                        "https://oauth2.googleapis.com/token",
                        mapOf(
                            "client_id" to clientId,
                            "client_secret" to clientSecret,
                            "device_code" to deviceCode,
                            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
                        )
                    )
                }.getOrNull() ?: continue
                when (token.optString("error")) {
                    "" -> {
                        store.edit().putString(KEY_MODE, mode).apply()
                        onSignedIn(token)
                        return@launch
                    }
                    "authorization_pending" -> Unit
                    "slow_down" -> interval += 5
                    "access_denied" -> {
                        _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_sign_in_declined))
                        return@launch
                    }
                    else -> {
                        Log.w(TAG, "token poll: error=${token.optString("error")} desc=${token.optString("error_description")} secretLen=${clientSecret.length}")
                        _state.value = _state.value.copy(signIn = null, message = googleError(token))
                        return@launch
                    }
                }
            }
            _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_sign_in_code_expired))
        }
    }

    override fun cancelSignIn() {
        signInJob?.cancel()
        _state.value = _state.value.copy(signIn = null, busy = false)
    }

    private suspend fun onSignedIn(token: JSONObject) {
        val refresh = token.optString("refresh_token")
        if (refresh.isBlank()) {
            _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_google_no_sign_in))
            return
        }
        // Google's permission screen lets people untick the Drive box; then the token has no Drive scope
        // and every backup fails with a 403. Say so instead of looking connected.
        val granted = token.optString("scope")
        Log.w(TAG, "Granted scopes: $granted")
        if (granted.isNotBlank() && "auth/drive" !in granted) {
            _state.value = _state.value.copy(signIn = null, message = text(R.string.iptv_status_google_drive_not_granted))
            return
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        resetConnection()
        accessToken = token.optString("access_token")
        accessTokenExpiresAt = System.currentTimeMillis() + token.optLong("expires_in", 3600) * 1000
        val email = emailFromIdToken(token.optString("id_token"))
        // A new sign-in can be a different Google account (or the old file was revoked): the
        // cached file id belongs to the previous account, and reading it would fail with 403.
        // Search again under the account that just signed in.
        store.edit()
            .putString(KEY_REFRESH, refresh)
            .putString(KEY_EMAIL, email)
            .putString(KEY_NO_EMAIL_ID, UUID.randomUUID().toString()) // Two accounts without a known address are never taken for one
            .apply()
        _state.value = _state.value.copy(connected = true, email = email, signIn = null, busy = false, message = null)
        val now = savedAccount()
        now?.let { onNewSignIn?.invoke(it) }
        _account.value = now
    }

    // Do not carry a file ID or a token to another account.
    private fun resetConnection() {
        connection = Any()
        accessToken = null
        accessTokenExpiresAt = 0L
        store.edit().remove(KEY_REFRESH).remove(KEY_EMAIL).remove(KEY_NO_EMAIL_ID).remove(KEY_FILE_ID).apply()
        _account.value = null
    }

    override fun disconnect() {
        val refresh = store.getString(KEY_REFRESH, null)
        cancelSignIn()
        resetConnection()
        store.edit().remove(KEY_MODE).apply()
        _state.value = _state.value.copy(connected = false, email = null, busy = false, message = text(R.string.iptv_status_drive_disconnected))
        if (refresh != null) scope.launch {
            runCatching { postForm("https://oauth2.googleapis.com/revoke", mapOf("token" to refresh)) }
        }
    }

    // ------------------------------------------------------------------ the saved copy

    private val file = DriveSetupFile(
        inAppFolder = { isAppDataMode },
        savedId = { store.getString(KEY_FILE_ID, null) },
        saveId = { id -> store.edit().apply { if (id == null) remove(KEY_FILE_ID) else putString(KEY_FILE_ID, id) }.apply() },
        send = ::send
    )

    override suspend fun savedCopy(): DriveCopy? = file.read()

    override suspend fun saveCopy(from: String?, data: JSONObject): DriveSave {
        val content = JSONObject()
            .put("format", 1)
            .put("savedAt", System.currentTimeMillis())
            .put("device", Build.MODEL ?: "TV")
            .put("data", data)
            .toString()
        if (content.toByteArray().size > DriveSetupFile.MAX_BYTES) return DriveSave.TOO_BIG
        return if (file.save(from, content)) DriveSave.SAVED else DriveSave.CONFLICT
    }

    override suspend fun earlierCopy(): JSONObject? = file.earlier()

    override suspend fun deleteCopy() = file.delete()

    /** Makes a Drive request with this connection's sign-in. A change of account meanwhile fails it. */
    private suspend fun send(request: Request.Builder): String {
        val current = connection
        val token = checkNotNull(token()) { "No Drive sign-in" }
        check(current === connection) { "Drive account changed" }
        return execute(request.header("Authorization", "Bearer $token").build())
    }

    // ------------------------------------------------------------------ writing a setup here

    internal suspend fun applyLocally(data: JSONObject, includeDeviceSettings: Boolean = false) {
        run {
            val before = if (includeDeviceSettings) prefs.exportForBackup() else prefs.exportForSync()
            val playlistsBefore = prefs.currentPlaylists()
            val changed = if (includeDeviceSettings) prefs.importFromBackup(data)
                else prefs.importFromSync(projectXtreamBackupHosts(data, playlistsBefore))
            val after = if (includeDeviceSettings) prefs.exportForBackup() else prefs.exportForSync()
            com.nuvio.tv.livetv.model.PlaylistServerChanges.lines(playlistsBefore, prefs.currentPlaylists())
                .forEach { com.nuvio.tv.livetv.model.LiveTvLoadReport.add(it) }
            // What really changed here. Nothing: no reload at all (it used to reload Live TV,
            // reading the guide again, on every sync, often twice at start-up).
            val keys = (before.keys().asSequence() + after.keys().asSequence()).toSet()
                .filter { k -> before.opt(k)?.toString() != after.opt(k)?.toString() }
            if (keys.isEmpty() && changed.isEmpty()) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sync: other TV's setup is the same as this one; nothing to reload")
                return
            }
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Sync: applied changes from your other TV (${keys.take(6).joinToString()}${if (keys.size > 6) "…" else ""})")
            // Download any playlists or guides this TV doesn't have yet, playlists whose address
            // or login changed on the other TV, and rebuild the guide.
            repository.reloadAfterSync(changed)
            delay(500)
        }
    }

    /**
     * Combines two setups setting by setting: whatever this TV changed since the last sync
     * ([base]) is kept, everything else comes from the other TV. Without a base, [localWinsWithoutBase]
     * decides.
     */
    internal fun merge(
        base: JSONObject?,
        local: JSONObject,
        remote: JSONObject,
        localWinsWithoutBase: Boolean,
        removedHere: Set<String>
    ): JSONObject {
        if (base == null) {
            // Nothing synced on this TV yet (or since an older version): one side's settings win,
            // but playlists and guides from both are kept. Taking one TV's whole list lost the
            // playlists only the other TVs had.
            val (first, second) = if (localWinsWithoutBase) local to remote else remote to local
            val out = JSONObject(first.toString())
            // Older backups and devices can lack newer external settings. An absent family
            // must not erase the copy held by the other device on the first reconciliation.
            second.keys().forEach { key ->
                if (!out.has(key) && (UsenetBackup.isKey(key) || PlaybackSettingsBackup.isKey(key) || TvSharedSettingsSync.isFamily(key) || key == DeviceSettingsBackup.KEY)) {
                    out.put(key, second.get(key))
                }
            }
            for (k in SOURCE_LISTS) {
                val a = first.optJSONObject(k)
                val b = second.optJSONObject(k)
                val shell = a ?: b ?: continue
                runCatching { unionSources(a?.optString("v") ?: "[]", b?.optString("v") ?: "[]", removedHere, local.optJSONObject(k)?.optString("v")) }.getOrNull()
                    ?.let { out.put(k, JSONObject(shell.toString()).put("v", it)) }
            }
            // Favorites, your own groups, copies and hidden lists are combined item by item, never
            // one side's list replacing the other's: signing in on a TV that already had groups
            // used to lose them (or the saved copy's) on the first sync.
            HashSet<String>().apply { local.keys().forEach { add(it) }; remote.keys().forEach { add(it) } }.forEach { k ->
                (NuTubeListMerge.merge(k, null, local, remote) ?: DiscoverSync.merge(k, null, local, remote))?.let { out.put(k, it) }
                if (k.replace(PROFILE_SUFFIX, "") !in ITEM_KEYS) return@forEach
                val l = local.optJSONObject(k); val r = remote.optJSONObject(k)
                if (l == null || r == null) { (l ?: r)?.let { out.put(k, it) }; return@forEach }
                runCatching { mergeItems(k, null, l, r) }.getOrNull()?.let { out.put(k, it) }
            }
            return DeviceSettingsBackup.withoutRecordingOptimization(out)
        }
        val out = JSONObject(remote.toString())
        val keys = HashSet<String>().apply {
            local.keys().forEach { add(it) }
            base.keys().forEach { add(it) }
        }
        keys.forEach { k ->
            (NuTubeListMerge.merge(k, base, local, remote) ?: DiscoverSync.merge(k, base, local, remote))?.let { out.put(k, it); return@forEach }
            if (UsenetBackup.isKey(k) || PlaybackSettingsBackup.isKey(k) || TvSharedSettingsSync.isFamily(k) || k == DeviceSettingsBackup.KEY) {
                // An older app omits settings it cannot store. Explicit empty source
                // configurations reset them; absence alone is never a credential deletion.
                if (!local.has(k)) return@forEach
                if (!remote.has(k)) { out.put(k, local.get(k)); return@forEach }
            }
            // On an upgrade both peers can have settings unknown to the common base. Prefer the
            // saved setting until this TV has observed it, just as it would on a new installation.
            if (TvSharedSettingsSync.isFamily(k) && !base.has(k) && remote.has(k)) return@forEach
            // Favorites, your own groups, copies and hidden lists: a list missing on one side is
            // never "everything was removed". Only items someone actually removed go (a profile's
            // whole list missing from one device's copy used to wipe it on every device).
            if (k.replace(PROFILE_SUFFIX, "") in ITEM_KEYS) {
                if (!local.has(k) && base.has(k)) return@forEach
                if (!remote.has(k) && local.has(k)) { out.put(k, local.get(k)); return@forEach }
            }
            val l = local.opt(k)?.toString()
            val b = base.opt(k)?.toString()
            // A legacy peer can omit the lineup even when this device made no edits.
            val reconcileLineup = k == "playlists" && local.has(k) && remote.has(k) && l != remote.opt(k)?.toString()
            if (l != b || reconcileLineup) {
                // Playlists and guides are lists: combine them source by source, setting by
                // setting. Taking this TV's whole list whenever anything in it had changed (a
                // playlist switched off, the server's time zone learned) threw away the other
                // TV's edits, like a provider's new server address, and then sent the old one back.
                // A list missing on one side counts as empty (never "remove everything").
                val listMerged = if (k in SOURCE_LISTS && (local.has(k) || remote.has(k))) {
                    runCatching {
                        mergeSources(
                            base.optJSONObject(k)?.optString("v"),
                            local.optJSONObject(k)?.optString("v") ?: "[]",
                            remote.optJSONObject(k)?.optString("v") ?: "[]",
                            removedHere
                        )
                    }.getOrNull()
                } else null
                val shell = (local.optJSONObject(k) ?: remote.optJSONObject(k))
                // Favorites, hidden channels and groups, your own groups: combined item by item, so
                // a favorite added on the phone and another added on a TV are both kept.
                val itemsMerged = if (listMerged == null) runCatching {
                    mergeItems(k, base.optJSONObject(k), local.optJSONObject(k), remote.optJSONObject(k))
                }.getOrNull() else null
                when {
                    itemsMerged != null -> out.put(k, itemsMerged)
                    listMerged != null && shell != null -> out.put(k, JSONObject(shell.toString()).put("v", listMerged))
                    local.has(k) -> out.put(k, local.get(k))
                    else -> out.remove(k)
                }
            }
        }
        return DeviceSettingsBackup.withoutRecordingOptimization(out)
    }

    /** An older client omits the setting. An explicit empty string still clears it. */
    private fun keepLegacyLineup(incoming: JSONObject, local: JSONObject): JSONObject {
        if (incoming.has("lineupM3uUrl") || !local.has("lineupM3uUrl")) return incoming
        if (local.optString("xtreamServer").isBlank() || local.optString("xtreamServer") != incoming.optString("xtreamServer") ||
            local.optString("xtreamUsername") != incoming.optString("xtreamUsername") ||
            local.optString("xtreamPassword") != incoming.optString("xtreamPassword")
        ) return incoming
        return JSONObject(incoming.toString()).put("lineupM3uUrl", local.get("lineupM3uUrl"))
    }

    /**
     * Three-way merge of two source lists (JSON arrays of objects with an "id"): sources added
     * or removed on either TV are added or removed, and within a source each setting changed on
     * this TV since the last sync is kept, everything else comes from the other TV.
     */
    private fun mergeSources(baseRaw: String?, localRaw: String, remoteRaw: String, removedHere: Set<String>): String {
        fun read(raw: String?) = readSources(raw)
        val base = read(baseRaw)
        val local = read(localRaw)
        val remote = read(remoteRaw)
        val merged = LinkedHashMap<String, JSONObject>()
        // The other TV's order, with its additions and edits.
        for ((id, r) in remote) {
            val l = local[id]
            val b = base[id]
            when {
                // Removed on this TV (by you) since the last sync: stays removed.
                l == null && id in removedHere -> continue
                // Missing here but never removed here (this TV didn't get it yet, or lost it):
                // kept. Only a removal someone actually made takes a source off the other TVs.
                l == null -> merged[id] = r
                b == null -> merged[id] = keepLegacyLineup(r, l)
                else -> {
                    val m = JSONObject(r.toString())
                    l.keys().forEach { f ->
                        if (l.opt(f)?.toString() != b.opt(f)?.toString()) m.put(f, l.get(f))
                    }
                    // A setting cleared on this TV since the last sync. Some are only saved while
                    // they're set (a playlist's switched-off guides: turning the last one back on
                    // leaves nothing saved), so the other TV's old value kept coming back.
                    b.keys().forEach { f -> if (!l.has(f) && f != "lineupM3uUrl") m.remove(f) }
                    merged[id] = keepLegacyLineup(m, l)
                }
            }
        }
        // Added on this TV since the last sync.
        for ((id, l) in local) {
            if (id !in remote && id !in base) merged[id] = l
        }
        // Moved on this TV since the last sync: that order is kept (it used to be dropped, so a
        // reorder came back undone and was never saved). Sources only the other TV has follow after.
        val baseOrder = base.keys.filter { it in local }
        val localOrder = local.keys.filter { it in base }
        val out = org.json.JSONArray()
        if (baseOrder != localOrder) {
            local.keys.forEach { id -> merged.remove(id)?.let { out.put(it) } }
            merged.values.forEach { out.put(it) }
        } else {
            merged.values.forEach { out.put(it) }
        }
        return out.toString()
    }

    /**
     * Three-way merge of one of the item lists in [ITEM_KEYS] (per profile too, "favorites_p2"):
     * items added or removed on this device since the last sync are added or removed, everything
     * else comes from the other device. Null (whole-value rules apply) for any other key, or when
     * the other device has no value for it.
     */
    private fun mergeItems(k: String, b: JSONObject?, l: JSONObject?, r: JSONObject?): JSONObject? {
        val name = k.replace(PROFILE_SUFFIX, "")
        if (name !in ITEM_KEYS || r == null) return null
        val shell = JSONObject((l ?: r).toString())
        return when (name) {
            in SET_ITEM_KEYS -> {
                fun set(e: JSONObject?) = e?.optJSONArray("v")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                shell.put("t", "s").put("v", org.json.JSONArray(mergeList(set(b), set(l), set(r))))
            }
            "favorites" -> {
                fun list(e: JSONObject?) = strings(e?.optString("v"))
                shell.put("v", org.json.JSONArray(mergeList(list(b), list(l), list(r))).toString())
            }
            "channel_copies" -> {
                fun map(e: JSONObject?): Map<String, List<String>> {
                    val raw = e?.optString("v"); if (raw.isNullOrBlank()) return emptyMap()
                    val o = JSONObject(raw)
                    return o.keys().asSequence().associateWith { g -> o.optJSONArray(g)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty() }
                }
                val bm = map(b); val lm = map(l); val rm = map(r)
                val out = JSONObject()
                mergeList(bm.keys.toList(), lm.keys.toList(), rm.keys.toList()).forEach { g ->
                    val v = mergeList(bm[g].orEmpty(), lm[g].orEmpty(), rm[g].orEmpty())
                    if (v.isNotEmpty()) out.put(g, org.json.JSONArray(v))
                }
                shell.put("v", out.toString())
            }
            "custom_groups" -> {
                fun groups(e: JSONObject?) = readSources(e?.optString("v"))
                fun keys(o: JSONObject?) = o?.optJSONArray("keys")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                val bg = groups(b); val lg = groups(l); val rg = groups(r)
                val out = org.json.JSONArray()
                mergeList(bg.keys.toList(), lg.keys.toList(), rg.keys.toList()).forEach { id ->
                    val lo = lg[id]; val bo = bg[id]; val ro = rg[id]
                    val g = JSONObject((ro ?: lo)!!.toString())
                    if (lo != null && ro != null) {
                        // A group on both sides: channels combined (with nothing synced before, both
                        // sides' channels are kept).
                        if (bo != null && lo.optString("name") != bo.optString("name")) g.put("name", lo.optString("name"))
                        g.put("keys", org.json.JSONArray(mergeList(keys(bo), keys(lo), keys(ro))))
                    }
                    out.put(g)
                }
                shell.put("v", out.toString())
            }
            // What you follow in Sports: teams, leagues, names and reminders combined one by one (SportsFollowsSync).
            SportsFollowsSync.KEY -> SportsFollowsSync.merge(b?.optString("v"), l?.optString("v"), r.optString("v"))
                ?.let { shell.put("v", it) }
            "recording_watched" -> {
                // Where you'd got to in each recording: per recording, whichever side changed it last
                // wins (each entry ends with the time it changed; see RecordingResume).
                fun map(e: JSONObject?) = runCatching { JSONObject(e?.optString("v").orEmpty().ifBlank { "{}" }) }.getOrDefault(JSONObject())
                fun stamp(v: String): Long {
                    val p = v.split(',')
                    val needed = if (p[0] == "W" || p[0] == "X") 2 else 3
                    return if (p.size >= needed) p[needed - 1].toLongOrNull() ?: 0L else 0L
                }
                val lm = map(l); val rm = map(r)
                val out = JSONObject()
                (lm.keys().asSequence() + rm.keys().asSequence()).toSet().forEach { id ->
                    val lv = lm.optString(id); val rv = rm.optString(id)
                    out.put(id, if (rv.isBlank() || (lv.isNotBlank() && stamp(lv) > stamp(rv))) lv else rv)
                }
                shell.put("v", out.toString())
            }
            else -> null
        }
    }

    private fun strings(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val a = org.json.JSONArray(raw)
        return (0 until a.length()).map { a.getString(it) }
    }

    /**
     * [remote] without what this device removed since [base], plus what it added. If this device
     * also reordered the items, its order is kept (the other device's additions go after).
     */
    internal fun mergeList(base: List<String>, local: List<String>, remote: List<String>): List<String> {
        val baseSet = base.toHashSet(); val localSet = local.toHashSet()
        val removedHere = base.filterTo(HashSet()) { it !in localSet }
        val kept = LinkedHashSet<String>()
        remote.forEach { if (it !in removedHere) kept += it }
        local.forEach { if (it !in baseSet) kept += it }
        val movedHere = base.filter { it in localSet } != local.filter { it in baseSet }
        if (!movedHere) return kept.toList()
        val out = LinkedHashSet<String>()
        local.forEach { if (it in kept) out += it }
        out += kept
        return out.toList()
    }

    private fun readSources(raw: String?): LinkedHashMap<String, JSONObject> {
        val out = LinkedHashMap<String, JSONObject>()
        if (raw.isNullOrBlank()) return out
        val arr = org.json.JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isNotBlank()) out[id] = o
        }
        return out
    }

    /**
     * Two source lists combined with nothing synced to compare against: every source in [firstRaw]
     * (its versions win), then those only in [secondRaw], except ones removed on this TV.
     */
    private fun unionSources(firstRaw: String, secondRaw: String, removedHere: Set<String>, localRaw: String?): String {
        val first = readSources(firstRaw)
        val second = readSources(secondRaw)
        val presentHere = readSources(localRaw).keys
        val result = org.json.JSONArray()
        // A missing baseline must not resurrect an explicit removal when the remote side
        // wins settings. A source already re-added locally still wins its stale tombstone.
        first.forEach { (id, source) ->
            if (id !in removedHere || id in presentHere) {
                result.put(second[id]?.let { keepLegacyLineup(source, it) } ?: source)
            }
        }
        for ((id, o) in second) {
            if (id !in first && (id !in removedHere || id in presentHere)) result.put(o)
        }
        return result.toString()
    }

    // ------------------------------------------------------------------ Google plumbing

    /** Google refused this connection's token for lack of the Drive permission: disconnect it so the user can connect again. */
    private fun dropConnectionNeedingDrivePermission() {
        store.edit()
            .remove(KEY_REFRESH)
            .remove(KEY_FILE_ID)
            .apply()
        accessToken = null
        _account.value = null
        _state.value = _state.value.copy(connected = false, busy = false, message = text(R.string.iptv_status_google_drive_not_granted))
    }

    /** Thrown when Drive says the token lacks the Drive scope; the connection was already dropped with its own message. */
    private class DrivePermissionMissing : Exception("Drive permission missing")

    /** A valid access token, refreshed when needed. Null (and disconnected) if sign-in was revoked. */
    private suspend fun token(): String? {
        val current = connection
        val refresh = store.getString(KEY_REFRESH, null) ?: return null
        accessToken?.let { if (System.currentTimeMillis() < accessTokenExpiresAt - 60_000) return it }
        val res = runCatching {
            postForm(
                "https://oauth2.googleapis.com/token",
                mapOf(
                    "client_id" to clientId,
                    "client_secret" to clientSecret,
                    "refresh_token" to refresh,
                    "grant_type" to "refresh_token"
                )
            )
        }.getOrElse { e ->
            if (current !== connection) return null
            // The reason too (timeout, blocked, no route…), so a VPN or network problem shows.
            val why = when (e) {
                is java.net.SocketTimeoutException -> text(R.string.iptv_status_timed_out)
                is java.net.UnknownHostException -> text(R.string.iptv_status_google_lookup_failed)
                is javax.net.ssl.SSLException -> text(R.string.iptv_status_secure_connection_refused)
                is java.net.ConnectException -> text(R.string.iptv_status_connection_refused)
                else -> e.javaClass.simpleName
            }
            _state.value = _state.value.copy(message = text(R.string.iptv_status_drive_unreachable, why))
            return null
        }
        if (current !== connection) return null
        if (res.optString("error") == "invalid_grant") {
            resetConnection()
            _state.value = _state.value.copy(connected = false, email = null, busy = false, message = text(R.string.iptv_status_drive_access_removed))
            return null
        }
        // A connection saved before the sign-in scope check (or one where the Drive box was left
        // unticked) has a token Google will refuse for every request. Say so once and disconnect,
        // instead of failing every sync with "HTTP 403 insufficientPermissions".
        val granted = res.optString("scope")
        if (granted.isNotBlank() && "auth/drive" !in granted) {
            dropConnectionNeedingDrivePermission()
            return null
        }
        val access = res.optString("access_token").ifBlank { return null }
        accessToken = access
        accessTokenExpiresAt = System.currentTimeMillis() + res.optLong("expires_in", 3600) * 1000
        _state.value = _state.value.copy(message = null) // An earlier "couldn't reach Google Drive" is over
        return access
    }

    private suspend fun postForm(url: String, fields: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        http.newCall(Request.Builder().url(url).post(form).build()).execute().use { r ->
            val text = r.body?.string().orEmpty()
            runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error", "http_${r.code}") }
        }
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        val current = connection
        http.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            check(current === connection) { "Drive account changed" }
            // 403 too: a cached file id from another account or an older app can no longer be
            // read. Keep it and every restore would fail the same way; drop it so the next
            // attempt searches for the file under the account that's connected now.
            if (r.code == 404 || r.code == 403) store.edit().remove(KEY_FILE_ID).apply()
            if (!r.isSuccessful) {
                // Google's own reason (API not enabled, scope missing, quota...) so a 403 can be told apart.
                val reason = runCatching {
                    val e = JSONObject(text).optJSONObject("error")
                    listOfNotNull(
                        e?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")?.takeIf { it.isNotBlank() },
                        e?.optString("status")?.takeIf { it.isNotBlank() }
                    ).distinct().joinToString("/")
                }.getOrNull().orEmpty()
                Log.w(TAG, "Drive HTTP ${r.code}: ${text.take(300)}")
                if (r.code == 403 && reason.contains("insufficientPermissions", ignoreCase = true)) {
                    dropConnectionNeedingDrivePermission()
                    throw DrivePermissionMissing()
                }
                error(if (reason.isNotBlank()) "HTTP ${r.code} $reason" else "HTTP ${r.code}")
            }
            text
        }
    }

    private val isAppDataMode: Boolean
        get() = store.getString(KEY_MODE, MODE_APPDATA) == MODE_APPDATA

    /** Localized reason, plus Google's own wording so problems can be tracked down. */
    private fun googleError(json: JSONObject): String {
        val e = json.optString("error").ifBlank { json.optString("error_code") }
        val detail = json.optString("error_description").takeIf { it.isNotBlank() }?.let { text(R.string.iptv_status_google_detail, it) }.orEmpty()
        return when (e) {
            "invalid_client" -> text(R.string.iptv_status_google_invalid_client, detail)
            "unauthorized_client" -> text(R.string.iptv_status_google_unauthorized_client, detail)
            "invalid_scope" -> text(R.string.iptv_status_google_invalid_scope, detail)
            "org_internal" -> text(R.string.iptv_status_google_org_internal, detail)
            "rate_limit_exceeded" -> text(R.string.iptv_status_google_rate_limited)
            else -> text(R.string.iptv_status_google_sign_in_failed, e, detail)
        }
    }

    private fun emailFromIdToken(idToken: String): String? = runCatching {
        val payload = idToken.split('.')[1]
        val json = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
        JSONObject(json).optString("email").ifBlank { null }
    }.onFailure { Log.w(TAG, "No email in sign-in") }.getOrNull()

    private fun sha(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val TAG = "LiveTvDriveSync"
        /** Settings that are lists of sources, merged source by source. */
        val SOURCE_LISTS = setOf("playlists", "epg_sources")
        val SET_ITEM_KEYS = setOf("hidden_channels", "hidden_groups", "vod_hidden_categories", "favorite_groups", "own_order_lists", "hidden_playlists")
        val ITEM_KEYS = SET_ITEM_KEYS + setOf("favorites", "custom_groups", "channel_copies", "recording_watched", SportsFollowsSync.KEY)
        val PROFILE_SUFFIX = Regex("""_p\d+$""")
        const val MODE_APPDATA = "appdata"
        const val MODE_FILE = "file"
        /** Tried in order until Google accepts one. */
        val SCOPE_ATTEMPTS = listOf(
            "openid email https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
            "https://www.googleapis.com/auth/drive.appdata" to MODE_APPDATA,
            "https://www.googleapis.com/auth/drive.file" to MODE_FILE
        )
        const val KEY_REFRESH = "refresh_token"
        const val KEY_EMAIL = "email"
        const val KEY_FILE_ID = "file_id"
        const val KEY_NO_EMAIL_ID = "account_id"
        const val KEY_MODE = "mode"
    }
}
