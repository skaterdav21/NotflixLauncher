package com.notflix.mobile.appearance

import platform.Foundation.NSUserDefaults

// Not compiled or run in phase 1 (no Mac available); mirrors Nuvio's NSUserDefaults storages.
internal actual object NotflixAppearanceStorage {
    private const val KEY = "notflix_appearance"

    actual fun clear() = NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY)

    actual fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(KEY)

    actual fun save(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = KEY)
    }
}
