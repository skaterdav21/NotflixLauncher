package com.nuvio.tv.core.server

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Base64
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * Settings edited from a phone over the TV's ADB (Nuvio Remote's Settings screen). Only `adb shell` (or root) may
 * call it, so no other app on the TV can. It reads and writes through Setup Sync's own export and import, the path
 * that already copies settings between TVs:
 *
 *     content call --uri content://<package>.phonesettings --method export
 *     content call --uri content://<package>.phonesettings --method apply --arg <base64 JSON {key: value}>
 *
 * Only plain choices travel ([PhoneSettings.visible]); logins, keys, addresses and lists are never exported or written.
 */
class PhoneSettingsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val uid = Binder.getCallingUid()
        if (uid != SHELL_UID && uid != ROOT_UID) throw SecurityException("Only adb shell can use this")
        val app = context?.applicationContext ?: return null
        val prefs = EntryPointAccessors.fromApplication(app, LiveTvStartupEntryPoint::class.java).liveTvPreferences()
        return runBlocking {
            withTimeout(30_000) {
                withContext(Dispatchers.IO) {
                    when (method) {
                        "export" -> Bundle().apply { putString("b64", encode(PhoneSettings.visible(prefs.exportForSync()).toString())) }
                        "apply" -> {
                            val patch = JSONObject(String(Base64.decode(arg.orEmpty(), Base64.NO_WRAP), Charsets.UTF_8))
                            val full = prefs.exportForSync()
                            val changed = PhoneSettings.merge(full, patch)
                            if (changed > 0) prefs.importFromSync(full)
                            Bundle().apply { putString("changed", changed.toString()) }
                        }
                        else -> null
                    }
                }
            }
        }
    }

    private fun encode(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        const val SHELL_UID = 2000
        const val ROOT_UID = 0
    }
}

/** Which Setup Sync entries a phone may see and change: plain on/off, number and short-text choices. */
internal object PhoneSettings {
    /** Any key with one of these as a whole word (split on _ . / -) carries a login, a link or a list: never shown. */
    private val secretWords = setOf(
        "pass", "password", "passwd", "pin", "token", "tokens", "secret", "key", "keys", "apikey", "login", "logins", "user",
        "username", "auth", "cookie", "cookies", "session", "credentials", "url", "urls", "link", "host", "server", "address",
        "vpn", "usenet", "playlist", "playlists", "epg", "epgs", "account", "email", "code", "uuid", "path", "uri", "folder",
        "sharing", "proxy", "lat", "lon", "latitude", "longitude",
    )
    private fun secret(key: String) = key.lowercase().split('_', '.', '/', '-').any { it in secretWords }
    private val types = setOf("b", "i", "l", "str")

    fun allowed(key: String, entry: JSONObject?): Boolean {
        if (entry == null || entry.optString("t") !in types || secret(key)) return false
        val v = entry.opt("v")
        return when (entry.optString("t")) {
            "b" -> v is Boolean
            "i", "l" -> v is Number
            else -> v is String && v.length <= 80 && !v.trimStart().startsWith("{") && !v.trimStart().startsWith("[") && !v.contains("://")
        }
    }

    /** `{key: {t, v}}` for the allowed entries only. */
    fun visible(full: JSONObject): JSONObject = JSONObject().apply {
        full.keys().forEach { k -> val e = full.optJSONObject(k); if (allowed(k, e)) put(k, e) }
    }

    /** Writes [patch]'s values (`{key: value}`) into [full] where the key is allowed and the type matches. Returns how many changed. */
    fun merge(full: JSONObject, patch: JSONObject): Int {
        var n = 0
        patch.keys().forEach { k ->
            val e = full.optJSONObject(k) ?: return@forEach
            if (!allowed(k, e)) return@forEach
            val v = patch.opt(k)
            val ok = when (e.optString("t")) {
                "b" -> v is Boolean
                "i" -> v is Number && v.toLong() in Int.MIN_VALUE..Int.MAX_VALUE
                "l" -> v is Number
                else -> v is String && v.length <= 80
            }
            if (!ok) return@forEach
            val typed: Any = when (e.optString("t")) { "i" -> (v as Number).toInt(); "l" -> (v as Number).toLong(); else -> v!! }
            if (e.opt("v") != typed) { e.put("v", typed); n++ }
        }
        return n
    }
}
