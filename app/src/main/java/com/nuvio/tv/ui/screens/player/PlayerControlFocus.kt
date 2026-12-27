package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent

/** Main-thread, one-shot input between the remote event and Compose attaching its target. */
internal class PlayerControlFocus {
    var awaitingFocus = true
    var moves = 0
    var keepToggle = false
    private var right: Boolean? = null

    private var arrow: Int? = null

    // A held Back belongs to the menu that received its down, even if the
    // collapsing row changes composition before key-up.
    private var menuBack: Int? = null

    // OK that resumed or paused the video with the controls hidden. The controls come up under it and Play takes
    // focus, so the rest of that press (repeats and release) must not reach Play and undo it.
    private var confirm: Int? = null

    fun beginConfirm(key: Int) {
        confirm = key
    }

    /** True while [event] still belongs to the press given to [beginConfirm]. */
    fun ownsConfirm(event: KeyEvent): Boolean {
        if (confirm != event.keyCode) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            confirm = null // A new press: the release of the last one never came.
            return false
        }
        if (event.action == KeyEvent.ACTION_UP) confirm = null
        return true
    }

    fun beginMenuBack(key: Int) {
        menuBack = key
    }

    fun finishMenuBack(key: Int): Boolean {
        if (menuBack != key) return false
        menuBack = null
        return true
    }

    fun releaseArrow(key: Int): Boolean {
        if (key != arrow) return false
        arrow = null
        return true
    }

    fun queue(towardsRight: Boolean, key: Int = 0) {
        arrow = key
        if (right == null) right = towardsRight
    }

    fun takeDirection(): Boolean? = right.also { right = null }
    fun consumeToggle(): Boolean = keepToggle.also { keepToggle = false }

    /** Leave subsequent keys to normal dispatch even if no button could attach. */
    fun stopWaiting() {
        awaitingFocus = false
        right = null
        // A consumed down still owns its key-up.
    }

    fun reset(preserveMenuBack: Boolean = false) {
        awaitingFocus = true
        if (!preserveMenuBack) menuBack = null
        arrow = null
        right = null
        keepToggle = false
    }
}

internal fun PlayerUiState.controlsVisible(postPlayVisible: Boolean): Boolean =
    showControls && error == null &&
        !showLoadingOverlay && !showPauseOverlay &&
        !showStreamInfoOverlay &&
        !showSubtitleStylePanel &&
        !showSubtitleDelayOverlay &&
        !showEpisodesPanel &&
        !showSourcesPanel && !showChaptersPanel &&
        !showPartyPanel &&
        !showAudioOverlay &&
        !showSubtitleOverlay && !showYouTubePanel &&
        !(showSpeedDialog || showDiscTitlesDialog) && !showZoomDialog &&
        !postPlayVisible &&
        postPlayMode !is PostPlayMode.StillWatching
