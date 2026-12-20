package com.nuvio.app.features.party

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.random.Random

// Reactions and quick pause travel as plain broadcasts on the party channel: no backend change,
// and official Nuvio clients ignore events they do not listen to.
object PartyReactions {
    val EMOJIS = listOf("❤️", "😂", "😱", "🔥", "👏")
    const val REACTION_EVENT = "reaction"
    const val PAUSE_EVENT = "pause_request"

    private val _shown = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val shown: SharedFlow<String> = _shown.asSharedFlow()

    internal fun payload(memberId: String, emoji: String): JsonObject = buildJsonObject {
        put("member_id", memberId)
        put("emoji", emoji)
    }

    internal fun pausePayload(memberId: String): JsonObject = buildJsonObject { put("member_id", memberId) }

    /** Shows a reaction; only the five known emojis are accepted from the channel. */
    internal fun show(emoji: String) {
        if (emoji in EMOJIS) _shown.tryEmit(emoji)
    }

    internal fun receive(payload: JsonObject) {
        show((payload["emoji"] as? JsonPrimitive)?.contentOrNull ?: return)
    }

    internal fun memberOf(payload: JsonObject): String? = (payload["member_id"] as? JsonPrimitive)?.contentOrNull
}

private class FloatingReaction(val id: Long, val emoji: String, val x: Float)

/** Semi-transparent emojis that rise and fade over the content. Draws nothing when idle. */
@Composable
fun FloatingReactions(modifier: Modifier = Modifier) {
    val items = remember { mutableStateListOf<FloatingReaction>() }
    LaunchedEffect(Unit) {
        var next = 0L
        PartyReactions.shown.collect { emoji ->
            if (items.size >= MAX_FLOATING) items.removeAt(0)
            items += FloatingReaction(next++, emoji, Random.nextFloat())
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        items.forEach { item ->
            key(item.id) {
                val progress = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    progress.animateTo(1f, tween(FLOAT_MS, easing = LinearEasing))
                    items.remove(item)
                }
                Text(
                    text = item.emoji,
                    fontSize = 34.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 24.dp, bottom = 96.dp)
                        .graphicsLayer {
                            val p = progress.value
                            translationX = -item.x * 120.dp.toPx()
                            translationY = -p * 320.dp.toPx()
                            alpha = (if (p < 0.15f) p / 0.15f else 1f - (p - 0.15f) / 0.85f) * 0.85f
                            scaleX = 0.8f + 0.3f * p
                            scaleY = scaleX
                        },
                )
            }
        }
    }
}

/** A compact row of the five reactions. */
@Composable
fun ReactionBar(onReact: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PartyReactions.EMOJIS.forEach { emoji ->
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { onReact(emoji) },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = emoji, fontSize = 22.sp)
            }
        }
    }
}

private const val MAX_FLOATING = 12
private const val FLOAT_MS = 2_600
