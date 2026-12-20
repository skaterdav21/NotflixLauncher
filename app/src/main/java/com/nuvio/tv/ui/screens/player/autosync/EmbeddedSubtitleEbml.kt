package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.EbmlElement
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.MatroskaSubtitleTrack

internal inline fun EmbeddedSubtitleTimelineLoader.forEachEbmlChild(
    bytes: ByteArray,
    start: Int,
    end: Int,
    maxCount: Int = Int.MAX_VALUE,
    onElement: (id: Long, dataStart: Int, dataEnd: Int) -> Unit,
) {
    var pos = start
    var count = 0
    while (pos < end && count++ < maxCount) {
        val idLen = vintLengthInt(bytes[pos].toInt() and 0xFF)
        if (idLen <= 0 || idLen > 4 || pos + idLen >= end) break
        val id = readRawId(bytes, pos, idLen)
        val sizeOff = pos + idLen
        val sizeLen = vintLengthInt(bytes[sizeOff].toInt() and 0xFF)
        if (sizeLen <= 0 || sizeLen > 8 || sizeOff + sizeLen > end) break
        val size = readVintSize(bytes, sizeOff, sizeLen)
        if (size < 0L || size > Int.MAX_VALUE) break
        val dataStart = sizeOff + sizeLen
        val elemEndLong = dataStart.toLong() + size
        if (elemEndLong > end.toLong()) break
        val elemEnd = elemEndLong.toInt()
        if (elemEnd <= pos) break
        pos = elemEnd
        onElement(id, dataStart, elemEnd)
    }
}
internal fun EmbeddedSubtitleTimelineLoader.vintLengthInt(firstByte: Int): Int {
    if (firstByte == 0) return 0
    return Integer.numberOfLeadingZeros(firstByte) - 23
}
internal fun EmbeddedSubtitleTimelineLoader.readRawId(bytes: ByteArray, offset: Int, idLength: Int): Long {
    var id = 0L
    for (i in 0 until idLength) {
        id = (id shl 8) or (bytes[offset + i].toLong() and 0xFFL)
    }
    return id
}
internal fun EmbeddedSubtitleTimelineLoader.readVintSize(bytes: ByteArray, offset: Int, sizeLength: Int): Long {
    val markerMask = 1 shl (8 - sizeLength)
    var sizeValue = (bytes[offset].toInt() and (markerMask - 1)).toLong()
    for (i in 1 until sizeLength) {
        sizeValue = (sizeValue shl 8) or (bytes[offset + i].toLong() and 0xFFL)
    }
    val unknownValue = (1L shl (7 * sizeLength)) - 1L
    return if (sizeValue == unknownValue) -1L else sizeValue
}
internal fun EmbeddedSubtitleTimelineLoader.readUnsignedInline(bytes: ByteArray, offset: Int, size: Int): Long {
    if (size == 0) return if (offset in 0..bytes.size) 0L else -1L
    if (size !in 1..8 || offset + size > bytes.size) return -1L
    var value = 0L
    for (i in offset until offset + size) {
        value = (value shl 8) or (bytes[i].toLong() and 0xFFL)
    }
    return value
}
internal fun EmbeddedSubtitleTimelineLoader.buildFallbackTrackLabel(track: MatroskaSubtitleTrack): String {
    val language = track.languageIetf?.takeIf { it.isNotBlank() }
        ?: track.language?.takeIf { it.isNotBlank() }
        ?: "Subtitle"
    val suffix = when {
        track.commentary -> " [Commentary]"
        track.forced -> " [Forced]"
        track.hearingImpaired -> " [SDH]"
        else -> " [Full]"
    }
    return language + suffix
}
internal fun EmbeddedSubtitleTimelineLoader.ticksToMs(ticks: Long, timestampScaleNs: Long): Long? {
    if (ticks < 0L || timestampScaleNs <= 0L) return null
    if (ticks > Long.MAX_VALUE / timestampScaleNs) {
        return ((ticks.toDouble() * timestampScaleNs.toDouble()) / 1_000_000.0)
            .takeIf { it.isFinite() && it >= 0.0 && it <= Long.MAX_VALUE.toDouble() }
            ?.toLong()
    }
    return ticks * timestampScaleNs / 1_000_000L
}
internal fun EmbeddedSubtitleTimelineLoader.findElementIdOffsets(bytes: ByteArray, id: Long): List<Int> {
    val idBytes = elementIdBytes(id)
    if (idBytes.isEmpty() || bytes.size < idBytes.size) return emptyList()
    val result = mutableListOf<Int>()
    outer@ for (index in 0..bytes.size - idBytes.size) {
        for (offset in idBytes.indices) {
            if (bytes[index + offset] != idBytes[offset]) continue@outer
        }
        val parsed = readElement(bytes, index, bytes.size)
        if (parsed?.id == id && parsed.size != null) result += index
    }
    return result
}
internal fun EmbeddedSubtitleTimelineLoader.elementIdBytes(id: Long): ByteArray {
    var length = 1
    while (length < 8 && id >= (1L shl (length * 8))) length++
    return ByteArray(length) { index ->
        ((id shr ((length - index - 1) * 8)) and 0xFF).toByte()
    }
}
internal fun EmbeddedSubtitleTimelineLoader.forEachChild(
    bytes: ByteArray,
    start: Int,
    endExclusive: Int,
    action: (EbmlElement) -> Unit,
) {
    var position = start
    var count = 0
    while (position < endExclusive && count++ < 1_000_000) {
        val child = readElement(bytes, position, endExclusive) ?: break
        val end = child.endWithin(endExclusive) ?: break
        action(child)
        if (end <= position) break
        position = end
    }
}
internal fun EmbeddedSubtitleTimelineLoader.readElement(bytes: ByteArray, offset: Int, limit: Int): EbmlElement? {
    if (offset < 0 || offset >= limit || limit > bytes.size) return null
    val idLength = vintLength(bytes[offset].toInt() and 0xFF) ?: return null
    if (idLength > 4 || offset + idLength >= limit) return null

    var id = 0L
    for (index in 0 until idLength) {
        id = (id shl 8) or (bytes[offset + index].toLong() and 0xFFL)
    }

    val sizeOffset = offset + idLength
    val sizeLength = vintLength(bytes[sizeOffset].toInt() and 0xFF) ?: return null
    if (sizeLength > 8 || sizeOffset + sizeLength > limit) return null
    val markerMask = 1 shl (8 - sizeLength)
    var sizeValue = (bytes[sizeOffset].toInt() and (markerMask - 1)).toLong()
    for (index in 1 until sizeLength) {
        sizeValue = (sizeValue shl 8) or (bytes[sizeOffset + index].toLong() and 0xFFL)
    }
    val unknownValue = (1L shl (7 * sizeLength)) - 1L
    val size = if (sizeValue == unknownValue) null else sizeValue
    val dataStart = sizeOffset + sizeLength
    return EbmlElement(
        id = id,
        size = size,
        headerStart = offset,
        dataStart = dataStart,
        headerSize = dataStart - offset,
    )
}
internal fun EmbeddedSubtitleTimelineLoader.vintLength(firstByte: Int): Int? {
    if (firstByte == 0) return null
    var mask = 0x80
    var length = 1
    while ((firstByte and mask) == 0) {
        mask = mask ushr 1
        length++
        if (length > 8) return null
    }
    return length
}
internal fun EmbeddedSubtitleTimelineLoader.readUnsigned(bytes: ByteArray, element: EbmlElement): Long? {
    val size = element.size ?: return null
    if (size == 0L) return if (element.dataStart in 0..bytes.size) 0L else null
    if (size !in 1L..8L) return null
    val end = element.dataStart + size.toInt()
    if (end > bytes.size) return null
    var value = 0L
    for (index in element.dataStart until end) {
        value = (value shl 8) or (bytes[index].toLong() and 0xFFL)
    }
    return value
}
internal fun EmbeddedSubtitleTimelineLoader.readBinaryId(bytes: ByteArray, element: EbmlElement): Long? {
    val size = element.size ?: return null
    if (size !in 1L..4L) return null
    val end = element.dataStart + size.toInt()
    if (end > bytes.size) return null
    var value = 0L
    for (index in element.dataStart until end) {
        value = (value shl 8) or (bytes[index].toLong() and 0xFFL)
    }
    return value
}
internal fun EmbeddedSubtitleTimelineLoader.readUtf8(bytes: ByteArray, element: EbmlElement): String? {
    val size = element.size ?: return null
    if (size < 0L || size > Int.MAX_VALUE) return null
    val end = element.dataStart + size.toInt()
    if (end > bytes.size) return null
    return bytes.copyOfRange(element.dataStart, end)
        .toString(Charsets.UTF_8)
        .trimEnd('\u0000')
}
