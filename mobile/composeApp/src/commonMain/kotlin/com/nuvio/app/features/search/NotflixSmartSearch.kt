package com.nuvio.app.features.search

import kotlin.math.abs

private val SMART_WORD_SPLIT = Regex("""[^\p{L}\p{N}]+""")
private val SMART_LEADING_ARTICLE = Regex("^(the|el|la|los|las|un|una) ")
private val SMART_SEGMENT_SPLIT = Regex("""\s*[,:\-–—/|]+\s*""")
private val SMART_MULTI_SPACE = Regex("""\s+""")

private val SMART_STOPWORDS = setOf(
    "el", "la", "los", "las", "un", "una", "unos", "unas",
    "de", "del", "al", "en", "y", "e", "o", "u", "a", "por", "para", "con", "sin", "su", "sus",
    "the", "a", "an", "of", "in", "on", "at", "to", "and", "or", "for", "with", "from", "by",
)

private fun foldDiacritics(text: String): String = buildString(text.length) {
    for (ch in text.lowercase()) {
        append(
            when (ch) {
                'á', 'à', 'ä', 'â', 'ã', 'å' -> 'a'
                'é', 'è', 'ë', 'ê' -> 'e'
                'í', 'ì', 'ï', 'î' -> 'i'
                'ó', 'ò', 'ö', 'ô', 'õ' -> 'o'
                'ú', 'ù', 'ü', 'û' -> 'u'
                'ñ' -> 'n'
                'ç' -> 'c'
                'ý', 'ÿ' -> 'y'
                else -> ch
            },
        )
    }
}

internal fun cleanSearchText(text: String): String =
    foldDiacritics(text)
        .replace(SMART_WORD_SPLIT, " ")
        .replace(SMART_MULTI_SPACE, " ")
        .trim()

internal fun tokenizeSearchText(text: String): List<String> =
    cleanSearchText(text).split(' ').filter { it.isNotEmpty() }

private fun significantTokens(text: String): List<String> =
    tokenizeSearchText(text).filter { it.length >= 3 && it !in SMART_STOPWORDS }

internal fun notflixSmartQueryCandidates(rawQuery: String, maxFallbacks: Int = 3): List<String> {
    val trimmed = rawQuery.trim()
    if (trimmed.length < 3) return emptyList()

    val seen = LinkedHashSet<String>()
    val result = mutableListOf<String>()
    val originalKey = cleanSearchText(trimmed)

    fun addCandidate(candidate: String) {
        val cleanedDisplay = candidate.trim().replace(SMART_MULTI_SPACE, " ")
        val key = cleanSearchText(cleanedDisplay)
        if (key.length < 3 || key == originalKey || !seen.add(key)) return
        result += cleanedDisplay
    }

    val punctuationFree = trimmed.replace(SMART_WORD_SPLIT, " ").replace(SMART_MULTI_SPACE, " ").trim()
    if (!punctuationFree.equals(trimmed, ignoreCase = true) && punctuationFree.length >= 3) {
        seen.add(originalKey)
        result += punctuationFree
    }

    val segments = trimmed.split(SMART_SEGMENT_SPLIT)
        .map { it.trim() }
        .filter { cleanSearchText(it).length >= 4 }
    if (segments.size > 1) {
        segments.sortedByDescending { significantTokens(it).size * 10 + it.length }
            .forEach(::addCandidate)
    }

    val allTokens = tokenizeSearchText(trimmed)
    val sigTokens = significantTokens(trimmed)
    if (allTokens.size >= 4) {
        addCandidate(allTokens.drop(1).joinToString(" "))
        sigTokens.firstOrNull { it.length >= 6 }?.let(::addCandidate)
    }
    if (sigTokens.size >= 3) {
        val topTwo = sigTokens.sortedByDescending { it.length }.take(2)
        val ordered = sigTokens.filter { it in topTwo }.distinct().take(2)
        if (ordered.size == 2) addCandidate(ordered.joinToString(" "))
    }

    return result.take(maxFallbacks)
}

