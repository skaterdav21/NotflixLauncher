package com.nuvio.tv.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Home on a phone: the side margin (the TV's is wide for the overscan and the side menu). */
@Composable
fun mobileHomeRowPadding(tv: Dp): Dp = if (rememberIsMobileView()) 16.dp else tv

/** Home on a phone: the share of the screen height the rows get (small: the hero picture above gets most of the screen). */
@Composable
fun mobileHomeRowsFraction(tv: Float): Float = if (rememberIsMobileView()) 0.36f else tv

/**
 * A finger tap on a TV card. The TV cards act on D-pad select and accessibility clicks only, so on a phone a tap did
 * nothing; this adds the tap. On a TV it adds nothing.
 */
@Composable
fun Modifier.mobileTap(onClick: () -> Unit, onLongPress: (() -> Unit)? = null): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val latest = androidx.compose.runtime.rememberUpdatedState(onClick)
    val latestLong = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    return pointerInput(Unit) {
        detectTapGestures(onTap = { latest.value() }, onLongPress = { latestLong.value?.invoke() })
    }
}

/** A row that does not fit the narrow screen scrolls sideways (the TV row just runs off the edge). */
@Composable
fun Modifier.mobileScrollX(): Modifier =
    if (rememberIsMobileView()) horizontalScroll(rememberScrollState()) else this

/** In the mobile view, a tap opens [url] in the browser (the phone cannot scan its own QR code). No-op elsewhere. */
@androidx.compose.runtime.Composable
fun Modifier.mobileOpenLink(url: String): Modifier {
    if (!rememberIsMobileView()) return this
    val context = androidx.compose.ui.platform.LocalContext.current
    return this.clickable {
        val target = if (url.startsWith("http")) url else "https://$url"
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target))) }
    }
}

/** Height of the player's seek bar touch area: taller in the mobile view so a finger can hit it. */
fun mobileSeekHeight(tv: Dp): Dp = if (MobileMode.scaffoldShown) 36.dp else tv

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

/** The detail page's buttons: a Row on a TV; on a phone they wrap, so Play can take a whole line and the rest sit below. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MobileActionRow(
    horizontalArrangement: androidx.compose.foundation.layout.Arrangement.Horizontal,
    verticalAlignment: androidx.compose.ui.Alignment.Vertical,
    content: @Composable () -> Unit,
) {
    if (rememberIsMobileView()) {
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
        ) { content() }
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
    androidx.compose.foundation.layout.Box(
        modifier
            .statusBarsPadding()
            .padding(8.dp)
            .size(44.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .mobileTap(onClick = onBack),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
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
    if (rememberIsMobileView()) this.mobileTap(onClick = onBack).padding(end = 16.dp, top = 10.dp, bottom = 10.dp) else this

/** Tap and long-press by finger for a card that has no TV button of its own. Nothing when [enabled] is false. */
@Composable
fun Modifier.mobileTapLong(enabled: Boolean, onClick: () -> Unit, onLongPress: () -> Unit): Modifier {
    if (!enabled) return this
    val tap = androidx.compose.runtime.rememberUpdatedState(onClick)
    val long = androidx.compose.runtime.rememberUpdatedState(onLongPress)
    return pointerInput(Unit) { detectTapGestures(onTap = { tap.value() }, onLongPress = { long.value() }) }
}

/** The player's surface on a phone: tap shows or hides the controls, double-tap the left or right half skips back or forward. */
@Composable
fun Modifier.mobilePlayerTap(onTap: () -> Unit, onSkip: (forward: Boolean) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val tap = androidx.compose.runtime.rememberUpdatedState(onTap)
    val skip = androidx.compose.runtime.rememberUpdatedState(onSkip)
    return pointerInput(Unit) {
        detectTapGestures(
            onTap = { tap.value() },
            onDoubleTap = { offset -> skip.value(offset.x > size.width / 2f) },
        )
    }
}
