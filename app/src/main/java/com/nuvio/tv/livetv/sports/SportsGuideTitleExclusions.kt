package com.nuvio.tv.livetv.sports

import java.text.Normalizer
import java.util.Locale

/** Literal phrases matched against a programme's original guide title. */
internal class SportsGuideTitleExclusions(titles: List<String>) {
    private val phrases = titles.map(::key).filter(String::isNotEmpty).distinct().map { " $it " }
    val isEmpty: Boolean get() = phrases.isEmpty()

    fun matches(title: String): Boolean {
        if (isEmpty) return false
        val words = " ${key(title)} "
        return phrases.any { it in words }
    }

    /** A search started before the edit can still deliver results while a fresh search runs. */
    fun visibleMatches(existing: Map<String, List<ChannelMatch>>): Map<String, List<ChannelMatch>> {
        if (isEmpty) return existing
        return existing.mapValues { (_, list) ->
            list.mapNotNull { match ->
                // Older caches kept the guide title only in the reason, or only the network name.
                val title = match.program?.title ?: match.cachedGuideTitle
                    ?: (match.how as? MatchReason.Guide)?.title
                when {
                    title == null -> match.takeUnless {
                        match.how is MatchReason.ListedByEspn &&
                            (it.score == SportsMatcher.NATIONAL_GUIDE_SCORE || it.score == SportsMatcher.REGIONAL_GUIDE_SCORE)
                    }
                    !matches(title) -> match
                    // A manual pick or an independently matched channel name still stands.
                    match.how is MatchReason.YourChannel || match.how is MatchReason.YourPick ||
                        match.how == MatchReason.ChannelName ->
                        match.copy(program = null, cachedGuideTitle = null, catchup = false)
                    else -> null
                }
            }
        }.filterValues { it.isNotEmpty() }
    }

    companion object {
        /**
         * The reason a match gives is shown on screen, so it is in the app's language since Dec 12
         * ("Przewodnik: …" in Polish); older caches still hold the English. Both are read here.
         */
        private fun localPart(id: Int, outer: Boolean): String? =
            sportsText(id, "\u0000").split('\u0000').let { if (outer) it.first() else it.last() }.takeIf { it.isNotEmpty() }

        internal fun guideTitleIn(how: String): String? =
            listOfNotNull("Guide: ", localPart(com.nuvio.tv.R.string.sportsui_guide_title, outer = true))
                .firstOrNull { how.startsWith(it) }?.let { how.removePrefix(it) }

        internal fun listedByEspn(how: String): Boolean =
            listOfNotNull(" listed by ESPN", localPart(com.nuvio.tv.R.string.sportsui_listed_by_espn, outer = false))
                .any { how.endsWith(it) }

        private val separators = Regex("""[^\p{L}\p{M}\p{N}]+""")
        val Empty = SportsGuideTitleExclusions(emptyList())
        fun unique(titles: List<String>): List<String> {
            if (titles.isEmpty()) return emptyList()
            val seen = HashSet<String>()
            return titles.map(String::trim).filter { title -> key(title).let { it.isNotEmpty() && seen.add(it) } }
        }

        fun key(title: String): String =
            Normalizer.normalize(title.lowercase(Locale.ROOT), Normalizer.Form.NFC).replace(separators, " ").trim()
    }
}
