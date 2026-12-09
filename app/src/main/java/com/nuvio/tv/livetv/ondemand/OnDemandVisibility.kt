package com.nuvio.tv.livetv.ondemand

/**
 * Launcher: which provider copies of a title may be offered. A copy is left out when its category is
 * hidden or locked, or its playlist is hidden, so disabling categories (say, everything but French) also
 * keeps those copies out of "Play Straight from My Provider" and the On Demand stream group.
 * Fork file; `OnDemandRepository.versions()` and `sourcesFor()` both call [allowed].
 */
object OnDemandVisibility {

    /** The id of the category a copy sits in, as stored in the hidden-category settings. */
    fun categoryUid(item: VodItem): String = "${item.kind.key}:${item.playlistId}:${item.categoryId}"

    /**
     * [copies] without the hidden and locked ones. [keep] (the title that was opened) always stays, so a
     * list is never empty because of this. [isLocked] is asked only for copies not already hidden.
     */
    fun allowed(
        copies: List<VodItem>,
        keep: VodItem? = null,
        hiddenCategories: Set<String>,
        hiddenPlaylists: Set<String>,
        isLocked: (VodItem) -> Boolean
    ): List<VodItem> = copies.filter { item ->
        (keep != null && item.uid == keep.uid) ||
            (item.playlistId !in hiddenPlaylists &&
                categoryUid(item) !in hiddenCategories &&
                !isLocked(item))
    }
}
