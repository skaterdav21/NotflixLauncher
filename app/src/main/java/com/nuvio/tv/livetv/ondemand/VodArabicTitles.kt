package com.nuvio.tv.livetv.ondemand

import java.text.Normalizer

/**
 * What differs between an Arabic title as a provider writes it and as TMDB does: "مسلسل باب الحارة
 * الجزء الثاني مترجم" is "باب الحارة", season 2. Only for comparing (see [VodTitleKeys]), never shown.
 */
internal object VodArabicTitles {
    /** Stretched letters, invisible direction marks, joined letter forms and Arabic digits made plain. */
    fun letters(s: String): String {
        if (s.none { it > '\u007F' }) return s
        val out = StringBuilder(s.length)
        for (ch in s) when (ch) {
            '\u0640', '\u061C', '\uFEFF', in '\u200B'..'\u200F', in '\u202A'..'\u202E', in '\u2066'..'\u2069' -> Unit
            '\u00A0' -> out.append(' ')
            in '\u0660'..'\u0669' -> out.append('0' + (ch - '\u0660'))
            in '\u06F0'..'\u06F9' -> out.append('0' + (ch - '\u06F0'))
            in '\uFB50'..'\uFDFF', in '\uFE70'..'\uFEFC' -> out.append(Normalizer.normalize(ch.toString(), Normalizer.Form.NFKC))
            else -> out.append(ch)
        }
        return out.toString()
    }

    /**
     * [title] without "film" / "series" in front and "subtitled" / "dubbed" at the end. A series'
     * "الموسم الثاني" or "الجزء 2" becomes "S2"; a film's "الجزء الثاني" is part of its name.
     */
    fun words(title: String, kind: VodKind): String {
        if (!VodTitleMatch.hasArabic(title)) return title
        var t = unlessEmpty(title, title.replace(LEAD, ""))
        t = unlessEmpty(t, t.replace(TAIL, ""))
        if (kind == VodKind.SERIES) t = t.replace(SEASON) { m ->
            val n = m.groupValues[1].toIntOrNull() ?: ORDINALS[VodTitleMatch.fold(m.groupValues[1])]
            if (n == null) m.value else " S$n"
        }
        return t
    }

    /** "Hadoota حدوتة" in its two scripts, or nothing when it's all in one. */
    fun scripts(title: String): List<String> {
        if (!VodTitleMatch.hasArabic(title) || title.none { it in 'a'..'z' || it in 'A'..'Z' }) return emptyList()
        return listOf(title.replace(ARABIC, " "), title.replace(LATIN, " ")).map { it.replace(SPACES, " ").trim() }
    }

    private fun unlessEmpty(before: String, after: String) = after.trim().takeIf { t -> t.any { it.isLetter() } } ?: before

    /** Audio and subtitle words in brackets, as [VodTitleMatch.fold] writes them. */
    val AUDIO_WORDS = setOf("مترجم", "مترجمه", "مدبلج", "مدبلجه", "عربي", "عربيه", "العربيه", "بالعربي", "بالعربيه")

    private val LEAD = Regex("""^\s*(?:فيلم|مسلسل)(?:\s*[-–:|]\s*|\s+)""")
    private val TAIL = Regex("""(?:[\s\-–|]+(?:مترجم|مدبلج)[ةه]?)+\s*$""")
    private val SEASON = Regex("""(?<=\S)[\s\-–—:._]+[\[(]?(?:ال)?(?:موسم|جزء)\s*(\d{1,2}|\p{L}+)[\])]?(?=\s|$)(?!\s+عشر)""")
    private val ORDINALS = listOf(
        "الاول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر"
    ).flatMapIndexed { i, word -> listOf(word to i + 1, word + "ه" to i + 1) }.toMap() + ("الاولي" to 1)
    private val ARABIC = Regex("""[\u0600-\u06FF\u0750-\u077F]+""")
    private val LATIN = Regex("""[A-Za-z\u00C0-\u024F]+""")
    private val SPACES = Regex("""\s{2,}""")
}
