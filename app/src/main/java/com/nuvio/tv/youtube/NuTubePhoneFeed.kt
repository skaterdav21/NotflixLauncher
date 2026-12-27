package com.nuvio.tv.youtube

/** One thing in nuTube's page on an upright phone, from top to bottom (drawn by mobile/MobileNuTubeFeed.kt). */
internal sealed interface PhoneEntry {
    val key: String

    /** [all]: See All opens that list (the You page). */
    data class Heading(override val key: String, val title: String, val all: YtYours? = null) : PhoneEntry
    /** A video or playlist; [small]: its picture beside its name. [from]: the list it plays on through. */
    data class Video(override val key: String, val item: YtItem, val from: List<YtItem>, val small: Boolean = false) : PhoneEntry
    /** A Short, two across; Up and Down in it go through [from]. */
    data class Short(override val key: String, val item: YtItem, val from: List<YtItem>) : PhoneEntry
    /** The room under a feed's Shorts. */
    data class Gap(override val key: String) : PhoneEntry
    /** Small cards in a row (the You page). */
    data class Cards(override val key: String, val items: List<YtItem>) : PhoneEntry
    /** A search's channel, on a line of its own. */
    data class Channel(override val key: String, val item: YtItem) : PhoneEntry
    /** Channels as round pictures in a row. */
    data class Channels(override val key: String, val items: List<YtItem>) : PhoneEntry
}

/** [endless]: the row of the page whose next videos load as the end comes near. */
internal class PhoneFeed(val entries: List<PhoneEntry>, val endless: Int? = null)

/** How many videos of each row come first, under its heading. */
private const val PHONE_SECTION = 4

/** Where the Shorts come in a feed: after this many videos (an even number, for a tablet's two across). */
private const val SHORTS_AFTER = 2

/** How many Shorts a feed shows, two across; the rest come up in the Shorts player. */
private const val SHORTS_IN_FEED = 4

/** The most channels over a search's videos; the Channels filter has them all. */
private const val SEARCH_CHANNELS = 2

/**
 * The page as a phone lists it, as the YouTube app does: one video under the other. Home and a search are one long
 * list; the other pages of rows have a heading and the first few videos of each row, then the rest.
 * [shortsTitle] and the others are headings the page has no words for.
 */
internal fun phoneFeed(page: YtUiState, shortsTitle: String, relevantTitle: String, latestTitle: String, moreTitle: String): PhoneFeed = when {
    page.isYou -> youPage(page)
    page.rows.isEmpty() -> phoneGrid(page, shortsTitle, relevantTitle, latestTitle)
    page.search != null || (page.tab == YtTab.HOME && page.subTitle == null) -> oneList(page, shortsTitle)
    else -> sections(page, moreTitle)
}

private fun List<YtItem>.all(kind: YtKind) = isNotEmpty() && all { it.kind == kind }
private fun List<YtItem>.allShorts() = isNotEmpty() && all { it.isShorts }

private fun youPage(page: YtUiState) = PhoneFeed(rowKeys(page.rows).zip(page.rows).flatMap { (key, row) ->
    listOf(PhoneEntry.Heading("$key title", row.title, row.all), PhoneEntry.Cards(key, row.items))
})

/** A feed's Shorts: two rows of two, or one of what there is. */
private fun shortCards(key: String, shorts: List<YtItem>): List<PhoneEntry> {
    val few = if (shorts.size >= SHORTS_IN_FEED) SHORTS_IN_FEED else minOf(shorts.size, 2)
    return shorts.take(few).map { PhoneEntry.Short("$key ${it.uniqueKey()}", it, shorts) } + PhoneEntry.Gap("$key gap")
}

