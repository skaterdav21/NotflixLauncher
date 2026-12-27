package com.nuvio.tv.core.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Stream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Finds the best source that works in a list where many don't: add-ons often list mirrors of a video that is long gone.
 * Checks [AT_ONCE] links at a time in the order they would be picked, and rests the dead ones ([SourceHealth]). When a
 * site's or an add-on's links turn out dead, the others come before the rest of its mirrors. Dead links never use up a
 * try; only [MAX_LINKS] and [BUDGET_MS] end the search.
 */
internal object LinkSweep {
    const val AT_ONCE = 6
    const val MAX_LINKS = 90
    const val BUDGET_MS = 25_000L
    private const val DEAD_BEFORE_OTHERS = 2
    private const val TAG = "LinkSweep"

    /** The first of [ordered] that isn't dead, or null when none was found. */
    suspend fun firstAlive(
        ordered: List<Stream>, now: () -> Long = SystemClock::elapsedRealtime, isDead: suspend (Stream) -> Boolean
    ): Stream? {
        val began = now()
        var left = ordered
        var checked = 0
        val deadAt = HashMap<String, Int>()
        val aliveAt = HashSet<String>()
        while (left.isNotEmpty() && checked < MAX_LINKS && now() - began < BUDGET_MS) {
            val batch = left.take(AT_ONCE)
            val dead = coroutineScope { batch.map { async { isDead(it) } }.awaitAll() }
            checked += batch.size
            batch.forEachIndexed { i, stream ->
                if (dead[i]) {
                    SourceHealth.rest(stream)
                    places(stream).forEach { deadAt[it] = (deadAt[it] ?: 0) + 1 }
                } else aliveAt += places(stream)
            }
            val alive = dead.indexOf(false)
            if (alive >= 0) {
                if (checked > batch.size || alive > 0) Log.i(TAG, "found a working one after ${checked - batch.size + alive} dead")
                return batch[alive]
            }
            left = left.drop(AT_ONCE).sortedBy { stream ->
                places(stream).count { (deadAt[it] ?: 0) >= DEAD_BEFORE_OTHERS && it !in aliveAt }
            }
        }
        Log.i(TAG, "none of $checked works")
        return null
    }

    /** Where a link comes from: its add-on and its site. */
    private fun places(stream: Stream): List<String> = listOfNotNull(
        "addon:${stream.addonName}",
        stream.getStreamUrl()?.let { runCatching { Uri.parse(it).host }.getOrNull() }?.let { "site:$it" }
    )

    /** Every source automatic selection could pick, best first. Resting ones are left out. */
    fun pickOrder(streams: List<Stream>, settings: PlayerSettings, installedAddonNames: Set<String>): List<Stream> {
        // With manual selection there is no automatic pick to follow, so the best quality leads.
        val mode = settings.streamAutoPlayMode.takeIf { it != StreamAutoPlayMode.MANUAL } ?: StreamAutoPlayMode.QUALITY_RANK
        fun pick(from: List<Stream>, how: StreamAutoPlayMode) = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = from, mode = how, regexPattern = settings.streamAutoPlayRegex, source = settings.streamAutoPlaySource,
            installedAddonNames = installedAddonNames, selectedAddons = settings.streamAutoPlaySelectedAddons,
            selectedPlugins = settings.streamAutoPlaySelectedPlugins, qualityRules = settings.streamQualityRules,
            lowQualityGroups = settings.streamLowQualityGroups
        )
        val pool = streams.filterNot(SourceHealth::isResting)
        val first = pick(pool, mode) ?: return emptyList()
        // Ranked once; asked one by one, the selection only says whether a source may be picked at all.
        val single = if (mode == StreamAutoPlayMode.QUALITY_RANK) StreamAutoPlayMode.FIRST_STREAM else mode
        val ordered = if (mode == StreamAutoPlayMode.QUALITY_RANK)
            StreamQualityRank.rank(pool, settings.streamQualityRules, settings.streamLowQualityGroups) else pool
        return listOf(first) + ordered.filter { it !== first && pick(listOf(it), single) != null }
    }
}
