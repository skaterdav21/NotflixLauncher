@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.text.Cue

internal class SubtitleCuePresenter(private val style: () -> SubtitleStyleState) {
    var text by mutableStateOf("")
        private set
    private var cues = emptyList<Cue>()
    private var canStyle = true

    fun present(cues: List<Cue>, canStyle: Boolean = this.canStyle): List<Cue> {
        this.cues = cues
        this.canStyle = canStyle
        return refresh()
    }

    fun refresh(): List<Cue> {
        val cleanedCues = cues.mapNotNull { cue ->
            val raw = cue.text?.toString() ?: return@mapNotNull cue
            if ('{' !in raw) return@mapNotNull cue
            val cleaned = SubtitleBraceCommentSanitizer.strip(raw) ?: return@mapNotNull null
            if (cleaned == raw) cue else cue.buildUpon().setText(cleaned).build()
        }
        if (!canStyle || !style().usesStyledOverlay) {
            text = ""
            return cleanedCues
        }
        text = cleanedCues.mapNotNull { it.text?.toString() }.joinToString("\n")
        return cleanedCues.filter { it.text == null }
    }
}
