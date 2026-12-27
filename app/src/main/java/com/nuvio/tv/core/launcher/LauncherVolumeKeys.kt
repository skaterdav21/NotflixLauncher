package com.nuvio.tv.core.launcher

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Holding a volume button changes the volume smoothly while the Home button override runs.
 *
 * To catch Home, the accessibility service has Android route every remote button through it (Android can't filter
 * one key), and keys re-delivered that way lose their "held down" repeats: volume moved one step per press. So the
 * service takes the volume keys and changes the volume itself, repeating while the button is held, through the same
 * system call the volume keys use. Off unless turned on in Settings → Launcher → Advanced Launcher Options: that call changes
 * the box's own volume and shows Android's volume bar, so with a soundbar or receiver on HDMI-CEC both moved.
 */
object LauncherVolumeKeys {
    private const val PREFS = "launcher_volume_keys"
    private const val KEY_ENABLED = "smooth_volume"
    private const val FIRST_REPEAT_MS = 400L
    private const val REPEAT_MS = 90L
    /** A lost key release must not leave the volume running. */
    private const val MAX_REPEATS = 60

    private val handler = Handler(Looper.getMainLooper())
    private var heldKey = 0
    private var repeats = 0
    private var repeat: Runnable? = null

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** True when the key was a volume key and has been handled here (the service then consumes it). */
    fun handle(context: Context, event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
            KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            KeyEvent.KEYCODE_VOLUME_MUTE -> AudioManager.ADJUST_TOGGLE_MUTE
            else -> return false
        }
        if (!isEnabled(context)) return false
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        fun adjust() = audio.adjustSuggestedStreamVolume(direction, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // Repeats are made here; any that still arrive are ignored so a step isn't doubled.
                if (event.repeatCount > 0 && heldKey == event.keyCode) return true
                stop()
                adjust()
                if (direction == AudioManager.ADJUST_TOGGLE_MUTE) return true
                heldKey = event.keyCode
                val next = object : Runnable {
                    override fun run() {
                        if (heldKey != event.keyCode || ++repeats > MAX_REPEATS) return stop()
                        adjust()
                        handler.postDelayed(this, REPEAT_MS)
                    }
                }
                repeat = next
                handler.postDelayed(next, FIRST_REPEAT_MS)
            }
            KeyEvent.ACTION_UP -> if (heldKey == event.keyCode) stop()
        }
        return true
    }

    private fun stop() {
        repeat?.let { handler.removeCallbacks(it) }
        repeat = null
        heldKey = 0
        repeats = 0
    }
}
