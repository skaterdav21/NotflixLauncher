package com.nuvio.tv.ui.screens.home

import java.util.concurrent.ConcurrentHashMap

/**
 * Modern Home's rows in Performance Mode: each starts with [STEP] titles and opens further as its end is reached, so a
 * long list isn't prepared before anyone looks at it. Settled once for each visit ([enabled]): turning the mode on
 * while Home is open must not shorten a row under the highlight.
 */
internal class HomeShortRows(private val enabled: Boolean) {
    private val limits = ConcurrentHashMap<String, Int>()

    fun limit(key: String): Int = if (enabled) limits[key] ?: STEP else Int.MAX_VALUE

    /** The end of a row was reached: lets a step more of it be shown. */
    fun open(key: String) {
        if (enabled) limits[key] = limit(key) + STEP
    }

    companion object {
        const val STEP = 30
    }
}
