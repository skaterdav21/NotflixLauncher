package com.nuvio.tv.core.player

import com.nuvio.tv.core.debrid.DirectDebridStreamFilter
import com.nuvio.tv.data.local.BadStreamLinks
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.DebridStreamQuality
import com.nuvio.tv.domain.model.DebridStreamResolution
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.livetv.ondemand.OnDemandStreams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Auto-play used to wait its whole time (3 seconds, or up to 30 where set so) for every source, also when the one it would pick had long
 * answered. It stops waiting here as soon as waiting can't bring anything that matters:
 * Best quality has a link that is ready and as sharp as this device shows, and the others had [HEAD_START_MS] to beat
 * it; the first-link and text-match ways have a pick from the source that comes first anyway.
 */
object EarlyAutoPlay {
    /** Quick sources answer within this of each other: the best of them is picked, not the very first. */
    internal const val HEAD_START_MS = 1_500L
    private const val LOOK_EVERY_MS = 200L

    /**
     * Waits until [found] holds a good enough source, at most [timeoutMs]. [found] gives the groups in the order the
     * list shows them, [order] the names of the sources that come first in it.
     */
    suspend fun awaitGoodSource(timeoutMs: Long, settings: PlayerSettings, order: () -> List<String>, found: () -> List<AddonStreams>?) {
        var waited = 0L
        var firstAt = -1L
        var looked: List<AddonStreams>? = null
        while (waited < timeoutMs) {
            val step = minOf(LOOK_EVERY_MS, timeoutMs - waited)
            delay(step)
            waited += step
            val groups = found()?.takeIf { it.isNotEmpty() } ?: continue
            if (firstAt < 0) firstAt = waited
            if (waited - firstAt < HEAD_START_MS || groups === looked) continue
            looked = groups
            val names = order()
            if (withContext(Dispatchers.Default) { goodEnough(groups, names, settings) }) return
        }
    }

    internal fun goodEnough(groups: List<AddonStreams>, order: List<String>, settings: PlayerSettings): Boolean {
        val pick = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = groups.flatMap { it.streams },
            mode = settings.streamAutoPlayMode,
            regexPattern = settings.streamAutoPlayRegex,
            source = settings.streamAutoPlaySource,
            installedAddonNames = order.toSet(),
            selectedAddons = settings.streamAutoPlaySelectedAddons,
            selectedPlugins = settings.streamAutoPlaySelectedPlugins,
            qualityRules = settings.streamQualityRules,
            lowQualityGroups = settings.streamLowQualityGroups
        ) ?: return false
        return when (settings.streamAutoPlayMode) {
            StreamAutoPlayMode.QUALITY_RANK -> isReady(pick) && isBestPicture(pick, settings.streamQualityRules)
            StreamAutoPlayMode.FIRST_STREAM, StreamAutoPlayMode.REGEX_MATCH -> {
                // Everything listed before its source is here too, so nothing can still come in front of it.
                val before = order.indexOf(pick.addonName)
                val here = groups.mapTo(HashSet()) { it.addonName }
                !OnDemandStreams.autoPlayAllowed && before >= 0 && order.take(before).all { it in here } && !isWaiting(pick)
            }
            StreamAutoPlayMode.MANUAL, StreamAutoPlayMode.PRIORITY_LIST -> false
        }
    }

    /** Said to play straight away. A plain link that says nothing can be a "not ready yet" clip: that one waits for better. */
    internal fun isReady(stream: Stream): Boolean {
        if (BadStreamLinks.isBad(stream) || isWaiting(stream)) return false
        return stream.serverTarget != null || stream.clientResolve?.isCached == true ||
            stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED ||
            (stream.getStreamUrl() != null && READY.containsMatchIn(label(stream)))
    }

    /** Its own name says the debrid service doesn't have it yet: opening it plays a "downloading" clip and starts that download. */
    fun saysNotReady(stream: Stream): Boolean =
        stream.clientResolve?.isCached == false || WAITING.containsMatchIn(stream.name.orEmpty())

    private fun isWaiting(stream: Stream): Boolean =
        stream.clientResolve?.isCached == false || WAITING.containsMatchIn(label(stream))

    /** Nothing that comes later can look clearly better on this device. */
    private fun isBestPicture(stream: Stream, rules: DebridStreamPreferences?): Boolean {
        val facts = DirectDebridStreamFilter.factsFor(stream, rules ?: QualityRules.DEFAULT)
        return facts.resolution.value >= sharpestAllowed(rules, DeviceMatchScore.maxComfortableLines()) && facts.quality in GOOD &&
            !QualityRules.isLowQualityGroup(facts.releaseGroup)
    }

    /** The device's own limit, or less where the Quality rules leave the sharper pictures out (no 4K, say). */
    internal fun sharpestAllowed(rules: DebridStreamPreferences?, deviceLines: Int): Int {
        if (rules == null) return deviceLines
        val allowed = DebridStreamResolution.entries.filter {
            it !in rules.excludedResolutions && (rules.requiredResolutions.isEmpty() || it in rules.requiredResolutions)
        }
        return minOf(deviceLines, allowed.maxOfOrNull { it.value } ?: deviceLines)
    }

    private fun label(stream: Stream) = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" ")

    private val GOOD = setOf(DebridStreamQuality.BLURAY_REMUX, DebridStreamQuality.BLURAY, DebridStreamQuality.WEB_DL, DebridStreamQuality.WEBRIP)
    /** How add-ons mark a link the debrid service has: "[RD+]" (Torrentio), a lightning bolt (Comet, MediaFusion), a cloud with lightning (Meteor). */
    private val READY = Regex("""\[\w{2,4}\+]|\u26A1|\x{1F329}""")
    /** And one it still has to download: "[RD download]", a down arrow or an hourglass. */
    private val WAITING = Regex("""\[\w{2,4} download]|\u2B07|\u23F3""", RegexOption.IGNORE_CASE)
}
