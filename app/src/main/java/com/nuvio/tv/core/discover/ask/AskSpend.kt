package com.nuvio.tv.core.discover.ask

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.core.profile.ProfileManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** What a profile has spent on AI today, in millionths of a US dollar, so Discover cannot run up a bill. */
interface AskMeter {
    /**
     * Adds [microUsd] to today's spend and returns true, or returns false and adds nothing when that would pass
     * today's limit. One step, so two requests running at once cannot both slip under the limit.
     */
    fun tryReserve(microUsd: Long): Boolean

    /** Adds to today's spend; a negative amount gives back a reserve that was not charged. */
    fun add(microUsd: Long)
}

/** Keeps each profile's AI spend for the day and its daily limit on this box. */
@Singleton
class AskSpend @Inject constructor(
    @ApplicationContext private val context: Context,
    private val profileManager: dagger.Lazy<ProfileManager>
) {
    private val prefs: SharedPreferences by lazy { context.getSharedPreferences("discover_ai_spend", Context.MODE_PRIVATE) }
    private val lock = Any()

    private fun profile(): Int = profileManager.get().activeProfileId.value

    /** Today's spending limit for this profile in US cents, or null for no limit. */
    var dailyLimitCents: Int?
        get() = limitCents(profile())
        set(value) { prefs.edit().putInt("p${profile()}_limit_cents", value ?: -1).apply() }

    fun spentTodayMicroUsd(): Long = spentToday(profile())

    /**
     * The active profile's meter. It stays with that profile, so a request is settled on the profile that paid for it
     * even if the viewer switches meanwhile.
     */
    val meter: AskMeter get() = meterFor(profile())

    private fun meterFor(id: Int) = object : AskMeter {
        override fun tryReserve(microUsd: Long): Boolean = synchronized(lock) {
            val spent = spentToday(id)
            if (!askWithinLimit(spent, microUsd, limitCents(id))) return false
            write(id, spent + microUsd.coerceAtLeast(0L))
            true
        }

        override fun add(microUsd: Long) = synchronized(lock) {
            write(id, (spentToday(id) + microUsd).coerceAtLeast(0L))
        }
    }

    /** Clears a deleted profile's spend and limit, or everyone's when [id] is null. */
    fun forget(id: Int?) {
        prefs.edit().apply {
            if (id == null) clear() else listOf("day", "micro", "limit_cents").forEach { remove("p${id}_$it") }
        }.apply()
    }

    private fun today(): String = LocalDate.now().toString()

    private fun spentToday(id: Int): Long =
        if (prefs.getString("p${id}_day", null) == today()) prefs.getLong("p${id}_micro", 0L) else 0L

    private fun write(id: Int, microUsd: Long) {
        prefs.edit().putString("p${id}_day", today()).putLong("p${id}_micro", microUsd).apply()
    }

    private fun limitCents(id: Int): Int? = prefs.getInt("p${id}_limit_cents", DEFAULT_LIMIT_CENTS).takeIf { it >= 0 }

    companion object {
        const val DEFAULT_LIMIT_CENTS = 100

        /** The limits a viewer can pick; null is no limit. */
        val LIMIT_CHOICES_CENTS: List<Int?> = listOf(25, 50, 100, 200, 500, 1000, 2000, null)
    }
}

/** Whether spending [nextMicroUsd] more keeps today's total within [limitCents]; null means no limit. */
internal fun askWithinLimit(spentMicroUsd: Long, nextMicroUsd: Long, limitCents: Int?): Boolean =
    limitCents == null || spentMicroUsd + nextMicroUsd <= limitCents * 10_000L

/** Price per token in millionths of a US dollar (input, output), the same as US$ per million tokens. */
internal fun askMicroUsdPerToken(model: String): Pair<Double, Double> {
    val name = model.substringAfterLast('/').lowercase()
    return when {
        name.startsWith("gpt-6-luna") -> 0.10 to 0.50
        name.startsWith("gpt-6.1-terra") -> 1.0 to 5.0
        name.startsWith("claude-sonnet") -> 2.0 to 10.0
        name.startsWith("claude-haiku") -> 0.10 to 0.50
        name.startsWith("gemini-3.1-flash-lite") -> 0.25 to 1.50
        name.startsWith("gemini") -> 0.30 to 2.50
        name.startsWith("gpt-oss-120b") -> 0.33 to 0.71
        else -> 2.0 to 10.0
    }
}

private val json = Json { ignoreUnknownKeys = true }

/**
 * What a finished reply cost: the price the service states, else its token counts at the model's price.
 * A request the service turned away costs nothing; null when a reply gives neither.
 */
internal fun askReplyCostMicroUsd(config: AskConfig, model: String, response: AskHttpResponse): Long? {
    if (response.code !in 200..299) return 0L
    val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
    reportedCost(config, root)?.let { return it }
    val (inputTokens, outputTokens) = usage(config, root) ?: return null
    val (input, output) = askMicroUsdPerToken(model)
    return Math.round(inputTokens * input + outputTokens * output)
}

/** OpenRouter gives each reply's price in US dollars. */
private fun reportedCost(config: AskConfig, root: JsonObject): Long? {
    if (config.provider != AskProvider.OPENROUTER) return null
    val usd = ((root["usage"] as? JsonObject)?.get("cost") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: return null
    return if (usd.isFinite() && usd >= 0.0) Math.round(usd * 1_000_000) else null
}

/** The input and output tokens a reply used; thinking tokens are billed as output. */
private fun usage(config: AskConfig, root: JsonObject): Pair<Long, Long>? {
    fun JsonObject.long(name: String): Long? = (this[name] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
    val used = root[if (config.provider.format == AskFormat.GEMINI) "usageMetadata" else "usage"] as? JsonObject ?: return null
    return when (config.provider.format) {
        AskFormat.OPENAI -> (used.long("prompt_tokens") ?: return null) to (used.long("completion_tokens") ?: 0L)
        AskFormat.CLAUDE -> {
            val input = used.long("input_tokens") ?: return null
            input + (used.long("cache_creation_input_tokens") ?: 0L) + (used.long("cache_read_input_tokens") ?: 0L) to
                (used.long("output_tokens") ?: 0L)
        }
        AskFormat.GEMINI -> (used.long("promptTokenCount") ?: return null) to
            ((used.long("candidatesTokenCount") ?: 0L) + (used.long("thoughtsTokenCount") ?: 0L))
    }
}
