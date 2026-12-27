package com.nuvio.tv.livetv.model

private val playlistAddressScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")

/** Shown outside the editable text, so pasting a complete URL never duplicates its scheme. */
internal fun playlistAddressPrefix(value: String, https: Boolean = false): String {
    val address = value.trim()
    return if (address.startsWith("//") || playlistAddressScheme.containsMatchIn(address)) "" else scheme(https) + "//"
}

private fun scheme(https: Boolean) = if (https) "https:" else "http:"

/** The Use HTTPS switch after typing [value]: a typed or pasted http:// or https:// sets it. */
internal fun playlistAddressHttps(value: String, https: Boolean): Boolean {
    val address = value.trim()
    return when {
        address.startsWith("https://", ignoreCase = true) -> true
        address.startsWith("http://", ignoreCase = true) -> false
        else -> https
    }
}

/** Without its http:// or https://, once the switch is what says which. */
internal fun withoutPlaylistAddressScheme(value: String): String =
    value.trim().replaceFirst(Regex("^https?://", RegexOption.IGNORE_CASE), "")

/** Complete an entered address without changing its path, query, encoding or explicit scheme. */
internal fun completePlaylistAddress(value: String, https: Boolean = false): String {
    val address = value.trim()
    return when {
        address.isEmpty() -> ""
        address.startsWith("//") -> scheme(https) + address
        playlistAddressScheme.containsMatchIn(address) -> address
        else -> scheme(https) + "//" + address
    }
}
