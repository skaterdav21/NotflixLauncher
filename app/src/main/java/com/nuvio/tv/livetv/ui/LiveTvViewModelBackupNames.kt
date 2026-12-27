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
private val BACKUP_QUALITY_4K = Regex("""\b(4k|uhd|2160p?)\b""")
private val BACKUP_QUALITY_FHD = Regex("""\b(fhd|1080[pi]?)\b""")
private val BACKUP_QUALITY_HD = Regex("""\b(hd|720p?)\b""")
private val BACKUP_QUALITY_SD = Regex("""\bsd\b""")
/** The quality written in a channel's name ("4K", "FHD", "HD", "SD"), or null. */
internal fun backupQuality(name: String, matchers: ChannelNameMatchers? = null): String? {
    val n = name.lowercase()
    fun contains(pattern: Regex) = matchers?.forText(pattern, n)?.find() ?: pattern.containsMatchIn(n)
    return when {
        contains(BACKUP_QUALITY_4K) -> "4K"
        contains(BACKUP_QUALITY_FHD) -> "FHD"
        contains(BACKUP_QUALITY_HD) || n.contains("ᴴᴰ") -> "HD"
        contains(BACKUP_QUALITY_SD) -> "SD"
        else -> null
    }
}

// Spaces left out, so providers that write it "itv1" and "itv 1" still count as the same channel.
internal fun backupName(name: String): String = normalizeBackupName(name) { pattern, value, replacement ->
    pattern.replace(value, replacement)
}

/** One set of matchers for a background index build. Matchers belong to this worker. */
internal fun backupNameNormalizer(): (String) -> String {
    val matchers = ChannelNameMatchers()
    return { name ->
        normalizeBackupName(name) { pattern, value, replacement ->
            matchers.forText(pattern, value).replaceAll(replacement)
        }
    }
}

private inline fun normalizeBackupName(name: String, replace: (Regex, String, String) -> String): String {
    var s = name.lowercase()
    if (plainStationLabel(s)) return s.replace(" ", "")
    if (':' in s || '|' in s) s = replace(BACKUP_PREFIX, s, "")
    if ('-' in s) s = replace(BACKUP_PREFIX_DASH, s, "")
    if ('[' in s || '(' in s) s = replace(BACKUP_BRACKETS, s, " ")
    if ('.' in s) s = replace(BACKUP_AUDIO, s, " ")
    s = replace(BACKUP_NOISE, s, " ")
    return s.filter { it.isLetterOrDigit() }
}

private val STATION_NOTE = Regex("""[\[(]([^\])]*)[\])]""")

/** The call sign or region in brackets ("FOX (WNYW)" -> "wnyw"), not quality notes like "(HD)". */
internal fun stationNote(name: String): String? =
    STATION_NOTE.findAll(name.lowercase()).map { it.groupValues[1].trim() }
        .firstOrNull { it.isNotBlank() && backupName(it).isNotBlank() }

/** A filtered catalog with zero matches is a real result. An initial empty emission is not. */
internal fun retireGuideSnapshot(
    fromCatalog: Boolean, hasSources: Boolean, loadedOnce: Boolean, hasCatalog: Boolean,
    currentGroup: Boolean,
) = !hasSources || (loadedOnce && !hasCatalog) || (fromCatalog && currentGroup)

