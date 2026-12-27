package com.nuvio.tv.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset

/**
 * The room, in pixels (some pages change the density), that [mobilePage] keeps above a page for the phone's clock.
 * 0 on a TV, on a sideways phone, and on the pages that are drawn behind the status bar themselves
 * ([routesBehindStatusBar]).
 */
internal val LocalStatusBarRoom = compositionLocalOf<() -> Int> { { 0 } }

/**
 * For a picture or glow behind a page: on a phone it reaches up behind the status bar, as Home's does, while the
 * page's own things stay clear of the clock. It is drawn taller by that room; the page still sees the size it had.
 * Put it after the size (`fillMaxSize().behindStatusBar()`).
 */
@Composable
internal fun Modifier.behindStatusBar(): Modifier {
    val room = LocalStatusBarRoom.current
    return layout { measurable, constraints ->
        val top = room()
        val taller = Constraints(
            constraints.minWidth, constraints.maxWidth,
            if (constraints.minHeight == 0) 0 else constraints.minHeight + top,
            if (constraints.hasBoundedHeight) constraints.maxHeight + top else Constraints.Infinity,
        )
        val placeable = measurable.measure(taller)
        layout(placeable.width, constraints.constrainHeight(placeable.height - top)) { placeable.place(0, -top) }
    }
}

/** What a whole page is painted with ([paint] draws it), up behind a phone's status bar; what's in the page stays put.
 * For a colour or the theme's page colours use the one in ui/components/SkinSurfaces.kt. */
@Composable
internal fun Modifier.pageBackground(paint: Modifier): Modifier {
    val room = LocalStatusBarRoom.current
    return behindStatusBar().then(paint).layout { measurable, constraints ->
        val top = room()
        val placeable = measurable.measure(constraints.offset(vertical = -top))
        layout(placeable.width, constraints.constrainHeight(placeable.height + top)) { placeable.place(0, top) }
    }
}
