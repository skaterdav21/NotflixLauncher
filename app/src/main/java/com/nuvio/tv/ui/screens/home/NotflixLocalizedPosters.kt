package com.nuvio.tv.ui.screens.home

import android.util.LruCache

/**
 * Notflix Launcher: Home's localized posters, resolved once per session. A card that scrolls back into view
 * shows its final poster at once instead of the catalog poster first. A stored null means "none found".
 */
internal object NotflixLocalizedPosters {
    private val cache = LruCache<String, String>(1000)
    private const val NONE = ""

    fun get(key: String): String? = cache.get(key)?.takeIf { it != NONE }
    fun contains(key: String): Boolean = cache.get(key) != null
    fun put(key: String, poster: String?) { cache.put(key, poster ?: NONE) }
}
