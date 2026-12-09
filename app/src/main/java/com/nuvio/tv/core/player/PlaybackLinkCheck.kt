package com.nuvio.tv.core.player

import com.nuvio.tv.data.local.BadStreamLinks

/**
 * Marks the link being played as not working when its length says it's a placeholder: a clip of a
 * couple of minutes (or under a quarter of the title's runtime) where the film should be playing.
 * Checked once per playback, on the first length the player reports.
 */
object PlaybackLinkCheck {
    /** Titles shorter than this are never judged by their runtime (a short film is still a film). */
    private const val MIN_RUNTIME_MINUTES = 20
    private const val SHORT_FRACTION = 0.25
    /** A link that plays for less than this is a placeholder, whatever the title's runtime is (the "not cached" clips run about two minutes). */
    private const val PLACEHOLDER_LINK_MS = 3 * 60_000L

    @Volatile private var armedKeys: List<String> = emptyList()
    @Volatile private var lastKeys: List<String> = emptyList()
    @Volatile private var runtimeMinutes: Int? = null

    /** A link is about to play: remember it and the title's runtime (null when unknown). */
    fun arm(key: String, runtimeMinutes: Int?) = armKeys(listOf(key), runtimeMinutes)

    /** Every identity of the link that is about to play, the first one being the list's own key. */
    fun armKeys(keys: List<String>, runtimeMinutes: Int?) {
        this.runtimeMinutes = runtimeMinutes
        armedKeys = keys
        lastKeys = keys
        android.util.Log.i("BadStreamLinks", "armed keys=${keys.size} first=${keys.firstOrNull()?.take(12)}") // Launcher: no stack trace per playback
    }

    /** The key of the link most recently started from the list or the sources panel, or null before any. */
    fun lastArmedKey(): String? = lastKeys.firstOrNull()

    /** Every identity of the link most recently started, for marking it by hand. */
    fun lastArmedKeys(): List<String> = lastKeys

    /**
     * The player reports a length. Called on every poll; only the first positive length counts.
     * Returns true when the link was judged a placeholder and marked, so the player can offer the next source.
     */
    fun onDuration(durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val keys = armedKeys.takeIf { it.isNotEmpty() } ?: return false
        armedKeys = emptyList()
        val runtime = runtimeMinutes
        val placeholder = durationMs < PLACEHOLDER_LINK_MS ||
            (runtime != null && runtime >= MIN_RUNTIME_MINUTES &&
                durationMs < runtime * 60_000L * SHORT_FRACTION)
        android.util.Log.i("BadStreamLinks", "first length=${durationMs}ms runtime=${runtime}m placeholder=$placeholder")
        if (placeholder) BadStreamLinks.markKeys(keys)
        return placeholder
    }
}