/** The first row's videos (Recommended, on Home), then the next row's once that one has no more. */
private fun oneList(page: YtUiState, shortsTitle: String): PhoneFeed {
    val shorts = page.rows.filter { it.items.allShorts() }.flatMap { it.items }.toMutableList()
    val cards = mutableListOf<PhoneEntry>()
    val seen = HashSet<String>()
    var endless: Int? = null
    for ((i, row) in page.rows.withIndex()) {
        if (row.items.allShorts() || row.items.all(YtKind.CHANNEL)) continue
        row.items.forEach { item ->
            if (item.isShorts) shorts += item
            else if (seen.add(item.uniqueKey())) {
                cards += if (item.kind == YtKind.CHANNEL) PhoneEntry.Channel(item.uniqueKey(), item) else PhoneEntry.Video(item.uniqueKey(), item, row.items)
            }
        }
        if (row.canLoadMore) { endless = i; break }
    }
    val channels = page.rows.filter { page.search != null && it.items.all(YtKind.CHANNEL) }.flatMap { it.items }
        .distinctBy { it.uniqueKey() }.filter { seen.add(it.uniqueKey()) }.take(SEARCH_CHANNELS)
    return PhoneFeed(buildList {
        channels.forEach { add(PhoneEntry.Channel(it.uniqueKey(), it)) }
        addAll(cards.take(SHORTS_AFTER))
        if (shorts.isNotEmpty()) {
            add(PhoneEntry.Heading("shorts title", shortsTitle)) // theme-check: ok: a list key
            addAll(shortCards("shorts", shorts.distinctBy { it.uniqueKey() }))
        }
        addAll(cards.drop(SHORTS_AFTER))
    }, endless)
}

/**
 * Each row under its heading: Shorts and channels in a row, and the first few videos. The rest of the videos follow
 * under [moreTitle] as one endless list, a row at a time: what loads only ever comes at the end.
 */
private fun sections(page: YtUiState, moreTitle: String): PhoneFeed {
    val keys = rowKeys(page.rows)
    val videoRows = page.rows.indices.filter { i -> page.rows[i].items.let { !it.allShorts() && !it.all(YtKind.CHANNEL) } }
    val onlyOne = page.rows.size == 1
    val seen = HashSet<String>()
    val entries = mutableListOf<PhoneEntry>()
    page.rows.forEachIndexed { i, row ->
        val key = keys[i]
        if (row.title.isNotBlank()) entries += PhoneEntry.Heading("$key title", row.title)
        when {
            row.items.allShorts() -> entries += shortCards("$key shorts", row.items)
            row.items.all(YtKind.CHANNEL) -> entries += PhoneEntry.Channels("$key channels", row.items)
            else -> row.items.take(if (onlyOne) row.items.size else PHONE_SECTION).forEach {
                seen += it.uniqueKey()
                entries += PhoneEntry.Video("$key ${it.uniqueKey()}", it, row.items)
            }
        }
    }
    val rest = mutableListOf<PhoneEntry>()
    var endless: Int? = null
    for (i in videoRows) {
        val row = page.rows[i]
        row.items.forEach { if (seen.add(it.uniqueKey())) rest += PhoneEntry.Video("more ${it.uniqueKey()}", it, row.items) }
        if (row.canLoadMore) { endless = i; break }
    }
    if (rest.isNotEmpty()) entries += PhoneEntry.Heading("more title", moreTitle) // theme-check: ok: a list key
    return PhoneFeed(entries + rest, endless)
}

/** A page that is one long list: Subscriptions (with its channels, Most Relevant and Shorts over it), History, a playlist. */
private fun phoneGrid(page: YtUiState, shortsTitle: String, relevantTitle: String, latestTitle: String): PhoneFeed {
    val small = page.isPlaylist || page.yours != null || page.channel?.tab != null
    return PhoneFeed(buildList {
        page.subs?.let { subs ->
            val channels = (subs.topChannels + subs.channels).distinctBy { it.uniqueKey() }
            if (channels.isNotEmpty()) add(PhoneEntry.Channels("channels", channels))
            if (subs.relevant.isNotEmpty()) {
                add(PhoneEntry.Heading("relevant title", subs.relevantTitle ?: relevantTitle)) // theme-check: ok: a list key
                subs.relevant.forEach { add(PhoneEntry.Video("relevant ${it.uniqueKey()}", it, subs.relevant)) }
            }
            if (subs.shorts.isNotEmpty()) {
                add(PhoneEntry.Heading("shorts title", shortsTitle)) // theme-check: ok: a list key
                addAll(shortCards("shorts", subs.shorts))
            }
            if (page.grid.isNotEmpty()) add(PhoneEntry.Heading("latest title", latestTitle)) // theme-check: ok: a list key
        }
        val keys = uniqueKeys(page.grid.map { it.uniqueKey() })
        page.grid.forEachIndexed { i, item ->
            add(
                when {
                    item.kind == YtKind.CHANNEL -> PhoneEntry.Channel(keys[i], item)
                    page.shortsOnly -> PhoneEntry.Short(keys[i], item, page.grid)
                    else -> PhoneEntry.Video(keys[i], item, page.grid, small)
                }
            )
        }
    })
}
