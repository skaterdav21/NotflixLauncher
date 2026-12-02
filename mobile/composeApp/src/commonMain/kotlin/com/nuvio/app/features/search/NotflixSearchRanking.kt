package com.nuvio.app.features.search

import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview

private val titleSeparators = Regex("[^\\p{L}\\p{N}]+")
private fun searchableTitle(text: String) = text.lowercase().replace(titleSeparators, " ").trim()

internal fun rankNotflixSearchSections(
    sections: List<HomeCatalogSection>,
    query: String,
): List<HomeCatalogSection> {
    val term = searchableTitle(query)
    if (term.isEmpty()) return sections

    fun relevance(item: MetaPreview): Int {
        val title = searchableTitle(item.name)
        return when {
            title == term -> 3
            title.startsWith(term) -> 2
            " $term" in title -> 1
            else -> 0
        }
    }

    val order = compareByDescending<Pair<MetaPreview, Int>> { it.second }
        .thenByDescending { (item, match) -> item.popularity?.takeIf { match > 0 } ?: 0.0 }
        .thenByDescending { (item, match) -> item.voteCount?.takeIf { match > 0 } ?: 0 }
        .thenByDescending { (item, match) -> item.imdbRating?.toDoubleOrNull()?.takeIf { match > 0 } ?: 0.0 }
    return sections.map { section ->
        val ranked = section.items.map { it to relevance(it) }.sortedWith(order)
        section.copy(items = ranked.map { it.first }) to ranked.firstOrNull()
    }.sortedWith { left, right ->
        val a = left.second
        val b = right.second
        when {
            a == null -> if (b == null) 0 else 1
            b == null -> -1
            else -> order.compare(a, b)
        }
    }.map { it.first }
}
