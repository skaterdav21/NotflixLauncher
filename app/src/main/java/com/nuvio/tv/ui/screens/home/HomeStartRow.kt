package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY
import com.nuvio.tv.livetv.home.isLiveHomeRowKey

/**
 * The row Home opens on: the first row with posters. Live TV rows have none, and while the Apps row has focus
 * its backdrop covers the hero, so on a fresh install (Apps row first) Home opened with an empty top half.
 * Either is still used when it is the only kind of row there is.
 */
internal fun isHomeStartRow(key: String): Boolean = !isLiveHomeRowKey(key) && key != INSTALLED_APPS_CATALOG_KEY

internal fun <T> List<T>.homeStartRow(key: (T) -> String): T? =
    firstOrNull { isHomeStartRow(key(it)) }
        ?: firstOrNull { !isLiveHomeRowKey(key(it)) }
        ?: firstOrNull()
