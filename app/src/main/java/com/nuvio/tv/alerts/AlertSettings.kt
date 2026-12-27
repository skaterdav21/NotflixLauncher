package com.nuvio.tv.alerts

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** What a phone or tablet can be told about. [key] names the saved choice and Android's notification channel. */
enum class AlertKind(
    val key: String,
    @StringRes val title: Int,
    @StringRes val detail: Int,
    /** On once notifications are on, until it's switched off. */
    val usual: Boolean,
    /** Worth interrupting for: it is about something happening now. */
    val urgent: Boolean,
    /** Nuvio shows it itself while it is open. */
    val shownInApp: Boolean
) {
    EPISODES("episodes", R.string.iptv_rec_new_episodes, R.string.alerts_episodes_sub, usual = true, urgent = false, shownInApp = false),
    VIDEOS("videos", R.string.alerts_videos, R.string.alerts_videos_sub, usual = true, urgent = false, shownInApp = false),
    REMINDERS("reminders", R.string.iptv_settings_reminders, R.string.alerts_reminders_sub, usual = true, urgent = true, shownInApp = true),
    SCORES("scores", R.string.sportsui_score_alerts, R.string.alerts_scores_sub, usual = false, urgent = true, shownInApp = true),
    RECORDINGS("recordings", R.string.alerts_recordings, R.string.alerts_recordings_sub, usual = true, urgent = false, shownInApp = true)
}

/** Settings › Notifications: this phone's own choices, never synced to another device. */
data class AlertSettings(
    val on: Boolean = false,
    /** When it was switched on: nothing older than that is news. */
    val since: Long = 0L,
    val kinds: Set<AlertKind> = AlertKind.entries.filterTo(HashSet()) { it.usual },
    val quiet: Boolean = false,
    /** The hours (0 to 23) quiet starts and ends. */
    val quietFrom: Int = 22,
    val quietTo: Int = 7,
    /** nuTube channels to hear about, id to name; empty: every channel subscribed to. */
    val channels: Map<String, String> = emptyMap()
) {
    fun wants(kind: AlertKind): Boolean = on && kind in kinds

    fun isQuiet(hour: Int): Boolean = quiet && when {
        quietFrom == quietTo -> false
        quietFrom < quietTo -> hour in quietFrom until quietTo
        else -> hour >= quietFrom || hour < quietTo
    }

    /** Whether a video by this channel is wanted. YouTube's lists don't always give the channel's id. */
    fun wantsChannel(id: String?, name: String?): Boolean =
        channels.isEmpty() || id in channels || (name != null && channels.values.any { it.equals(name, ignoreCase = true) })

    fun toJson(): String = JSONObject()
        .put("on", on).put("since", since)
        .put("kinds", JSONObject().apply { AlertKind.entries.forEach { put(it.key, it in kinds) } })
        .put("quiet", quiet).put("from", quietFrom).put("to", quietTo)
        .put("channels", JSONObject().apply { channels.forEach { (id, name) -> put(id, name) } })
        .toString()

    companion object {
        fun fromJson(raw: String?): AlertSettings = runCatching {
            val o = JSONObject(raw.orEmpty().ifBlank { "{}" })
            val usual = AlertSettings()
            val kinds = o.optJSONObject("kinds")
            val channels = o.optJSONObject("channels")
            AlertSettings(
                on = o.optBoolean("on"),
                since = o.optLong("since"),
                kinds = AlertKind.entries.filterTo(HashSet()) { kinds?.optBoolean(it.key, it.usual) ?: it.usual },
                quiet = o.optBoolean("quiet"),
                quietFrom = o.optInt("from", usual.quietFrom).coerceIn(0, 23),
                quietTo = o.optInt("to", usual.quietTo).coerceIn(0, 23),
                channels = channels?.keys()?.asSequence()?.associateWith { channels.optString(it) }.orEmpty()
            )
        }.getOrDefault(AlertSettings())
    }
}

/** Where [AlertSettings] are kept. */
object AlertStore {
    private const val FILE = "phone_alerts"
    private const val SETTINGS = "settings"
    private val flow = MutableStateFlow<AlertSettings?>(null)

    internal fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun now(context: Context): AlertSettings = flow.value ?: synchronized(this) {
        flow.value ?: AlertSettings.fromJson(prefs(context).getString(SETTINGS, null)).also { flow.value = it }
    }

    fun settings(context: Context): StateFlow<AlertSettings?> {
        now(context)
        return flow.asStateFlow()
    }

    fun update(context: Context, change: (AlertSettings) -> AlertSettings): AlertSettings = synchronized(this) {
        change(now(context)).also {
            prefs(context).edit().putString(SETTINGS, it.toJson()).apply()
            flow.value = it
        }
    }
}
