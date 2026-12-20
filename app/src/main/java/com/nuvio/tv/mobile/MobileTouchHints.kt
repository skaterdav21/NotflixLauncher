package com.nuvio.tv.mobile

import androidx.annotation.StringRes

/**
 * Hints written for a remote ("OK: game info", "Hold OK on a show") read wrong on a phone. These
 * pick the phone's wording; a TV (the launcher) is unchanged.
 */

/** [touch] (the same hint worded for taps: "Tap", "Press and hold") on a phone, else [tv]. */
@StringRes
fun touchHint(@StringRes tv: Int, @StringRes touch: Int): Int = if (MobileMode.scaffoldShown) touch else tv

/** False on a phone: a hint that only explains remote keys (◀ ▶, Back) is left out there. */
val keyHintsShown: Boolean get() = !MobileMode.scaffoldShown
