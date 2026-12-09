package com.nuvio.tv.core.player

import com.nuvio.tv.core.debrid.DirectDebridStreamFilter
import com.nuvio.tv.domain.model.DebridStreamEncode
import com.nuvio.tv.domain.model.DebridStreamResolution
import com.nuvio.tv.domain.model.DebridStreamVisualTag
import com.nuvio.tv.domain.model.Stream

/** Where a link comes from: any link, one from a debrid service, or a plain HTTP link. */
enum class StreamSourceKind { ANY, DEBRID, HTTP }

/** Resolution buckets offered in the Filters sheet. */
enum class StreamResolutionBucket(private val picks: Set<DebridStreamResolution>) {
    UHD_4K(setOf(DebridStreamResolution.P2160)),
    QHD_1440(setOf(DebridStreamResolution.P1440)),
    FHD_1080(setOf(DebridStreamResolution.P1080)),
    HD_720(setOf(DebridStreamResolution.P720)),
    SD(setOf(DebridStreamResolution.P576, DebridStreamResolution.P480, DebridStreamResolution.P360));

    fun matches(resolution: DebridStreamResolution): Boolean = resolution in picks
}

/** HDR formats offered in the Filters sheet. A link can match more than one of them. */
enum class StreamHdrKind(private val tags: Set<DebridStreamVisualTag>) {
    DOLBY_VISION(setOf(DebridStreamVisualTag.DV, DebridStreamVisualTag.DV_ONLY, DebridStreamVisualTag.HDR_DV)),
    HDR10(setOf(DebridStreamVisualTag.HDR10, DebridStreamVisualTag.HDR10_PLUS, DebridStreamVisualTag.HDR, DebridStreamVisualTag.HDR_ONLY)),
    HLG(setOf(DebridStreamVisualTag.HLG)),
    SDR(emptySet());

    fun matches(visualTags: Collection<DebridStreamVisualTag>): Boolean = when (this) {
        SDR -> visualTags.none { it in ANY_HDR_TAGS }
        else -> visualTags.any { it in tags }
    }
}

private val ANY_HDR_TAGS = setOf(
    DebridStreamVisualTag.DV,
    DebridStreamVisualTag.DV_ONLY,
    DebridStreamVisualTag.HDR_DV,
    DebridStreamVisualTag.HDR10,
    DebridStreamVisualTag.HDR10_PLUS,
    DebridStreamVisualTag.HDR,
    DebridStreamVisualTag.HDR_ONLY,
    DebridStreamVisualTag.HLG
)

/**
 * Largest file the Filters sheet lets through, in decimal gigabytes. A link above the cap is left out.
 * A link whose size the service doesn't report is kept, since there's nothing to compare.
 */
enum class StreamSizeLimit(val gb: Int) {
    GB_5(5),
    GB_10(10),
    GB_20(20),
    GB_40(40);

    val bytes: Long get() = gb * 1_000_000_000L
}

/** The file size the addon or debrid service reports for a link, in bytes, or null when it doesn't. */
internal fun Stream.sizeBytes(): Long? =
    behaviorHints?.videoSize
        ?: clientResolve?.stream?.raw?.size
        ?: clientResolve?.stream?.raw?.folderSize

/**
 * What the Filters button on the stream screen keeps: source, file size, resolution, HDR, codec and "debrid first".
 * Groups combine with AND; inside a group (several resolutions, several HDR formats, several codecs)
 * a link needs to match one of the picked values. An empty group lets everything through.
 */
