package com.nuvio.tv.youtube

private val SMALL_WORDS = setOf("a", "an", "and", "as", "at", "but", "by", "for", "in", "of", "on", "or", "the", "to", "vs", "with")

/**
 * A row title in Title Case ("Recommended music videos" becomes "Recommended Music Videos"). Small words stay lower case
 * unless they start or end the title, and a word that already has a capital in it (NBA, iPhone) is left as written.
 */
internal fun nuTubeTitleCase(title: String): String {
    val words = title.split(' ')
    return words.mapIndexed { i, word ->
        when {
            word.isEmpty() || word.any { it.isUpperCase() } || word.first().isDigit() -> word
            i != 0 && i != words.lastIndex && word in SMALL_WORDS -> word
            else -> word.replaceFirstChar { it.uppercaseChar() }
        }
    }.joinToString(" ")
}
