package com.notflix.mobile.home

import platform.Foundation.NSUserDefaults

internal actual object NotflixCountryStorage {
    private const val KEY = "notflix_top10_country_override"

    actual fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(KEY)

    actual fun save(code: String) {
        NSUserDefaults.standardUserDefaults.setObject(code, forKey = KEY)
    }

    actual fun clear() {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY)
    }
}
