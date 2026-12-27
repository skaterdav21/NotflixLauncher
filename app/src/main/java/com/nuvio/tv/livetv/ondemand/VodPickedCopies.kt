package com.nuvio.tv.livetv.ondemand

import kotlinx.coroutines.flow.first
import org.json.JSONObject

/**
 * The provider copies you gave a title with Fix Match. The picks are saved with the Live TV settings
 * (see TitleMatchFixes), so this also covers picks made before copies were remembered in the
 * catalog, and ones made on another TV.
 */
internal suspend fun OnDemandRepository.pickedCopies(kind: VodKind, titles: Set<String>): List<VodItem> =
    if (titles.isEmpty()) emptyList()
    else VodPicks.uidsFor(prefs.titleMatchFixes.first(), kind, titles).mapNotNull { itemByUid(it) }

internal object VodPicks {
    /** The uids in [saved] (TitleMatchFixes' JSON) picked as the title known by [titles]. */
    fun uidsFor(saved: String, kind: VodKind, titles: Set<String>): List<String> {
        if (saved.isBlank()) return emptyList()
        val picks = runCatching { JSONObject(saved) }.getOrNull() ?: return emptyList()
        return picks.keys().asSequence().filter { it.startsWith("vod:${kind.key}:") }.filter { key ->
            val pick = runCatching { JSONObject(picks.optString(key)) }.getOrNull() ?: return@filter false
            pick.optString("id").lowercase() in titles || pick.optString("im").lowercase() in titles ||
                (pick.optInt("tm") > 0 && "tmdb:${pick.optInt("tm")}" in titles)
        }.map { it.removePrefix("vod:") }.toList()
    }
}
