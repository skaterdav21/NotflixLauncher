package com.nuvio.tv.core.player

import android.content.Context
import android.content.SharedPreferences

/**
 * How fast this TV actually received data from each source (addon), learned while playing.
 * Sources repeat from title to title, so the average per source is what Play best uses to avoid
 * links whose bitrate this connection can't keep up with. Kept on the device.
 */
object StreamThroughputStore {
    private const val PREFS = "stream_throughput"
    private const val SMOOTHING = 0.3
    private const val KEY_BASELINE = "baseline_mbps"
    private const val KEY_BASELINE_AT = "baseline_at"
    private const val KEY_PROMPT_DISMISSED = "speed_prompt_dismissed"
    /** A speed test is a snapshot; after this long the baseline is retested instead of trusted. */
    private const val BASELINE_TTL_MS = 30L * 24 * 60 * 60 * 1000
    @Volatile private var prefs: SharedPreferences? = null

    /** Call once at app start. */
    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** Average Mbps this source has delivered on this TV, or null when it hasn't been measured yet. */
    fun mbpsFor(addonName: String?): Double? {
        val name = addonName?.takeIf { it.isNotBlank() } ?: return null
        val p = prefs ?: return null
        val key = "mbps:$name"
        return if (p.contains(key)) p.getFloat(key, 0f).toDouble() else null
    }

    /** The line speed from the last speed test, while it is recent enough to trust; null otherwise. */
    fun baselineMbps(): Double? {
        val p = prefs ?: return null
        if (!p.contains(KEY_BASELINE) || !p.contains(KEY_BASELINE_AT)) return null
        val at = p.getLong(KEY_BASELINE_AT, 0L)
        if (System.currentTimeMillis() - at > BASELINE_TTL_MS) return null
        return p.getFloat(KEY_BASELINE, 0f).toDouble().takeIf { it > 0.0 }
    }

    /** Ask once before the first Play best: only when there is no baseline and the user hasn't said "Not now". */
    fun shouldAskSpeedTest(): Boolean {
        val p = prefs ?: return false
        return baselineMbps() == null && !p.getBoolean(KEY_PROMPT_DISMISSED, false)
    }

    /** "Not now" on the first-run card: never ask again (Settings still runs the test). */
    fun dismissSpeedTestPrompt() {
        prefs?.edit()?.putBoolean(KEY_PROMPT_DISMISSED, true)?.apply()
    }

    /** Stores a speed test result as the baseline for sources that haven't been played yet. */
    fun saveBaseline(mbps: Double) {
        if (mbps <= 0.0 || mbps.isNaN() || mbps.isInfinite()) return
        val p = prefs ?: return
        p.edit()
            .putFloat(KEY_BASELINE, mbps.toFloat())
            .putLong(KEY_BASELINE_AT, System.currentTimeMillis())
            .apply()
    }

    /** Folds one sample (Mbps) into the source's running average. */
    fun record(addonName: String?, mbps: Double) {
        val name = addonName?.takeIf { it.isNotBlank() } ?: return
        if (mbps <= 0.0 || mbps.isNaN() || mbps.isInfinite()) return
        val p = prefs ?: return
        val key = "mbps:$name"
        val old = if (p.contains(key)) p.getFloat(key, 0f).toDouble() else null
        val next = if (old == null) mbps else old * (1 - SMOOTHING) + mbps * SMOOTHING
        p.edit().putFloat(key, next.toFloat()).apply()
    }
}
