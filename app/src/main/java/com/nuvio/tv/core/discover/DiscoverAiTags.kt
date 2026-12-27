package com.nuvio.tv.core.discover

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.discover.ask.ASK_MAX_TITLES
import com.nuvio.tv.core.discover.ask.AskCandidate
import com.nuvio.tv.core.discover.ask.AskService
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "DiscoverAiTags"
private const val TAGS_FILE = "discover/ai_tags.json"
/** Kept well under TMDB's six months, like every other title fact. */
internal const val DISCOVER_AI_TAGS_MAX_AGE_MS = 150L * 24 * 60 * 60 * 1000
private const val RETRY_AFTER_MS = 24L * 60 * 60 * 1000
private const val ROUND_EVERY_MS = 24L * 60 * 60 * 1000
private const val TAGS_KEEP = 4000
private const val WAITING_KEEP = 400
/** No more than one answer keeps, so no title in a batch is wrongly marked as unknown. */
internal const val DISCOVER_AI_TAG_BATCH = ASK_MAX_TITLES
private const val BATCHES_PER_RUN = 10
private const val PAUSE_MS = 3_000L
private const val FEW_KEYWORDS = 5
/** AI tags have no TMDB keyword behind them, so they never start a keyword search. */
internal const val DISCOVER_AI_TAG_ID = -1

/** Facts, not opinions the AI might invent: places in the list stay, franchise words do not. */
private val NOT_TAGS = setOf("prequel", "reboot", "marvel cinematic universe (mcu)")

@JsonClass(generateAdapter = true)
data class DiscoverAiTagEntry(val tags: List<String> = emptyList(), val taggedAt: Long = 0L)

@JsonClass(generateAdapter = true)
data class DiscoverAiTagWaiting(val key: String, val name: String, val year: Int? = null, val series: Boolean = false, val language: String? = null)

@JsonClass(generateAdapter = true)
data class DiscoverAiTagState(
    val titles: Map<String, DiscoverAiTagEntry> = emptyMap(),
    val waiting: List<DiscoverAiTagWaiting> = emptyList(),
    val failedAt: Long = 0L,
    val roundAt: Long = 0L
)

/** At most one round a day, and a day's rest after a failed call; a clock moved back counts as due. */
internal fun discoverTagRoundDue(state: DiscoverAiTagState, now: Long): Boolean =
    state.waiting.isNotEmpty() && now - state.failedAt !in 0 until RETRY_AFTER_MS && now - state.roundAt !in 0 until ROUND_EVERY_MS

/** The titles with their tags while AI sorting is on with a key; otherwise exactly as they were. */
internal fun discoverTitlesWithTags(
    titles: Map<String, DiscoverTasteTitle>,
    tagged: Map<String, DiscoverAiTagEntry>,
    on: Boolean,
    now: Long
): Map<String, DiscoverTasteTitle> =
    if (!on || tagged.isEmpty()) titles else titles.mapValues { (_, title) -> title.discoverWithTags(tagged[title.contentId], now) }

/** A title with too few keywords of its own for the score to read. */
internal fun DiscoverTasteTitle.discoverNeedsTags(): Boolean = !name.isNullOrBlank() && usefulKeywords().size < FEW_KEYWORDS

internal fun discoverTagsFresh(entry: DiscoverAiTagEntry?, now: Long): Boolean =
    entry != null && now - entry.taggedAt in 0 until DISCOVER_AI_TAGS_MAX_AGE_MS

/** The title with its AI tags added as keywords, for as long as they are fresh and it still has too few of its own. */
internal fun DiscoverTasteTitle.discoverWithTags(entry: DiscoverAiTagEntry?, now: Long): DiscoverTasteTitle {
    if (entry == null || entry.tags.isEmpty() || !discoverTagsFresh(entry, now) || !discoverNeedsTags()) return this
    val own = keywords.map { it.name }.toSet()
    return copy(keywords = keywords + entry.tags.filter { it !in own }.map { DiscoverKeyword(DISCOVER_AI_TAG_ID, it) })
}

/** Titles still to tag: new ones first, none twice, none already tagged, the list kept short. */
internal fun discoverTagQueue(
    waiting: List<DiscoverAiTagWaiting>,
    found: List<DiscoverAiTagWaiting>,
    tagged: Map<String, DiscoverAiTagEntry>,
    now: Long
): List<DiscoverAiTagWaiting> = (found + waiting).distinctBy { it.key }.filterNot { discoverTagsFresh(tagged[it.key], now) }.take(WAITING_KEEP)

