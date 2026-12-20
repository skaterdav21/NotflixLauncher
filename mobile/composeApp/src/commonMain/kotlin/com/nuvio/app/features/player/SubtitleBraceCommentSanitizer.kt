package com.nuvio.app.features.player

/**
 * Strips leftover ASS override tags and translator comments wrapped in curly braces
 * (e.g. `{comment}`, `\{comment\}`, `{\an8}`) from rendered subtitle text without dropping
 * the surrounding dialogue.
 */
internal object SubtitleBraceCommentSanitizer {
    private val braceBlock = Regex("""\\?\{[^}\r\n]*\\?\}[ \t]*""")

    fun strip(text: String): String? {
        if ('{' !in text) return text
        val stripped = braceBlock.replace(text, "")
        return stripped.lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .takeIf(String::isNotBlank)
    }
}
