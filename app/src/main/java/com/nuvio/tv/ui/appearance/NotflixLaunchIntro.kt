package com.nuvio.tv.ui.appearance

import android.content.Context
import android.util.Log

/**
 * Whether the Notflix intro plays the moment the app opens, before the profile picker. The switches belong to a
 * profile, which isn't known yet at that point, so the last profile's choice is kept here for the next start.
 */
internal object NotflixLaunchIntro {
    data class Choice(val enabled: Boolean = true, val sound: Boolean = true)

    private const val PREFS = "notflix_launch_intro"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SOUND = "sound"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(context: Context): Choice = prefs(context).let { Choice(it.getBoolean(KEY_ENABLED, true), it.getBoolean(KEY_SOUND, true)) }

    fun remember(context: Context, choice: Choice) {
        if (read(context) == choice) return
        prefs(context).edit().putBoolean(KEY_ENABLED, choice.enabled).putBoolean(KEY_SOUND, choice.sound).apply()
    }

    /**
     * Whether this process was started by simply opening the app. The first screen decides: Android may rebuild it
     * before it has shown anything (a changed screen or language at start-up), and that rebuilt one looks restored.
     */
    @Volatile private var plainOpen: Boolean? = null

    fun opened(plain: Boolean) { if (plainOpen == null) plainOpen = plain }

    /** Starts the intro over the first screen, or uses up its one chance when this start shouldn't have one. */
    fun start(context: Context, owner: Any, coordinator: NotflixIntroCoordinator = NotflixIntroProcess.coordinator) {
        val choice = read(context)
        val busy = introSystemMediaBusy(context)
        Log.d("NotflixIntro", "launch plain_open=$plainOpen enabled=${choice.enabled} media_busy=$busy")
        // Music from another app plays on: the intro is silent then.
        coordinator.launch(owner, allowed = plainOpen == true && choice.enabled, sound = choice.sound && !busy)
    }
}
