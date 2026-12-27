package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.livetv.ui.LiveTvSearchBridge
import java.text.Normalizer

/**
 * Better title matching for On Demand (movies and series from M3U / Xtream / MAC playlists).
 * Fork file. The rest of the app calls into it from a few one-line hooks:
 *  - [fold]: how titles are compared. Accents, Arabic letter variants and digits in other scripts no longer
 *    make two spellings of one title differ ("Amélie" = "Amelie", "أحمد" = "احمد").
 *  - [query] / [withoutParens]: words in parentheses are part of the title ("Protection (très) rapproché"),
 *    so they are searched with, and also without when that finds nothing.
 *  - [VodExtras]: the synopsis and backdrop the provider found, for the On Demand hero.
 */
object VodTitleMatch {
    private val PAREN = Regex("""\(([^)]*)\)""")
    private val YEAR_ONLY = Regex("""\s*(?:19|20)\d{2}\s*""")
    private val SPACES = Regex("""\s+""")

    /** [s] reduced to what identifies a title: lower case, no accents, Arabic variants merged, letters and digits only. */
    fun fold(s: String): String {
        val d = Normalizer.normalize(s.lowercase().replace("&", "and"), Normalizer.Form.NFD)
        val out = StringBuilder(d.length)
        for (ch in d) {
            if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt() || ch == '\u0640') continue // accents, a stretched letter
            when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> out.append('ا')
                'ى', 'ئ', 'ی' -> out.append('ي')
                'ک' -> out.append('ك')
                'ة' -> out.append('ه')
                'ؤ' -> out.append('و')
                'ß' -> out.append("ss")
                'œ' -> out.append("oe")
                'æ' -> out.append("ae")
                'ø' -> out.append('o')
                'đ' -> out.append('d')
                'ł' -> out.append('l')
                else -> when {
                    Character.isDigit(ch) -> out.append(Character.forDigit(Character.digit(ch, 10), 10))
                    Character.isLetter(ch) -> out.append(ch)
                }
            }
        }
        return out.toString()
    }

    /** The search text for an On Demand title: cleaned like any title, but words in parentheses are kept. */
    fun query(title: String): String {
        val kept = title.replace(PAREN) { m -> if (YEAR_ONLY.matches(m.groupValues[1])) m.value else " ${m.groupValues[1]} " }
        return LiveTvSearchBridge.cleanTitle(kept).ifBlank { title.trim() }
    }

    /** [title] with its parenthesized words taken out, or null when it has none (or nothing is left). */
    fun withoutParens(title: String): String? {
        if (!PAREN.containsMatchIn(title)) return null
        val bare = title.replace(PAREN, " ").replace(SPACES, " ").trim().trim('-', '–', ':', ' ')
        return bare.takeIf { it.length >= 2 && it != title }
    }

    fun hasArabic(s: String): Boolean = s.any { it in '؀'..'ۿ' || it in 'ݐ'..'ݿ' }
}

/** What On Demand's hero can show for a title when the addons gave no synopsis: the provider's own. */
object VodExtras {
    /** Fills a card's missing synopsis with the provider's own. Never replaces what the addons supplied. */
    fun decorate(item: VodItem, meta: MetaPreview): MetaPreview {
        if (!meta.description.isNullOrBlank()) return meta
        val plot = item.providerPlot?.takeIf { it.isNotBlank() } ?: return meta
        return meta.copy(description = plot)
    }
}
