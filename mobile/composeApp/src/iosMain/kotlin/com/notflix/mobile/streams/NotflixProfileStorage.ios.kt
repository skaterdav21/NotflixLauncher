package com.notflix.mobile.streams

import platform.Foundation.NSUserDefaults

// Not compiled or run (no Mac available); mirrors the Android storage.
internal actual object NotflixProfileStorage {
    actual fun load(profileId: Int, key: String): String? =
        NSUserDefaults.standardUserDefaults.stringForKey("notflix_profile_${profileId}_$key")

    actual fun save(profileId: Int, key: String, value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = "notflix_profile_${profileId}_$key")
    }

    // This iOS build has no Wikipedia HTML reader. Fail closed until durable reservations are verified.
    actual suspend fun saveDurably(profileId: Int, key: String, value: String): Boolean = false

    private fun k(profileId: Int, key: String) = "notflix_profile_${profileId}_$key"
    private val defaults get() = NSUserDefaults.standardUserDefaults

    actual fun loadBoolean(profileId: Int, key: String): Boolean? = defaults.objectForKey(k(profileId, key)) as? Boolean

    actual fun saveBoolean(profileId: Int, key: String, value: Boolean) = defaults.setBool(value, forKey = k(profileId, key))

    actual fun loadInt(profileId: Int, key: String): Int? = (defaults.objectForKey(k(profileId, key)) as? Number)?.toInt()

    actual fun saveInt(profileId: Int, key: String, value: Int) = defaults.setInteger(value.toLong(), forKey = k(profileId, key))

    actual fun loadStringSet(profileId: Int, key: String): Set<String>? =
        defaults.stringArrayForKey(k(profileId, key))?.filterIsInstance<String>()?.toSet()

    actual fun saveStringSet(profileId: Int, key: String, value: Set<String>) =
        defaults.setObject(value.sorted(), forKey = k(profileId, key))

    actual fun remove(profileId: Int, key: String) {
        NSUserDefaults.standardUserDefaults.removeObjectForKey("notflix_profile_${profileId}_$key")
    }
}