internal fun boundedEditDistance(a: String, b: String, maxDistance: Int): Int {
    if (a == b) return 0
    val lenA = a.length
    val lenB = b.length
    if (abs(lenA - lenB) > maxDistance) return maxDistance + 1
    if (lenA == 0) return lenB
    if (lenB == 0) return lenA

    val prevPrev = IntArray(lenB + 1)
    var prev = IntArray(lenB + 1) { it }
    var curr = IntArray(lenB + 1)

    for (i in 1..lenA) {
        curr[0] = i
        var rowMin = curr[0]
        val ca = a[i - 1]
        for (j in 1..lenB) {
            val cb = b[j - 1]
            val cost = if (ca == cb) 0 else 1
            var value = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                value = minOf(value, prevPrev[j - 2] + 1)
            }
            curr[j] = value
            if (value < rowMin) rowMin = value
        }
        if (rowMin > maxDistance) return maxDistance + 1
        prev.copyInto(prevPrev)
        val tmp = prev
        prev = curr
        curr = tmp
    }
    return prev[lenB]
}

internal fun maxTypoDistance(tokenLength: Int): Int = when {
    tokenLength >= 7 -> 2
    tokenLength >= 4 -> 1
    else -> 0
}

internal fun tokenMatchesFuzzy(queryToken: String, titleToken: String): Boolean {
    if (titleToken.startsWith(queryToken)) return true
    if (queryToken.length >= 4 && titleToken.contains(queryToken)) return true
    val maxDist = maxTypoDistance(queryToken.length)
    if (maxDist == 0) return false
    if (boundedEditDistance(queryToken, titleToken, maxDist) <= maxDist) return true
    if (titleToken.length > queryToken.length && queryToken.length >= 5) {
        val prefix = titleToken.substring(0, queryToken.length)
        if (boundedEditDistance(queryToken, prefix, 1) <= 1) return true
    }
    return false
}

/** 0 exact, 1 prefix, 2 word-prefix, 3 contains, 4 fuzzy / subtitle coverage, 5 other. */
internal fun smartTitleMatchRank(title: String, query: String): Int {
    val queryClean = cleanSearchText(query)
    if (queryClean.isEmpty()) return 5
    val titleClean = cleanSearchText(title)
    if (titleClean.isEmpty()) return 5

    val withoutArticle = titleClean.replaceFirst(SMART_LEADING_ARTICLE, "")
    val queryWithoutArticle = queryClean.replaceFirst(SMART_LEADING_ARTICLE, "")

    if (titleClean == queryClean || withoutArticle == queryClean ||
        (queryWithoutArticle.isNotEmpty() && withoutArticle == queryWithoutArticle)
    ) return 0

    if (titleClean.startsWith(queryClean) || withoutArticle.startsWith(queryClean)) return 1

    val titleWords = titleClean.split(' ').filter { it.isNotEmpty() }
    val queryWords = queryClean.split(' ').filter { it.isNotEmpty() }

    if (queryWords.size == 1 && titleWords.any { it.startsWith(queryClean) }) return 2
    if (titleClean.contains(queryClean)) return 3

    if (queryWords.size > 1 && queryWords.all { q -> titleWords.any { tokenMatchesFuzzy(q, it) } }) return 4
    if (queryWords.size == 1 && titleWords.any { tokenMatchesFuzzy(queryClean, it) }) return 4

    val sigTitle = significantTokens(titleClean)
    val sigQuery = significantTokens(queryClean)
    if (sigTitle.size >= 2 && sigQuery.size >= 2) {
        val matchedTitleWords = sigTitle.count { tw -> sigQuery.any { qw -> tokenMatchesFuzzy(qw, tw) } }
        if (matchedTitleWords == sigTitle.size) return 4
        val matchedQueryWords = sigQuery.count { qw -> sigTitle.any { tw -> tokenMatchesFuzzy(qw, tw) } }
        if (matchedQueryWords * 2 >= sigQuery.size && matchedQueryWords >= 2) return 4
    }

    return 5
}

internal fun smartTitleCoveragePenalty(title: String, query: String): Int {
    val queryWords = tokenizeSearchText(query)
    if (queryWords.isEmpty()) return 0
    val titleWords = tokenizeSearchText(title)
    if (titleWords.isEmpty()) return 100
    val matched = queryWords.count { q -> titleWords.any { tokenMatchesFuzzy(q, it) } }
    return ((queryWords.size - matched) * 100) / queryWords.size
}
