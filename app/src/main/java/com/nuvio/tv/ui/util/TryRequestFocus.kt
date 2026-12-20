package com.nuvio.tv.ui.util

import androidx.compose.ui.focus.FocusRequester

/**
 * Asks for focus and says whether it was taken.
 *
 * Since Compose 1.8, `requestFocus()` answers false when nothing could take focus (the item isn't laid out yet,
 * or isn't focusable) instead of always throwing. `runCatching { requestFocus() }.isSuccess` therefore counts a
 * refused request as success, and retry loops built on it stop after the first try, leaving nothing focused
 * (seen on the setup wizard's last page, Dec 13). This counts both a throw and a false as "not focused".
 */
fun FocusRequester.tryRequestFocus(): Boolean = runCatching { requestFocus() }.getOrDefault(false)
