package com.nuvio.tv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The app's chosen language tag, kept in memory; [tags] tells who shows text when it changes. */
object LocaleCache {
    const val UNSET = "__UNSET__"

    private val tag = MutableStateFlow(UNSET)
    val tags: StateFlow<String> = tag

    var localeTag: String
        get() = tag.value
        set(value) {
            tag.value = value
        }
}
