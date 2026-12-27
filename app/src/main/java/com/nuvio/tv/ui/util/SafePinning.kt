package com.nuvio.tv.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer

/**
 * A list item's [PinnableContainer] that shrugs when the item is already gone.
 *
 * A highlighted card asks its list item to stay on screen (to be "pinned"). Moving fast up and down Home, the highlight
 * can land on a card whose item the list threw away a moment before, and Compose then throws "Pin should not be called
 * on an already disposed item" out of the key press, closing the app. There is nothing left to keep, so nothing is kept.
 */
internal class SafePinnableContainer(private val item: PinnableContainer) : PinnableContainer {
    override fun pin(): PinnableContainer.PinnedHandle =
        try {
            item.pin()
        } catch (_: IllegalStateException) {
            PinnableContainer.PinnedHandle { }
        }
}

/** Put inside a lazy list's item, around what can be highlighted. */
@Composable
fun SafePinning(content: @Composable () -> Unit) {
    val item = LocalPinnableContainer.current
    CompositionLocalProvider(LocalPinnableContainer provides remember(item) { item?.let(::SafePinnableContainer) }, content = content)
}
