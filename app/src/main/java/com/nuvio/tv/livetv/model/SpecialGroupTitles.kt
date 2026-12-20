package com.nuvio.tv.livetv.model

import android.content.Context
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale

/**
 * The guide's built-in group names (Search, Favorites, Recently watched, All channels) in the
 * app's language. `buildUi` is a plain function with many callers, so it reads them here instead
 * of taking a Context. English until [init] runs (unit tests never call it). The names are read
 * once per app language: `buildUi` runs on every guide change. Fork file.
 */
object SpecialGroupTitles {
    private class Names(val tag: String, val search: String, val favorites: String, val recent: String, val all: String)

    private val english = Names("", "Search", "Favorites", "Recently watched", "All channels")
    @Volatile private var app: Context? = null
    @Volatile private var cached: Names? = null

    /** Called once by `LiveTvRepository`, which holds the application context. */
    fun init(context: Context) {
        app = context.applicationContext
    }

    private fun names(): Names {
        val context = app ?: return english
        val tag = LocaleCache.localeTag
        cached?.takeIf { it.tag == tag }?.let { return it }
        return runCatching {
            val c = context.withAppLocale()
            Names(
                tag,
                c.getString(R.string.iptv_gx_search),
                c.getString(R.string.iptv_settings_favorites),
                c.getString(R.string.iptv_settings_recently_watched),
                c.getString(R.string.iptv_settings_all_channels)
            )
        }.getOrDefault(english).also { cached = it }
    }

    fun search(): String = names().search
    fun favorites(): String = names().favorites
    fun recent(): String = names().recent
    fun all(): String = names().all
}
