package com.nuvio.tv.livetv.sports

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.core.util.withAppLocale

/**
 * The sports section's text, looked up from anywhere: composables, click handlers and the repository. A composable's
 * stringResource can't be read inside a handler, and the sports code is full of handlers that show a notice.
 * Follows the app's own language setting.
 */
object SportsStrings {
    @Volatile private var app: Context? = null
    @Volatile private var cached: Pair<String, Context>? = null

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun get(@StringRes id: Int, vararg args: Any): String {
        val base = app ?: return ""
        val tag = LocaleCache.localeTag
        val ctx = cached?.takeIf { it.first == tag }?.second ?: base.withAppLocale().also { cached = tag to it }
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }
}

fun sportsText(@StringRes id: Int, vararg args: Any): String = SportsStrings.get(id, *args)