data class StreamListFilters(
    val source: StreamSourceKind = StreamSourceKind.ANY,
    val resolutions: Set<StreamResolutionBucket> = emptySet(),
    val hdr: Set<StreamHdrKind> = emptySet(),
    val codecs: Set<DebridStreamEncode> = emptySet(),
    val debridFirst: Boolean = false,
    val sizeLimit: StreamSizeLimit? = null
) {
    /** How many groups are in use. The Filters icon shows it. */
    val activeCount: Int
        get() = listOf(
            source != StreamSourceKind.ANY,
            resolutions.isNotEmpty(),
            hdr.isNotEmpty(),
            codecs.isNotEmpty(),
            debridFirst,
            sizeLimit != null
        ).count { it }

    val isActive: Boolean get() = activeCount > 0

    /** True when [matches] reads each link's stream details (resolution, HDR, codec), which are costly to work out. */
    fun needsStreamFacts(): Boolean = resolutions.isNotEmpty() || hdr.isNotEmpty() || codecs.isNotEmpty()

    /** Whether a link stays in the list. */
    fun matches(stream: Stream): Boolean {
        val debrid = stream.isDebridSource()
        when (source) {
            StreamSourceKind.ANY -> Unit
            StreamSourceKind.DEBRID -> if (!debrid) return false
            StreamSourceKind.HTTP -> if (debrid || stream.getStreamUrl() == null) return false
        }
        if (sizeLimit != null) {
            val bytes = stream.sizeBytes()
            if (bytes != null && bytes > sizeLimit.bytes) return false
        }
        if (resolutions.isEmpty() && hdr.isEmpty() && codecs.isEmpty()) return true
        val facts = DirectDebridStreamFilter.factsFor(stream, QualityRules.DEFAULT)
        if (resolutions.isNotEmpty() && resolutions.none { it.matches(facts.resolution) }) return false
        if (hdr.isNotEmpty() && hdr.none { it.matches(facts.visualTags) }) return false
        if (codecs.isNotEmpty() && facts.encode !in codecs) return false
        return true
    }

    /** With "Debrid first" on, cached debrid links go above the rest. The order inside each group is kept. */
    fun prioritize(streams: List<Stream>): List<Stream> =
        if (!debridFirst) streams else streams.sortedBy { if (it.isDebridSource()) 0 else 1 }

    /** Saved form, one line: "source=DEBRID;res=UHD_4K,FHD_1080;hdr=;codec=HEVC;debridFirst=true;size=GB_20". */
    fun encode(): String = listOf(
        "source=${source.name}",
        "res=${resolutions.joinToString(",") { it.name }}",
        "hdr=${hdr.joinToString(",") { it.name }}",
        "codec=${codecs.joinToString(",") { it.name }}",
        "debridFirst=$debridFirst",
        "size=${sizeLimit?.name.orEmpty()}"
    ).joinToString(";")

    companion object {
        /** Reads the saved form. Anything unreadable gives the defaults. */
        fun decode(raw: String?): StreamListFilters {
            if (raw.isNullOrBlank()) return StreamListFilters()
            return runCatching {
                val fields = raw.split(';').mapNotNull { part ->
                    part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
                }.toMap()
                StreamListFilters(
                    source = StreamSourceKind.entries.firstOrNull { it.name == fields["source"] } ?: StreamSourceKind.ANY,
                    resolutions = namesOf(fields["res"], StreamResolutionBucket.entries),
                    hdr = namesOf(fields["hdr"], StreamHdrKind.entries),
                    codecs = namesOf(fields["codec"], DebridStreamEncode.entries),
                    debridFirst = fields["debridFirst"] == "true",
                    sizeLimit = StreamSizeLimit.entries.firstOrNull { it.name == fields["size"] }
                )
            }.getOrDefault(StreamListFilters())
        }

        private fun <T : Enum<T>> namesOf(value: String?, all: List<T>): Set<T> =
            value.orEmpty().split(',').mapNotNull { name -> all.firstOrNull { it.name == name } }.toSet()
    }
}

/** Debrid means a link a debrid service serves or resolves. A plain torrent that needs a local debrid resolve counts too. */
internal fun Stream.isDebridSource(): Boolean =
    clientResolve?.type?.equals("debrid", ignoreCase = true) == true || isDirectDebrid() || needsLocalDebridResolve()
