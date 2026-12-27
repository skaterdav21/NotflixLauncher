package com.nuvio.tv.mobile

import com.nuvio.tv.youtube.tabStripEdgeFade
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.util.spokenButton

/** Home on a phone: the side margin (the TV's is wide for the overscan and the side menu). */
@Composable
fun mobileHomeRowPadding(tv: Dp): Dp = if (rememberIsMobileView()) 16.dp else tv

/** Home's title logo: small on a phone held sideways, where the TV's ran off the top. Upright it is [MobileHomeHero]'s. */
@Composable
fun mobileHeroLogoHeight(tv: Dp): Dp = if (rememberIsCompact()) 64.dp else tv

/** Home on a phone: the share of the screen height the rows get. Two rows show under the hero, one on a short phone, where the hero needs the room. */
@Composable
fun mobileHomeRowsFraction(tv: Float): Float =
    if (rememberIsMobileView()) minOf(0.475f, 1f - MIN_HERO_DP / LocalConfiguration.current.screenHeightDp).coerceAtLeast(0.3f) else tv

/** [MobileHomeHero]'s text and button take about 270 dp; the rest is picture. */
private const val MIN_HERO_DP = 420f

/**
 * A finger tap on a TV card. The TV cards act on D-pad select and accessibility clicks only, so on a phone a tap did
 * nothing; this adds the tap. Without [onLongPress], a press and hold does what Hold OK does on that card, if
 * anything. On a TV it adds nothing.
 */
@Composable
fun Modifier.mobileTap(onClick: () -> Unit, onLongPress: (() -> Unit)? = null): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val latest = androidx.compose.runtime.rememberUpdatedState(onClick)
    val latestLong = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    return pointerInput(Unit) {
        detectTapGestures(onTap = { latest.value() }, onLongPress = { latestLong.value?.invoke() ?: MobileTouch.longPress() })
    }
}

/** A row that does not fit the narrow screen scrolls sideways (the TV row just runs off the edge). [fade]: it fades out at an end there is more beyond. */
@Composable
fun Modifier.mobileScrollX(fade: Boolean = false): Modifier {
    if (!rememberIsMobileView()) return this
    val scroll = rememberScrollState()
    return (if (fade) tabStripEdgeFade(scroll) else this).horizontalScroll(scroll) // clip-check: ok: upright phones only, where a tapped button keeps its size
}

/** [mobileScrollX] for a phone held either way: a player's row of buttons is wider than the phone sideways too. */
@Composable
fun Modifier.mobileRowScroll(): Modifier =
    if (rememberIsPhoneDevice()) horizontalScroll(rememberScrollState()) else this

/**
 * Touch seeking for the player's progress bar (mobile view only): a tap jumps to that point, a drag scrubs.
 * The bar speaks in "move by this many ms" (preview) and "apply" (commit), so a touch is turned into deltas
 * from where the last preview left off.
 */
@Composable
fun Modifier.mobileSeek(
    currentPosition: Long,
    duration: Long,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
): Modifier {
    if (!rememberIsPhoneDevice() || duration <= 0) return this
    val position by androidx.compose.runtime.rememberUpdatedState(currentPosition)
    val total by androidx.compose.runtime.rememberUpdatedState(duration)
    val preview by androidx.compose.runtime.rememberUpdatedState(onSeekPreview)
    val commit by androidx.compose.runtime.rememberUpdatedState(onSeekCommit)
    return this.pointerInput(Unit) {
        fun target(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * total
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume() // the player's own tap (show/hide controls) must not also fire
            var last = position.toFloat()
            fun moveTo(x: Float) {
                val t = target(x)
                preview((t - last).toLong())
                last = t
            }
            moveTo(down.position.x)
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: break
                change.consume()
                if (!change.pressed) break
                moveTo(change.position.x)
            }
            commit()
        }
    }
}

