package com.nuvio.tv.core.media

/**
 * Remembers the background audio (Spotify, Nuvio's own Music or radio) that a video interrupted, so it can be played
 * again once the video is over. It only decides: [NowPlaying] tells it what is going on, shows [earlier] on its card
 * and starts it again.
 *
 * Audio is named by [NowPlaying]'s keys (source and package).
 */
internal class EarlierMedia(
    /** Whether this audio can be started again (a nuTube video carried on as audio opens as a video instead). */
    private val canReturn: (String) -> Boolean,
    private val clock: () -> Long
) {
    /** What is going on right now. */
    data class Scene(
        /** Everything playing, Nuvio's own Music and radio included, its video players not. */
        val playing: Set<String>,
        /** Nuvio is on screen. */
        val nuvioShown: Boolean,
        /** On a page where Nuvio plays video: its player or Live TV. */
        val watching: Boolean,
        /** On a title's pages on the way to its player, where a trailer with sound can already stop the audio. */
        val choosing: Boolean = false
    )

    enum class Pending(val waitMs: Long) {
        NONE(0L),
        /** The video is over. Waits a moment, in case another one follows. */
        RESUME(1_500L),
        /** Something else plays on Home. A video app takes a moment to stop after leaving it; after this it's new audio. */
        REPLACE(5_000L)
    }

    /** The audio a video interrupted, or null. */
    var earlier: String? = null
        private set

    /** When the video interrupted [earlier]. */
    var interruptedAt: Long = 0L
        private set

    /** The last audio heard in the background; the same as [earlier] during a video. */
    var background: String? = null
        private set

    /** What [settle] will do if nothing changes for [Pending.waitMs]. */
    var pending: Pending = Pending.NONE
        private set

    /** [earlier] was playing when the video started, so it may start by itself afterwards. */
    private var resume = false
    private var stoppedAt: Long? = null
    private var stoppedWhileChoosing = false
    private var stopIsByHand = false
    private var scene = Scene(emptySet(), nuvioShown = true, watching = false)

    fun update(now: Scene) {
        val before = scene
        scene = now
        val onHome = now.nuvioShown && !now.watching
        if (earlier == null && onHome) {
            now.playing.firstOrNull()?.let { if (background !in now.playing) background = it.takeIf(canReturn) }
        }
        val heard = background
        if (heard != null && heard in before.playing && heard !in now.playing) {
            stoppedAt = clock().takeUnless { stopIsByHand }
            stoppedWhileChoosing = now.choosing && !stopIsByHand
            stopIsByHand = false
        }
        if (onHome && !now.choosing) stoppedWhileChoosing = false

        val video = now.watching || (!now.nuvioShown && now.playing.any { it != heard })
        if (video && earlier == null && heard != null) {
            earlier = heard
            interruptedAt = clock()
            val window = if (now.watching) OWN_VIDEO_MS else OTHER_APP_VIDEO_MS
            resume = heard in now.playing || stoppedWhileChoosing || stoppedAt?.let { clock() - it <= window } == true
        }
        // It plays again and no video does: nothing left to remember.
        if (!video && earlier != null && earlier in now.playing) clearEarlier()

        pending = when {
            earlier == null || !onHome -> Pending.NONE
            now.playing.isNotEmpty() -> Pending.REPLACE
            resume -> Pending.RESUME
            else -> Pending.NONE
        }
    }

    /** [pending] held for its time. Returns the audio to start again, if any. */
    fun settle(): String? {
        val due = pending
        pending = Pending.NONE
        return when (due) {
            Pending.NONE -> null
            Pending.RESUME -> earlier.also { resume = false }
            Pending.REPLACE -> {
                clearEarlier()
                background = scene.playing.firstOrNull(canReturn)
                null
            }
        }
    }

    /** The audio playing now is about to be paused on purpose, so a video right after doesn't count as the reason. */
    fun pausedByHand() {
        if (background in scene.playing) stopIsByHand = true
    }

    /** [earlier] must not start by itself any more. It is still remembered. */
    fun dropResume() {
        resume = false
        stoppedAt = null
        stoppedWhileChoosing = false
        if (pending == Pending.RESUME) pending = Pending.NONE
    }

    fun forget() {
        clearEarlier()
        background = null
    }

    private fun clearEarlier() {
        earlier = null
        dropResume()
        pending = Pending.NONE
    }

    private companion object {
        /** How long before a video the audio may have stopped and still have been stopped by it. */
        const val OWN_VIDEO_MS = 2_000L
        /** Longer for another app: its video can take a while to load after it has silenced the audio. */
        const val OTHER_APP_VIDEO_MS = 10_000L
    }
}
