package com.nuvio.tv.mobile

import androidx.annotation.StringRes

/**
 * Hints written for a remote ("OK: game info", "Hold OK on a show") read wrong on a phone. These
 * pick the phone's wording; a TV (the launcher) is unchanged.
 */

/** [touch] (the same hint worded for taps: "Tap", "Press and hold") on a phone, else [tv]. */
@StringRes
fun touchHint(@StringRes tv: Int, @StringRes touch: Int): Int = if (MobileMode.phoneDevice || MobileMode.scaffoldShown) touch else tv

/** False on a phone: a hint that only explains remote keys (◀ ▶, Back) is left out there. */
val keyHintsShown: Boolean get() = !MobileMode.phoneDevice && !MobileMode.scaffoldShown

private val SENTENCE_END = Regex("(?<=[.!?।])\\s+|(?<=[。！？])")

/** A description that says what something is, then which remote keys to press: on a phone only the first sentence. */
fun touchDescription(text: String): String = if (keyHintsShown) text else firstSentence(text)

internal fun firstSentence(text: String): String = text.split(SENTENCE_END, limit = 2).first().trim()

/** [text] without its first sentence, which a phone words differently. */
internal fun afterFirstSentence(text: String): String = text.split(SENTENCE_END, limit = 2).getOrElse(1) { "" }.trim()
