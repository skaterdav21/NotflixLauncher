package com.nuvio.tv.domain.model

/** How long a title stays focused before its card opens on Notflix Home. Stored as its wait in ms. */
enum class NotflixCardOpening(val delayMs: Int) {
    INSTANT(150),
    NORMAL(800), // Notflix Launcher: was 1200; cards open closer to Netflix's pace
    SLOW(2000),
    // Notflix Launcher: longer waits. Seven seconds is the default, so browsing a row is calm
    // and a card only opens once you have really settled on it.
    SEC_3(3000),
    SEC_7(7000),
    SEC_8(8000);

    val next: NotflixCardOpening get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val DEFAULT = SEC_7

        /** Unknown or corrupt stored values fall back to the default. */
        fun decode(value: Any?): NotflixCardOpening =
            // 5000 was the default before 7 s replaced it.
            entries.firstOrNull { it.delayMs == (value as? Number)?.toInt() } ?: DEFAULT
    }
}
