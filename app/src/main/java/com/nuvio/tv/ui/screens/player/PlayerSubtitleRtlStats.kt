package com.nuvio.tv.ui.screens.player

/** Script-statistics helpers for [PlayerSubtitleRtlFix] (year and Hebrew final-letter heuristics). */
internal object PlayerSubtitleRtlStats {

    private fun isAsciiDigit(c: Char): Boolean = c in '0'..'9'

    private fun previousCodePoint(text: CharSequence, beforeIndex: Int): Int {
        if (beforeIndex <= 0) return -1
        return Character.codePointBefore(text, beforeIndex)
    }

    fun asciiYearStats(line: CharSequence): Pair<Int, Int> {
        var reversed = 0
        var normal = 0
        var i = 0
        while (i < line.length) {
            if (!isAsciiDigit(line[i])) {
                i++
                continue
            }
            val start = i
            while (i < line.length && isAsciiDigit(line[i])) i++
            if (i - start == 4) {
                val s = line.subSequence(start, i).toString()
                if (isCommonYear(s)) normal++ else if (isCommonYear(s.reversed())) reversed++
            }
        }
        return reversed to normal
    }

    fun isCommonYear(s: String): Boolean {
        if (s.length != 4) return false
        val n = s.toIntOrNull() ?: return false
        return n in 1800..2099
    }

    fun hebrewFinalLetterStats(line: CharSequence): Pair<Int, Int> {
        var atStart = 0
        var atEnd = 0
        var i = 0
        while (i < line.length) {
            val cp = Character.codePointAt(line, i)
            if (isHebrewFinalLetter(cp)) {
                val before = previousCodePoint(line, i)
                val afterIndex = i + Character.charCount(cp)
                val after = if (afterIndex < line.length) Character.codePointAt(line, afterIndex) else -1
                val beforeHebrew = before != -1 && isHebrewLetter(before)
                val afterHebrew = after != -1 && isHebrewLetter(after)
                if (!beforeHebrew && afterHebrew) atStart++
                if (beforeHebrew && !afterHebrew) atEnd++
            }
            i += Character.charCount(cp)
        }
        return atStart to atEnd
    }

    fun isHebrewFinalLetter(cp: Int): Boolean =
        cp == 0x05DA || cp == 0x05DD || cp == 0x05DF || cp == 0x05E3 || cp == 0x05E5

    fun isHebrewLetter(cp: Int): Boolean =
        cp in 0x05D0..0x05EA || cp in 0x05F0..0x05F2
}
