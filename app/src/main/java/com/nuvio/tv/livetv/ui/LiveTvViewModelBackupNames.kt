package com.nuvio.tv.livetv.ui

/**
 * A channel's name without what differs between copies of the same channel: a country or
 * provider prefix ("US: ", "UK | "), bracketed notes and quality or backup words ("HD", "4K",
 * "Backup", "FHD"…). "US: ESPN HD" and "ESPN (Backup)" both give "espn".
 */
// Made once (making a pattern is slow; this runs for every channel in the list).
private val BACKUP_PREFIX = Regex("""^\s*[a-z]{2,4}\s*[:|]\s*""")
private val BACKUP_PREFIX_DASH = Regex("""^\s*[a-z]{2,3}\s+-\s+""")
private val BACKUP_BRACKETS = Regex("""[\[(][^\])]*[\])]""")
// Sound layout written in the name ("5.1", "7.1", "2.0"): left in, it would read as part of the name.
private val BACKUP_AUDIO = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
private fun backupNoise(resolutions: String) =
    Regex("""\b(hd|fhd|uhd|sd|4k|8k|hevc|h\.?26[45]|$resolutions|\d{2}\s?fps|backup|bkp|bk|alt|alternate|raw|ᴴᴰ)\b""")
private val BACKUP_NOISE = backupNoise("1080[pi]?|720p?|2160p?")
/** The quality written in a channel's name ("4K", "FHD", "HD", "SD"), or null. */
internal fun backupQuality(name: String): String? {
    val n = name.lowercase()
    fun has(re: String) = Regex(re).containsMatchIn(n)
    return when {
        has("""\b(4k|uhd|2160p?)\b""") -> "4K"
        has("""\b(fhd|1080[pi]?)\b""") -> "FHD"
        has("""\b(hd|720p?)\b""") || n.contains("ᴴᴰ") -> "HD"
        has("""\bsd\b""") -> "SD"
        else -> null
    }
}

// Spaces left out, so providers that write it "itv1" and "itv 1" still count as the same channel.
internal fun backupName(name: String): String = normalizedChannelName(name, BACKUP_NOISE).replace(" ", "")

private fun normalizedChannelName(name: String, noise: Regex): String {
    var s = name.lowercase()
    s = s.replace(BACKUP_PREFIX, "")
    s = s.replace(BACKUP_PREFIX_DASH, "")
    s = s.replace(BACKUP_BRACKETS, " ")
    s = s.replace(BACKUP_AUDIO, " ")
    s = s.replace(noise, " ")
    return s.filter { it.isLetterOrDigit() || it == ' ' }.split(' ').filter { it.isNotBlank() }.joinToString(" ")
}

private val STATION_NOTE = Regex("""[\[(]([^\])]*)[\])]""")

/** The call sign or region in brackets ("FOX (WNYW)" -> "wnyw"), not quality notes like "(HD)". */
internal fun stationNote(name: String): String? =
    STATION_NOTE.findAll(name.lowercase()).map { it.groupValues[1].trim() }
        .firstOrNull { it.isNotBlank() && backupName(it).isNotBlank() }

