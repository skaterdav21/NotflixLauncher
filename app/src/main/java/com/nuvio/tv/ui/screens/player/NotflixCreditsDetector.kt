package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.SkipInterval

/**
 * Multi-layer credits detection for the Next Episode card when IntroDB / AniSkip
 * do not provide an outro segment:
 *  1. Container chapters (named credits OR generic trailing chapter in [PlayerChapters]).
 *  2. End of real spoken dialogue in loaded subtitles (+3 s buffer), ignoring music/SDH
 *     and translator/fansub credits.
 *  3. Adaptive duration fallback when no outro signal exists.
 */
internal object NotflixCreditsDetector {

    data class SubtitleDialogueCue(
        val startMs: Long,
        val endMs: Long,
        val text: String
    )

    const val SUBTITLE_MIN_TAIL_MS = 35_000L
    const val SUBTITLE_MAX_TAIL_MS = 270_000L // 4 min 30 s
    const val SUBTITLE_CREDITS_BUFFER_MS = 3_000L

    private val HTML_OR_ASS_TAGS = Regex("""\{[^}]*\}|<[^>]+>""")
    private val ONLY_MUSIC_OR_SDH = Regex(
        """^[\s♪♫♬♩\-–—•*]*(\[[^\]]*\]|\([^\)]*\)|♪[^♪]*♪|♫[^♫]*♫|[\s♪♫♬♩\-–—•*.,!?:;'"~]+)+$"""
    )
    private val FANSUB_CREDITS = Regex(
        """(?i)(subt[ií]tulos?\s+por|traducido\s+por|traducci[oó]n|sincronizaci[oó]n|sync(?:ed)?\s*(?:&|and)?\s*(?:corrections|by)|subtitles?\s+by|translated\s+by|captioned\s+by|opensubtitles|subdivx|argenteam|tusubtitulo|addic7ed|subscene|yifysubtitles|podnapisi|www\.|https?://)"""
    )

    // Matches SRT / VTT cue timeline lines: "00:42:10,500 --> 00:42:13,200" or "42:10.500 --> 42:13.200"
    private val TIMELINE_REGEX = Regex(
        """^\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{1,3})"""
    )

    // Matches ASS/SSA Dialogue lines: "Dialogue: 0,0:42:10.50,0:42:13.20,Default,,0,0,0,,Text"
    private val ASS_DIALOGUE_REGEX = Regex(
        """^Dialogue:\s*\d+\s*,\s*(\d+):(\d{2}):(\d{2})\.(\d{2})\s*,\s*(\d+):(\d{2}):(\d{2})\.(\d{2})\s*,([^,]*,){6}(.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_WHITESPACE = Regex("""\s+""")

    fun isRealSpokenDialogue(rawText: String): Boolean {
        val cleaned = HTML_OR_ASS_TAGS.replace(rawText, " ")
            .replace("\\N", " ")
            .replace("\\n", " ")
            .replace(MULTI_WHITESPACE, " ")
            .trim()
        if (cleaned.isEmpty()) return false
        if (ONLY_MUSIC_OR_SDH.matches(cleaned)) return false
        if (FANSUB_CREDITS.containsMatchIn(cleaned)) return false
        return cleaned.any { it.isLetterOrDigit() }
    }

    fun parseSubtitleCues(rawText: String): List<SubtitleDialogueCue> {
        if (rawText.isBlank()) return emptyList()
        val lines = rawText.lines()
        val cues = ArrayList<SubtitleDialogueCue>(256)

        // Check ASS/SSA format first
        var foundAss = false
        for (line in lines) {
            val m = ASS_DIALOGUE_REGEX.matchEntire(line) ?: continue
            foundAss = true
            val startMs = toMs(m.groupValues[1].toLong(), m.groupValues[2].toLong(), m.groupValues[3].toLong(), m.groupValues[4].toLong() * 10L)
            val endMs = toMs(m.groupValues[5].toLong(), m.groupValues[6].toLong(), m.groupValues[7].toLong(), m.groupValues[8].toLong() * 10L)
            val text = m.groupValues[10]
            if (endMs > startMs && text.isNotBlank()) {
                cues.add(SubtitleDialogueCue(startMs, endMs, text))
            }
        }
        if (foundAss) return cues

        // SRT / WebVTT parser
        var i = 0
        while (i < lines.size) {
            val m = TIMELINE_REGEX.find(lines[i])
            if (m != null) {
                val sh = m.groupValues[1].ifEmpty { "0" }.toLong()
                val sm = m.groupValues[2].toLong()
                val ss = m.groupValues[3].toLong()
                val sms = m.groupValues[4].padEnd(3, '0').take(3).toLong()
                val eh = m.groupValues[5].ifEmpty { "0" }.toLong()
                val em = m.groupValues[6].toLong()
                val es = m.groupValues[7].toLong()
                val ems = m.groupValues[8].padEnd(3, '0').take(3).toLong()
                val startMs = toMs(sh, sm, ss, sms)
                val endMs = toMs(eh, em, es, ems)
                i++
                val textBuilder = StringBuilder()
                while (i < lines.size && lines[i].isNotBlank()) {
                    if (textBuilder.isNotEmpty()) textBuilder.append(' ')
                    textBuilder.append(lines[i].trim())
                    i++
                }
                if (endMs > startMs && textBuilder.isNotEmpty()) {
                    cues.add(SubtitleDialogueCue(startMs, endMs, textBuilder.toString()))
                }
            } else {
                i++
            }
        }
        return cues
    }

    fun extractLastDialogueEndMs(rawSubtitleText: String): Long? =
        extractLastDialogueEndMs(parseSubtitleCues(rawSubtitleText))

    fun extractLastDialogueEndMs(cues: List<SubtitleDialogueCue>): Long? =
        cues.asSequence()
            .filter { it.endMs > it.startMs && isRealSpokenDialogue(it.text) }
            .maxOfOrNull { it.endMs }

    fun withSubtitleCredits(
        intervals: List<SkipInterval>,
        lastDialogueEndMs: Long?,
        durationMs: Long
    ): List<SkipInterval> {
        if (durationMs <= 0L || lastDialogueEndMs == null || lastDialogueEndMs <= 0L) return intervals
        if (intervals.any { it.type in PlayerNextEpisodeRules.OUTRO_SEGMENT_TYPES }) return intervals
        if (lastDialogueEndMs < durationMs * 6 / 10) return intervals
        val remainingMs = durationMs - lastDialogueEndMs
        if (remainingMs !in SUBTITLE_MIN_TAIL_MS..SUBTITLE_MAX_TAIL_MS) return intervals
        val startMs = (lastDialogueEndMs + SUBTITLE_CREDITS_BUFFER_MS).coerceAtMost(durationMs - 1_000L)
        if (startMs >= durationMs) return intervals
        return intervals + SkipInterval(
            startTime = startMs / 1_000.0,
            endTime = durationMs / 1_000.0,
            type = "outro",
            provider = "subtitles-tail"
        )
    }

    /**
     * Layer 3 adaptive fallback threshold when no IntroDB, chapter, or subtitle credits signal exists.
     */
    fun adaptiveFallbackRemainingMs(durationMs: Long): Long = when {
        durationMs <= 0L -> 0L
        durationMs < 30L * 60_000L -> 30_000L
        durationMs <= 50L * 60_000L -> 55_000L
        else -> 85_000L
    }

    private fun toMs(hours: Long, minutes: Long, seconds: Long, millis: Long): Long =
        ((hours * 3600L + minutes * 60L + seconds) * 1_000L) + millis
}
