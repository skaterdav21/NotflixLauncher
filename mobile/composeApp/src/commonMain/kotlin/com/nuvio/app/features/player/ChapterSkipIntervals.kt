package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.SkipInterval
import com.nuvio.app.features.player.skip.segmentCategory

/**
 * Derive skip intervals from container chapters (MKV/Matroska).
 *
 * Chapter titles are matched case-insensitively. Only titles that are essentially
 * the segment label itself (with an optional number suffix) are matched, to avoid
 * false positives on scene-named chapters like "The Opening" or "Alternate Ending".
 *
 * Matched types: OP/Opening, ED/Ending/Credits, Recap/Previously, Intro, Post-Credits.
 * "Intro" is promoted to opening only when no dedicated OP/Opening chapter exists.
 */
internal object ChapterSkipIntervals {

    private const val PROVIDER = "chapters"

    private const val MIN_DURATION_SEC = 5.0
    private const val MAX_DURATION_SEC = 240.0 // 4 minutes max for OP/ED/recap

    private val OPENING_PATTERN = Regex("^\\s*(op(ening)?)(\\s*(credits|theme))?\\s*\\d*\\s*$", RegexOption.IGNORE_CASE)
    private val ENDING_PATTERN = Regex("^\\s*(ed|ending|outro|final)(\\s*(credits|theme))?\\s*\\d*\\s*$", RegexOption.IGNORE_CASE)
    private val CREDITS_PATTERN = Regex("^\\s*((end|closing)?\\s*credits|cr[eé]ditos(\\s+finales)?|g[eé]n[eé]rique(\\s+de\\s+fin)?|abspann|titoli\\s+di\\s+coda)\\s*$", RegexOption.IGNORE_CASE)
    private val RECAP_PATTERN = Regex("^\\s*(recap|previously(\\s+on.*)?)\\s*$", RegexOption.IGNORE_CASE)
    private val INTRO_PATTERN = Regex("^\\s*intro\\s*$", RegexOption.IGNORE_CASE)
    private val GENERIC_CHAPTER_PATTERN = Regex(
        "^\\s*((chapter|cap[ií]tulo|chapitre|kapitel|scene|escena|part|parte|act|acto|track|segment)\\s*\\d+|\\d{1,2}:\\d{2}(:\\d{2}(\\.\\d+)?)?|\\d+)\\s*$",
        RegexOption.IGNORE_CASE
    )

    private const val TRAILING_GENERIC_MIN_MS = 35_000L
    private const val TRAILING_GENERIC_MAX_MS = 300_000L

    private val POST_CREDITS_PATTERN = Regex("(post|mid|after)[\\s-]credits", RegexOption.IGNORE_CASE)

    fun fromChapters(
        chapters: List<PlayerChapter>,
        durationMs: Long
    ): List<SkipInterval> {
        if (chapters.size < 2 || durationMs <= 0L) return emptyList()

        val classified = chapters.mapIndexed { index, chapter ->
            val endMs = if (index + 1 < chapters.size) {
                chapters[index + 1].startMs
            } else {
                durationMs
            }
            ClassifiedChapter(
                chapter = chapter,
                endMs = endMs,
                type = classifyTitle(chapter.title)
            )
        }

        val hasExplicitOpening = classified.any { it.type == ChapterType.OPENING }
        val resolved = if (hasExplicitOpening) {
            classified.map { c ->
                if (c.type == ChapterType.INTRO) c.copy(type = null) else c
            }
        } else {
            classified.map { c ->
                if (c.type == ChapterType.INTRO) c.copy(type = ChapterType.OPENING) else c
            }
        }

        val explicit = resolved.mapNotNull { c ->
            val skipType = c.type?.skipIntervalType ?: return@mapNotNull null
            val startSec = c.chapter.startMs / 1000.0
            val endSec = c.endMs / 1000.0
            val duration = endSec - startSec
            if (duration < MIN_DURATION_SEC) return@mapNotNull null
            if (c.type != ChapterType.POST_CREDITS && duration > MAX_DURATION_SEC) return@mapNotNull null
            SkipInterval(
                startTime = startSec,
                endTime = endSec,
                type = skipType,
                provider = PROVIDER
            )
        }
        // Layer 1b: generic trailing chapter ("Chapter 6", timestamp, or blank) when >= 4 chapters
        // and no named ending/credits chapter was found.
        if (chapters.size >= 4 && explicit.none { it.type == "outro" }) {
            val last = chapters.last()
            val title = last.title?.trim().orEmpty()
            val isGeneric = title.isEmpty() || GENERIC_CHAPTER_PATTERN.matches(title)
            val remainingMs = durationMs - last.startMs
            val maxPercentMs = durationMs * 15L / 100L
            if (isGeneric && remainingMs in TRAILING_GENERIC_MIN_MS..minOf(TRAILING_GENERIC_MAX_MS, maxPercentMs)) {
                return explicit + SkipInterval(
                    startTime = last.startMs / 1000.0,
                    endTime = durationMs / 1000.0,
                    type = "outro",
                    provider = "chapters-trailing",
                )
            }
        }
        return explicit
    }

    private fun classifyTitle(title: String?): ChapterType? {
        if (title.isNullOrBlank()) return null
        if (POST_CREDITS_PATTERN.containsMatchIn(title)) return ChapterType.POST_CREDITS
        if (OPENING_PATTERN.matches(title)) return ChapterType.OPENING
        if (ENDING_PATTERN.matches(title)) return ChapterType.ENDING
        if (CREDITS_PATTERN.matches(title)) return ChapterType.ENDING
        if (RECAP_PATTERN.matches(title)) return ChapterType.RECAP
        if (INTRO_PATTERN.matches(title)) return ChapterType.INTRO
        return null
    }

    private enum class ChapterType(val skipIntervalType: String) {
        OPENING("intro"),
        ENDING("outro"),
        RECAP("recap"),
        INTRO("intro"),
        POST_CREDITS("post-credits"),
    }

    private data class ClassifiedChapter(
        val chapter: PlayerChapter,
        val endMs: Long,
        val type: ChapterType?
    )
}

/**
 * Merge chapter intervals (higher priority) with API intervals (lower priority).
 * Per category (opening/ending/recap), chapters win. API intervals fill gaps.
 * Uncategorized intervals (post-credits, movie-credits) are kept from both sources.
 *
 * For movies, API results take full priority when they have any data, because
 * IntroDB provides movie-credits + post-credits with proper trimming.
 */
internal fun mergeSkipIntervals(
    apiIntervals: List<SkipInterval>,
    chapterIntervals: List<SkipInterval>,
    isMovie: Boolean = false
): List<SkipInterval> {
    if (chapterIntervals.isEmpty()) return apiIntervals
    if (apiIntervals.isEmpty()) return chapterIntervals
    if (isMovie && apiIntervals.isNotEmpty()) return apiIntervals
    val chosen = LinkedHashMap<String, SkipInterval>()
    for (interval in chapterIntervals) {
        val category = segmentCategory(interval.type) ?: continue
        chosen.getOrPut(category) { interval }
    }
    for (interval in apiIntervals) {
        val category = segmentCategory(interval.type) ?: continue
        chosen.getOrPut(category) { interval }
    }
    val uncategorized = (chapterIntervals + apiIntervals)
        .filter { segmentCategory(it.type) == null }
    return chosen.values.toList() + uncategorized
}
