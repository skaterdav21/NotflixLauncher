package com.nuvio.tv.ui.screens.player

// Notflix Launcher: the player row's button set, kept for the Notflix player controls after the
// launcher dropped its own button settings. Every button is shown.

enum class PlayerControlButton {
    NEXT_EPISODE,
    REPEAT,
    SUBTITLES,
    SPEED,
    QUALITY,
    AUDIO,
    CHAPTERS,
    SOURCES,
    EPISODES,
    PARTY,
    DOWNLOAD,
    STREAM_INFO,
    MORE;

    companion object {
        /** Everything is shown by default except the stream-info shortcut. */
        val defaultHidden: Set<PlayerControlButton> = setOf(STREAM_INFO)

        /**
         * Buttons the viewer can move. Play/Pause stays first, Subtitles and Audio are pinned to the
         * right end of the row, and the More menu and Info stay where they are.
         */
        val reorderable: List<PlayerControlButton> = listOf(
            DOWNLOAD,
            REPEAT,
            NEXT_EPISODE,
            SPEED,
            QUALITY,
            CHAPTERS,
            SOURCES,
            EPISODES,
            PARTY
        )

        /** The order the control row has always used. */
        val defaultOrder: List<PlayerControlButton> = reorderable

        /**
         * Keeps the saved order for buttons that are still known, drops unknown ones and
         * appends any missing button in its default position, so new buttons still show up.
         */
        fun normalizeOrder(saved: List<PlayerControlButton>): List<PlayerControlButton> {
            val kept = saved.filter { it in reorderable }.distinct()
            return kept + reorderable.filter { it !in kept }
        }
    }
}

internal val PlayerUiState.hiddenPlayerControls: Set<PlayerControlButton> get() = emptySet()
