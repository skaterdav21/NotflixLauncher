package com.nuvio.tv.core.apps

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.File

/** An app's icon for the side menu. [glyph]: a one-colour shape, tinted exactly like the menu's own icons. */
class MenuIcon(val bitmap: Bitmap, val glyph: Boolean)

/**
 * Side-menu icons for apps, made to sit with the menu's own icons: the logo alone (no tile or background),
 * transparent, trimmed and sized like a page icon. An icon the user chose in Apps (pack or picked image) is used
 * like the plain icon (3.). Otherwise, best first:
 *  1. the adaptive icon's monochrome layer (Android 13+), one colour;
 *  2. the adaptive icon's foreground layer (the logo without its background), shown grey;
 *  3. the plain icon with a plain-coloured tile behind the logo cut away, shown grey.
 * (A media notification's small icon is not used: TV apps often give a generic play symbol there.)
 */
object MenuIcons {
    const val SIZE_PX = 96
    /** How much of the square the logo fills, like a Material icon's 20 of 24. */
    private const val FILL = 0.84f
    /** Colour distance (per channel) still counted as the tile's colour. */
    private const val TILE_TOLERANCE = 40

    @Volatile private var cleaned = false

    /**
     * [pkg]'s menu icon (see the class comment), from [chosen] when the user chose one in Apps. Call off the main
     * thread. Null when the app isn't installed.
     */
    fun load(context: Context, pm: PackageManager, pkg: String, chosen: Bitmap? = null): MenuIcon? {
        dropOldGlyphs(context)
        if (chosen != null) return shape(cutTile(fit(chosen, 192)))?.let { MenuIcon(it, false) }
        val icon = runCatching { pm.getApplicationInfo(pkg, 0).loadIcon(pm) }.getOrNull() ?: return null
        if (icon is AdaptiveIconDrawable) {
            if (Build.VERSION.SDK_INT >= 33) {
                icon.monochrome?.let { mono -> shape(render(mono, 192))?.let { return MenuIcon(it, true) } }
            }
            icon.foreground?.let { fg -> shape(cutTile(render(fg, 192)))?.let { return MenuIcon(it, false) } }
        }
        return shape(cutTile(render(icon, 192)))?.let { MenuIcon(it, false) }
    }

    /** [src] scaled to fit a [px] square, centred (icon pack icons and picked images come in any size). */
    private fun fit(src: Bitmap, px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val scale = px.toFloat() / maxOf(src.width, src.height)
        val w = src.width * scale
        val h = src.height * scale
        val left = (px - w) / 2f
        val top = (px - h) / 2f
        Canvas(out).drawBitmap(src, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    /** Earlier test builds kept notification icons here; they are no longer used. */
    private fun dropOldGlyphs(context: Context) {
        if (cleaned) return
        cleaned = true
        runCatching { File(context.filesDir, "menu_glyphs").deleteRecursively() }
    }

    private fun render(d: Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val old = Rect(d.bounds)
        d.setBounds(0, 0, px, px)
        d.draw(Canvas(b))
        d.bounds = old
        return b
    }

    /**
     * An icon drawn on a plain tile (all four corners the same solid colour): the tile is cut away, starting from the
     * edges, so only the logo is left. Parts of the logo in the tile's colour stay when the logo surrounds them (the
     * dark bars inside a round logo, say). Icons without such a tile are returned as they are.
     */
    internal fun cutTile(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val corners = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[h * w - 1])
        if (corners.any { Color.alpha(it) < 250 }) return src
        val tile = corners[0]
        fun near(c: Int, ref: Int) = Color.alpha(c) > 200 &&
            kotlin.math.abs(Color.red(c) - Color.red(ref)) <= TILE_TOLERANCE &&
            kotlin.math.abs(Color.green(c) - Color.green(ref)) <= TILE_TOLERANCE &&
            kotlin.math.abs(Color.blue(c) - Color.blue(ref)) <= TILE_TOLERANCE
        if (corners.any { !near(it, tile) }) return src
        // Flood fill from the edges: whatever of the tile's colour is reached becomes transparent.
        val seen = BooleanArray(w * h)
        val stack = ArrayDeque<Int>()
        for (x in 0 until w) { stack.add(x); stack.add((h - 1) * w + x) }
        for (y in 0 until h) { stack.add(y * w); stack.add(y * w + w - 1) }
        while (stack.isNotEmpty()) {
            val i = stack.removeLast()
            if (seen[i]) continue
            seen[i] = true
            if (!near(px[i], tile)) continue
            px[i] = Color.TRANSPARENT
            val x = i % w
            val y = i / w
            if (x > 0) stack.add(i - 1)
            if (x < w - 1) stack.add(i + 1)
            if (y > 0) stack.add(i - w)
            if (y < h - 1) stack.add(i + w)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Cuts away the empty edges and centres what's left in a [SIZE_PX] square. Null when nothing is drawn. */
    internal fun shape(src: Bitmap): Bitmap? {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((px[y * w + x] ushr 24) > 24) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > b) b = y
            }
        }
        if (r < 0) return null
        val cw = r - l + 1
        val ch = b - t + 1
        val scale = SIZE_PX * FILL / maxOf(cw, ch)
        val dw = cw * scale
        val dh = ch * scale
        val out = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val left = (SIZE_PX - dw) / 2f
        val top = (SIZE_PX - dh) / 2f
        Canvas(out).drawBitmap(src, Rect(l, t, r + 1, b + 1), RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
}