/** Line height for big titles that wrap on a narrow screen; unspecified (the default) everywhere else. */
@Composable
fun mobileTitleLineHeight(size: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.unit.TextUnit =
    if (rememberIsMobileView()) size * 1.15f else androidx.compose.ui.unit.TextUnit.Unspecified

/**
 * A row of items that wraps onto more lines in the mobile view (two per line, centered) instead of running off the
 * screen; a plain [androidx.compose.foundation.layout.Row] everywhere else. Used by the "Who's watching?" tiles.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MobileWrapRow(
    horizontalArrangement: androidx.compose.foundation.layout.Arrangement.Horizontal,
    verticalAlignment: androidx.compose.ui.Alignment.Vertical,
    content: @Composable () -> Unit,
) {
    if (rememberIsMobileView()) {
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                16.dp, androidx.compose.ui.Alignment.CenterHorizontally
            ),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            maxItemsInEachRow = 2,
        ) { content() }
    } else {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
        ) { content() }
    }
}

/** A page's buttons: a Row on a TV; on a phone the first takes a whole line and the rest sit centred below, on lines of about as many each. */
@Composable
fun MobileActionRow(
    horizontalArrangement: androidx.compose.foundation.layout.Arrangement.Horizontal,
    verticalAlignment: androidx.compose.ui.Alignment.Vertical,
    content: @Composable () -> Unit,
) {
    if (rememberIsMobileView()) {
        androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
            val gap = 10.dp.roundToPx()
            val placed = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            val rest = placed.drop(1)
            fun width(line: List<androidx.compose.ui.layout.Placeable>) = line.sumOf { it.width } + gap * (line.size - 1)
            val lines = placed.take(1).map { listOf(it) } + (1..rest.size).map { count -> rest.chunked((rest.size + count - 1) / count) }
                .firstOrNull { split -> split.all { width(it) <= constraints.maxWidth } }.orEmpty()
            val height = lines.sumOf { line -> line.maxOf { it.height } } + gap * (lines.size - 1).coerceAtLeast(0)
            layout(constraints.maxWidth, height) {
                var y = 0
                lines.forEach { line ->
                    val tall = line.maxOf { it.height }
                    var x = (constraints.maxWidth - width(line)) / 2
                    line.forEach { it.placeRelative(x, y + (tall - it.height) / 2); x += it.width + gap }
                    y += tall + gap
                }
            }
        }
    } else {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
        ) { content() }
    }
}

/** [tv] on a TV (and in landscape), [mobile] in the mobile view. For widths that are too generous for a phone. */
@Composable
fun mobileDp(tv: Dp, mobile: Dp): Dp = if (rememberIsMobileView()) mobile else tv

/** A back arrow at the top-left of a page, in the mobile view only (a TV has the Back key). */
@Composable
fun MobileBackArrow(onBack: () -> Unit, modifier: Modifier = Modifier) {
    if (!rememberIsMobileView()) return
    val backLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_back)
    androidx.compose.foundation.layout.Box(
        modifier
            .statusBarsPadding()
            .padding(8.dp)
            .size(44.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .mobileTap(onClick = onBack)
            .spokenButton(backLabel, onBack),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = null, // The button's own label says it
            tint = androidx.compose.ui.graphics.Color.White
        )
    }
}

/** A text size: [tv] on a TV, [mobile] on a phone. */
@Composable
fun mobileSp(tv: androidx.compose.ui.unit.TextUnit, mobile: androidx.compose.ui.unit.TextUnit): androidx.compose.ui.unit.TextUnit = if (rememberIsMobileView()) mobile else tv

/** The small "‹ Back" label on a detail page: bigger touch target, finger tap on a phone. */
@Composable
fun Modifier.mobileTapBack(onBack: () -> Unit): Modifier =
    if (rememberIsPhoneDevice()) this.mobileTap(onClick = onBack).spokenButton(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_back), onBack).padding(end = 16.dp, top = 10.dp, bottom = 10.dp) else this

