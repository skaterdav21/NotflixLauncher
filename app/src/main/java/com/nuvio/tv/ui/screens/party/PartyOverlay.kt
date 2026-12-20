package com.nuvio.tv.ui.screens.party

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.party.PartyOverlayItem
import com.nuvio.tv.core.party.PartyRepository
import kotlinx.coroutines.delay
import kotlin.random.Random

private class OverlayLine(val id: Long, val name: String, val body: String)
private class OverlayReaction(val id: Long, val emoji: String, val x: Float)

/**
 * Discreet party chat and floating reactions over the video. Nothing here takes focus;
 * cinema mode hides it all.
 */
@Composable
fun PartyWatchOverlay(repository: PartyRepository, modifier: Modifier = Modifier) {
    val cinemaMode by repository.cinemaMode.collectAsState()
    val lines = remember { mutableStateListOf<OverlayLine>() }
    val reactions = remember { mutableStateListOf<OverlayReaction>() }
    LaunchedEffect(repository) {
        var next = 0L
        repository.overlay.collect { item ->
            if (repository.cinemaMode.value) return@collect
            when (item) {
                is PartyOverlayItem.Chat -> {
                    if (lines.size >= MAX_LINES) lines.removeAt(0)
                    lines += OverlayLine(next++, item.name, item.body)
                }
                is PartyOverlayItem.Reaction -> {
                    if (reactions.size >= MAX_REACTIONS) reactions.removeAt(0)
                    reactions += OverlayReaction(next++, item.emoji, Random.nextFloat())
                }
            }
        }
    }
    LaunchedEffect(cinemaMode) {
        if (cinemaMode) {
            lines.clear()
            reactions.clear()
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 48.dp, bottom = 120.dp)
                .widthIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            lines.forEach { line ->
                key(line.id) {
                    LaunchedEffect(Unit) {
                        delay(LINE_MS)
                        lines.remove(line)
                    }
                    Text(
                        text = buildAnnotatedString {
                            if (line.name.isNotEmpty()) {
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(line.name) }
                                append("  ")
                            }
                            append(line.body)
                        },
                        color = Color.White,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        reactions.forEach { reaction ->
            key(reaction.id) {
                val progress = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    progress.animateTo(1f, tween(FLOAT_MS, easing = LinearEasing))
                    reactions.remove(reaction)
                }
                Text(
                    text = reaction.emoji,
                    fontSize = 40.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 64.dp, bottom = 120.dp)
                        .graphicsLayer {
                            val p = progress.value
                            translationX = -reaction.x * 160.dp.toPx()
                            translationY = -p * 360.dp.toPx()
                            alpha = (if (p < 0.15f) p / 0.15f else 1f - (p - 0.15f) / 0.85f) * 0.8f
                            scaleX = 0.8f + 0.3f * p
                            scaleY = scaleX
                        },
                )
            }
        }
    }
}

private const val MAX_LINES = 3
private const val MAX_REACTIONS = 12
private const val LINE_MS = 8_000L
private const val FLOAT_MS = 2_800
