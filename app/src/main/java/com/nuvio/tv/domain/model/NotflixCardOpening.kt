package com.nuvio.tv.domain.model

/** M56: how long a focused title waits before its card expands; a local per-profile choice. */
enum class NotflixCardOpening(val delayMs: Int) {
    INSTANT(150),
    NORMAL(800), // Notflix Launcher: was 1200; cards open closer to Netflix's pace
    SLOW(2000);

    val next: NotflixCardOpening get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val DEFAULT = NORMAL

        /** Unknown or corrupt stored values fall back to the default (a stored 1200 from older builds reads as NORMAL). */
        fun decode(value: Any?): NotflixCardOpening =
            entries.firstOrNull { it.delayMs == (value as? Number)?.toInt() } ?: DEFAULT
    }
}
