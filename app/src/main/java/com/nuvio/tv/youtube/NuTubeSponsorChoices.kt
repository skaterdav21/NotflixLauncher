package com.nuvio.tv.youtube

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R

/**
 * SponsorBlock choices beyond what to skip: which kinds of segment ask before skipping (the rest skip by
 * themselves), and whether a video's Highlight (the part most viewers jump to) is offered at the start.
 */
object NuTubeSponsorChoices {
    private const val PREFS = "nutube_sponsor_choices"
    private const val KEY_ASK = "ask_categories"
    private const val KEY_HIGHLIGHT = "offer_highlight"

    /** SponsorBlock's name for a video's highlight: one point in the video, not a part to skip. */
    const val HIGHLIGHT = "poi_highlight"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The kinds of segment that ask first. Before this list existed there was one "ask before skipping" switch,
     * so a TV that had it on starts with every kind asking.
     */
    fun askCategories(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ASK, null)?.toSet()
            ?: if (YouTubeSettings.sponsorAsk(context)) YouTubeSettings.sponsorCategories.map { it.first }.toSet() else emptySet()

    fun setAskCategories(context: Context, categories: Set<String>) =
        prefs(context).edit().putStringSet(KEY_ASK, categories).apply()

    fun offerHighlight(context: Context) = prefs(context).getBoolean(KEY_HIGHLIGHT, true)
    fun setOfferHighlight(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_HIGHLIGHT, on).apply()

    /** The name a segment kind is shown by, in the skip card and the notice. */
    @StringRes
    fun labelRes(category: String): Int = when (category) {
        "sponsor" -> R.string.nutube_sb_sponsor
        "selfpromo" -> R.string.nutube_sb_selfpromo
        "interaction" -> R.string.nutube_sb_interaction
        "intro" -> R.string.nutube_sb_intro
        "outro" -> R.string.nutube_sb_outro
        "preview" -> R.string.nutube_sb_preview
        "music_offtopic" -> R.string.nutube_sb_music_offtopic
        "filler" -> R.string.nutube_sb_filler
        HIGHLIGHT -> R.string.nutube_sb_highlight
        else -> R.string.nutube_sb_segment
    }
}

/**
 * The number alone from a subscriber count: YouTube sends "1.99M" for some videos and "1.99M subscribers" for others,
 * and the player adds the word itself. Null when there's no number.
 */
fun subscriberCountOnly(raw: String): String? {
    Regex("([\\d.,]+\\s*[KMBkmb]?)\\s*subscribers?", RegexOption.IGNORE_CASE).find(raw)?.let { return it.groupValues[1].trim() }
    val plain = raw.trim()
    return plain.takeIf { it.isNotEmpty() && it.first().isDigit() && it.length <= 12 }
}
