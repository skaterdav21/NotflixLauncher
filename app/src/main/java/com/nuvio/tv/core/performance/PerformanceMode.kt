package com.nuvio.tv.core.performance

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/** Up to this much RAM is a 2 GB box: Android reports a little less than is fitted, never more. */
private const val SMALL_BOX_MAX_BYTES = 2_300L * 1024 * 1024

/** Whether a box with [ramBytes] of real RAM is a small one (2 GB or less); an unknown amount is not. */
internal fun isSmallBox(ramBytes: Long): Boolean = ramBytes in 1..SMALL_BOX_MAX_BYTES

/**
 * Settings › Advanced › Performance Mode: a lighter app for weak boxes. The choice belongs to this device, so it is
 * never synced, and what it turns off is only passed over while it is on: the user's own settings stay as they were.
 *
 * Judging a box by its real RAM is after NuvioTV-Lite's DeviceMemoryTier (github.com/hackerslash/NuvioTV-Lite), and
 * stepping down when frames keep coming late after Nuvio Arc's quality governor and Nuvio Legacy's effects ladder.
 */
object PerformanceMode {
    enum class Setting { AUTOMATIC, ON, OFF }

    private const val PREFS = "performance_mode"
    private const val KEY_SETTING = "setting"
    private const val KEY_STRUGGLED_VERSION = "struggled_version"

    private var preferences: SharedPreferences? = null
    private val slowFrames = SlowFrameWatch()

    /** This version of the app has been seen struggling on this box. A new version gets a fresh chance. */
    @Volatile private var struggled = false

    /** 2 GB of RAM or less, whatever the heap Android allows the app. */
    @Volatile var smallBox = false
        private set

    private val _setting = MutableStateFlow(Setting.AUTOMATIC)
    val setting: StateFlow<Setting> = _setting.asStateFlow()

    private val _active = MutableStateFlow(false)
    /** Performance Mode is on, chosen or automatically. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    /** Called once as the app starts, before anything reads [active]. */
    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        preferences = prefs
        smallBox = isSmallBox(NuvioExoPlayerPerformanceHelper.getDevicePhysicalRamBytes(context))
        struggled = prefs.getInt(KEY_STRUGGLED_VERSION, 0) == BuildConfig.VERSION_CODE
        _setting.value = Setting.entries.firstOrNull { it.name == prefs.getString(KEY_SETTING, null) } ?: Setting.AUTOMATIC
        refresh()
    }

    fun set(setting: Setting) {
        preferences?.edit()?.putString(KEY_SETTING, setting.name)?.apply()
        _setting.value = setting
        refresh()
    }

    /** One frame drawn on Home. When too many keep coming late, Automatic turns the mode on. */
    fun onHomeFrame(late: Boolean) {
        if (_active.value || _setting.value != Setting.AUTOMATIC || !slowFrames.struggling(late)) return
        struggled = true
        preferences?.edit()?.putInt(KEY_STRUGGLED_VERSION, BuildConfig.VERSION_CODE)?.apply()
        refresh()
    }

    private fun refresh() {
        _active.value = decide(_setting.value, smallBox, struggled)
    }

    internal fun decide(setting: Setting, smallBox: Boolean, struggled: Boolean): Boolean = when (setting) {
        Setting.ON -> true
        Setting.OFF -> false
        Setting.AUTOMATIC -> smallBox || struggled
    }

    /** The size to load a wide backdrop at: [px] as it is, or cut in step with a 960 px wide screen when the mode is on. */
    fun backdropPx(px: Int, screenWidthPx: Int, lighter: Boolean = active.value): Int =
        if (lighter && screenWidthPx > LIGHT_BACKDROP_WIDTH) (px.toLong() * LIGHT_BACKDROP_WIDTH / screenWidthPx).toInt().coerceAtLeast(1)
        else px

    private const val LIGHT_BACKDROP_WIDTH = 960
}

/** An effect's own switch, reading as off while Performance Mode is on. */
fun Flow<Boolean>.unlessPerformanceMode(): Flow<Boolean> =
    combine(this, PerformanceMode.active) { enabled, performance -> enabled && !performance }

/** Tells a box that can't keep up from a passing stutter: a quarter of the frames late, four windows in a row. */
internal class SlowFrameWatch {
    private var frames = 0
    private var late = 0
    private var slowWindows = 0

    @Synchronized
    fun struggling(frameLate: Boolean): Boolean {
        frames++
        if (frameLate) late++
        if (frames < WINDOW) return false
        slowWindows = if (late * 4 >= WINDOW) slowWindows + 1 else 0
        frames = 0
        late = 0
        return slowWindows >= SLOW_WINDOWS
    }

    companion object {
        const val WINDOW = 240 // four seconds of movement
        const val SLOW_WINDOWS = 4
    }
}
