package com.nuvio.tv.ui.components

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * For a button that can get the highlight in the moment it appears, as when it takes the place of the button just
 * pressed. The usual source forgets what happened before the button began to listen, so such a button worked but was
 * never drawn highlighted; this one keeps the last thing that happened.
 */
internal class FocusFromStart : MutableInteractionSource {
    override val interactions = MutableSharedFlow<Interaction>(replay = 1, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override suspend fun emit(interaction: Interaction) = interactions.emit(interaction)
    override fun tryEmit(interaction: Interaction) = interactions.tryEmit(interaction)
}

@Composable
internal fun rememberFocusFromStart(): MutableInteractionSource = remember { FocusFromStart() }