/** The tag list: the reviewed keywords Nuvio can already name in every language. */
internal fun discoverTagList(keywords: Collection<String>): List<String> = keywords.map { it.trim().lowercase() }
    .filter { it.isNotBlank() && it !in NOT_TAGS && it !in SKIP_KEYWORDS }.distinct().sorted()

/**
 * Tags from the viewer's own AI for titles with few TMDB keywords, mostly titles from outside the English-speaking
 * world. They describe the title, not the viewer, so one copy serves every profile on the box.
 */
@Singleton
class DiscoverAiTags @Inject constructor(
    @ApplicationContext private val context: Context,
    private val moodAi: DiscoverMoodAiStore,
    private val service: dagger.Lazy<AskService>
) {
    private val adapter = Moshi.Builder().build().adapter(DiscoverAiTagState::class.java)
    @Volatile private var cached: DiscoverAiTagState? = null

    private fun file() = File(context.filesDir, TAGS_FILE)

    @Synchronized
    fun read(): DiscoverAiTagState = cached ?: (runCatching { adapter.fromJson(file().readText()) }.getOrNull() ?: DiscoverAiTagState())
        .also { cached = it }

    @Synchronized
    private fun write(state: DiscoverAiTagState) {
        val kept = state.copy(titles = state.titles.entries.sortedByDescending { it.value.taggedAt }.take(TAGS_KEEP).associate { it.key to it.value })
        cached = kept
        runCatching {
            val target = file().apply { parentFile?.mkdirs() }
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeText(adapter.toJson(kept))
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
        }
    }

    /** The titles with their tags; unchanged when AI sorting is off or no key is left. */
    fun withTags(titles: Map<String, DiscoverTasteTitle>, now: Long): Map<String, DiscoverTasteTitle> {
        val on = moodAi.isOn()
        return discoverTitlesWithTags(titles, if (on) read().titles else emptyMap(), on, now)
    }

    /** Remembers titles that need tags, for the next background round. Nothing is sent from here. */
    fun note(titles: Collection<DiscoverTasteTitle>, series: (DiscoverTasteTitle) -> Boolean, now: Long) {
        if (!moodAi.isOn()) return
        val found = titles.filter { it.discoverNeedsTags() }.map { title ->
            DiscoverAiTagWaiting(title.contentId, title.name.orEmpty(), title.released?.take(4)?.toIntOrNull(), series(title), title.language)
        }
        if (found.isEmpty()) return
        synchronized(this) {
            val state = read()
            val queue = discoverTagQueue(state.waiting, found, state.titles, now)
            if (queue != state.waiting) write(state.copy(waiting = queue))
        }
    }

    /** A few batches at a time in the background, with a pause between calls; a failure waits a day. */
    suspend fun runIfDue(now: Long = System.currentTimeMillis()) {
        try {
            withContext(Dispatchers.IO) { tagWaiting(now) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w(TAG, "Titles not tagged: ${error.javaClass.simpleName}")
        }
    }

    private suspend fun tagWaiting(now: Long) {
        if (!moodAi.isOn()) return
        val start = read()
        if (!discoverTagRoundDue(start, now)) return
        synchronized(this) { write(read().copy(roundAt = now)) }
        val tags = discoverTagList(DiscoverKeywordNames.of(context).keywords())
        if (tags.isEmpty()) return
        for (batch in start.waiting.chunked(DISCOVER_AI_TAG_BATCH).take(BATCHES_PER_RUN)) {
            val answer = service.get().tagTitles(batch.map { AskCandidate(it.key, it.name, it.year, it.series, it.language) }, tags)
            synchronized(this) {
                val state = read()
                if (answer == null) {
                    write(state.copy(failedAt = now))
                } else {
                    val done = batch.associate { it.key to DiscoverAiTagEntry(answer[it.key].orEmpty(), now) }
                    write(state.copy(titles = state.titles + done, waiting = state.waiting.filterNot { it.key in done }, failedAt = 0L))
                    Log.i(TAG, "Tagged ${answer.size} of ${batch.size} titles")
                }
            }
            if (answer == null) return
            delay(PAUSE_MS)
        }
    }
}
