package com.nuvio.app.features.search

import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview

internal fun rankNotflixSearchSections(
    sections: List<HomeCatalogSection>,
    query: String,
): List<HomeCatalogSection> {
    val term = cleanSearchText(query)
    if (term.isEmpty()) return sections

    data class Scored(val item: MetaPreview, val rank: Int, val penalty: Int)

    val order = compareBy<Scored> { it.rank }
        .thenBy { it.penalty }
        .thenByDescending { scored -> scored.item.popularity?.takeIf { scored.rank < 5 } ?: 0.0 }
        .thenByDescending { scored -> scored.item.voteCount?.takeIf { scored.rank < 5 } ?: 0 }
        .thenByDescending { scored -> scored.item.imdbRating?.toDoubleOrNull()?.takeIf { scored.rank < 5 } ?: 0.0 }

    return sections.map { section ->
        val ranked = section.items.map { item ->
            Scored(
                item = item,
                rank = smartTitleMatchRank(item.name, term),
                penalty = smartTitleCoveragePenalty(item.name, term),
            )
        }.sortedWith(order)
        section.copy(items = ranked.map { it.item }) to ranked.firstOrNull()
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