/** Tap and long-press by finger for a card that has no TV button of its own. Nothing when [enabled] is false. */
@Composable
fun Modifier.mobileTapLong(enabled: Boolean, onClick: () -> Unit, onLongPress: () -> Unit): Modifier {
    if (!enabled) return this
    val tap = androidx.compose.runtime.rememberUpdatedState(onClick)
    val long = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    return pointerInput(Unit) { detectTapGestures(onTap = { tap.value() }, onLongPress = { long.value() }) }
}

/**
 * A finger moving a slider or fader on a phone: [onChange] gets how far along it is (0 to 1; bottom to top when
 * [vertical]), on a tap and all through a drag. The TV moves it with the arrow keys. A sideways slider leaves an
 * up or down drag to the list it is in. [thin]: a bar too narrow to hit gets room above and below for the finger.
 */
@Composable
fun Modifier.mobileScrub(vertical: Boolean = false, thin: Boolean = false, onChange: (Float) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val change = androidx.compose.runtime.rememberUpdatedState(onChange)
    if (!vertical) {
        return pointerInput(Unit) {
            detectTapGestures { p -> change.value((p.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) }
        }.pointerInput(Unit) {
            detectHorizontalDragGestures { moved, _ ->
                moved.consume()
                change.value((moved.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
            }
        }.padding(vertical = if (thin) 14.dp else 0.dp)
    }
    return pointerInput(Unit) {
        fun at(p: androidx.compose.ui.geometry.Offset) {
            change.value((1f - p.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f))
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            at(down.position)
            while (true) {
                val moved = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                moved.consume()
                if (!moved.pressed) break
                at(moved.position)
            }
        }
    }
}

/**
 * A "◀ value ▶" on a phone: a tap on its left half is Left on the remote ([onStep] with -1), on its right half
 * Right (1). Show the arrows without waiting for the highlight there.
 */
@Composable
fun Modifier.mobileStepTap(onStep: (Int) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val step = androidx.compose.runtime.rememberUpdatedState(onStep)
    return pointerInput(Unit) { detectTapGestures { p -> step.value(if (p.x < size.width / 2f) -1 else 1) } }
        .padding(horizontal = 8.dp, vertical = 8.dp)
}

/**
 * Moving a picked-up row with a finger on a phone while [active]: every [step] pixels dragged calls [onMove] with 1
 * (down) or -1 (up). The TV moves it with Up and Down.
 */
@Composable
fun Modifier.mobileReorderDrag(active: Boolean, step: () -> Float, onMove: (Int) -> Unit): Modifier {
    if (!active || !rememberIsPhoneDevice()) return this
    val rowStep = androidx.compose.runtime.rememberUpdatedState(step)
    val move = androidx.compose.runtime.rememberUpdatedState(onMove)
    return pointerInput(Unit) {
        var pulled = 0f
        detectVerticalDragGestures(onDragStart = { pulled = 0f }) { change, delta ->
            change.consume()
            pulled += delta
            val size = rowStep.value().coerceAtLeast(1f)
            // Most of a row's height is enough, so the row keeps up with the finger.
            if (kotlin.math.abs(pulled) >= size * 0.7f) {
                val direction = if (pulled > 0) 1 else -1
                pulled -= direction * size
                move.value(direction)
            }
        }
    }
}

/** The player's surface on a phone: tap shows or hides the controls, double-tap the left or right half skips back or forward. */
@Composable
fun Modifier.mobilePlayerTap(onTap: () -> Unit, onSkip: (forward: Boolean) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val tap = androidx.compose.runtime.rememberUpdatedState(onTap)
    val skip = androidx.compose.runtime.rememberUpdatedState(onSkip)
    return pointerInput(Unit) {
        detectTapGestures(
            // A TV button drawn over the video (a panel's, a prompt's) comes first: this covers all of them.
            onTap = { if (!MobileTouch.tap()) tap.value() },
            onLongPress = { MobileTouch.longPress() },
            onDoubleTap = { offset -> skip.value(offset.x > size.width / 2f) },
        )
    }
}

/** The narrowest poster in a phone's grids: three across, or two when posters are wide (Landscape Poster Mode). */
internal fun phonePosterCell(landscape: Boolean) = if (landscape) 150.dp else 100.dp
