package com.nuvio.tv.radio

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sin

/**
 * The picture behind a radio station: a glow in its colour with a curved music staff and notes flowing
 * across it. [RadioGlow] makes it once per colour and keeps it as a file.
 */
internal object RadioNotesBackdrop {
    const val WIDTH = 1280
    const val HEIGHT = 720
    private const val BASE = 0xFF0B0B0F.toInt()
    private const val W = WIDTH.toFloat()
    private const val H = HEIGHT.toFloat()
    private const val STEPS = 96

    /** A note on a staff: how far along (0 to 1), which line it sits on (0 is the middle), its size and shape. */
    private class Note(val at: Float, val line: Float, val size: Float, val beamed: Boolean = false)

    /** Mostly on the right: Home and Now Playing write over the left. */
    private val notes = listOf(
        Note(0.40f, 0f, 11f),
        Note(0.505f, 1f, 15f),
        Note(0.60f, -0.5f, 17f, beamed = true),
        Note(0.715f, 1.5f, 20f),
        Note(0.80f, -1f, 18f, beamed = true),
        Note(0.93f, 1f, 17f)
    )

    /** Small, faint ones on the staff behind. */
    private val farNotes = listOf(Note(0.56f, 0f, 8f), Note(0.69f, 1f, 10f, beamed = true), Note(0.85f, -1f, 10f))

    /** The picture in [colour]. For the [player] the staffs and notes are softer behind its text, which starts at 0.47 along. */
    fun draw(colour: Int, player: Boolean = false): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BASE)
        val glow = Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(W * 0.72f, H * 0.3f, W * 0.75f, intArrayOf(blend(colour, BASE, 0.35f), BASE), null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, W, H, glow)

        val light = blend(colour, Color.WHITE, 0.55f)
        val layer = canvas.saveLayer(null, null)
        // A second, fainter staff crossing behind the first gives it depth.
        for (line in -2..2) canvas.drawPath(linePath { t -> echoY(t, line.toFloat()) }, linePaint(light, 0.16f, 1.5f))
        for (line in -2..2) canvas.drawPath(linePath { t -> staffY(t, line.toFloat()) }, linePaint(light, 0.58f, 2.2f))
        farNotes.forEach { drawNote(canvas, it, light, 0.36f, ::echoY) }
        notes.forEach { drawNote(canvas, it, light, 0.45f + 0.45f * ((it.at - 0.4f) / 0.25f).coerceIn(0f, 1f), ::staffY) }
        if (player) canvas.drawRect(0f, 0f, W, H, softerBehindText)
        canvas.restoreToCount(layer)
        return bitmap
    }

    private val softerBehindText = Paint().apply {
        shader = LinearGradient(W * 0.41f, 0f, W * 0.48f, 0f, Color.BLACK, alpha(Color.BLACK, 0.35f), Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    private fun wave(t: Float, turns: Float, phase: Float) = sin(2 * PI.toFloat() * (t * turns + phase))

    /** The staff's height at [t]: one long curve, its lines spreading and closing like a ribbon. */
    private fun staffY(t: Float, line: Float): Float {
        val middle = 0.40f - 0.10f * t + 0.11f * wave(t, 1.15f, 0.08f)
        val spread = 0.027f + 0.016f * wave(t, 1.5f, 0.5f)
        return H * (middle + line * spread)
    }

    private fun echoY(t: Float, line: Float): Float {
        val middle = 0.30f + 0.12f * t + 0.13f * wave(t, 0.95f, 0.55f)
        val spread = 0.022f + 0.018f * wave(t, 1.2f, 0.1f)
        return H * (middle + line * spread)
    }

    private fun xAt(t: Float) = W * (-0.03f + 1.06f * t)

    private fun linePath(y: (Float) -> Float) = Path().apply {
        moveTo(xAt(0f), y(0f))
        for (i in 1..STEPS) (i / STEPS.toFloat()).let { lineTo(xAt(it), y(it)) }
    }

    /** Fades in from the left, where Home writes the station's name. */
    private fun linePaint(colour: Int, strength: Float, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        shader = LinearGradient(
            0f, 0f, W, 0f,
            intArrayOf(alpha(colour, 0f), alpha(colour, strength * 0.35f), alpha(colour, strength), alpha(colour, strength * 0.6f)),
            floatArrayOf(0f, 0.3f, 0.68f, 1f), Shader.TileMode.CLAMP
        )
    }

    /** Draws [note] standing on the staff [y], leaning with the curve, over a soft halo of itself. */
    private fun drawNote(canvas: Canvas, note: Note, colour: Int, strength: Float, y: (Float, Float) -> Float) {
        val path = if (note.beamed) beamedNote(note.size) else singleNote(note.size)
        val slope = atan2(y(note.at + 0.02f, note.line) - y(note.at - 0.02f, note.line), xAt(note.at + 0.02f) - xAt(note.at - 0.02f))
        canvas.save()
        canvas.translate(xAt(note.at), y(note.at, note.line))
        canvas.rotate(Math.toDegrees(slope.toDouble()).toFloat())
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(colour, strength * 0.55f)
            maskFilter = BlurMaskFilter(note.size * 0.8f, BlurMaskFilter.Blur.NORMAL)
        })
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = alpha(colour, strength) })
        canvas.restore()
    }

    /** A tilted oval note head of half-width [r], centred on ([x], [y]), and its stem up to [top]. */
    private fun Path.headAndStem(x: Float, y: Float, r: Float, top: Float) {
        val head = Path().apply { addOval(RectF(-r, -r * 0.72f, r, r * 0.72f), Path.Direction.CW) }
        head.transform(android.graphics.Matrix().apply { setRotate(-22f); postTranslate(x, y) })
        op(head, Path.Op.UNION)
        val stem = Path().apply { addRect(x + r * 0.72f, top, x + r * 0.95f, y - r * 0.15f, Path.Direction.CW) }
        op(stem, Path.Op.UNION)
    }

    private fun singleNote(r: Float) = Path().apply {
        val top = -r * 4.8f
        headAndStem(0f, 0f, r, top)
        // The flag hangs from the stem's top: out to the right, then curling back in at its tip.
        val x = r * 0.72f
        val flag = Path().apply {
            moveTo(x, top)
            lineTo(x + r * 0.23f, top)
            cubicTo(x + r * 0.35f, top + r * 1.15f, x + r * 2.35f, top + r * 1.65f, x + r * 1.45f, top + r * 3.3f)
            cubicTo(x + r * 1.75f, top + r * 2.2f, x + r * 1.0f, top + r * 1.55f, x + r * 0.1f, top + r * 1.3f)
            close()
        }
        op(flag, Path.Op.UNION)
    }

    private fun beamedNote(r: Float) = Path().apply {
        val gap = r * 2.9f
        val top = -r * 4.5f
        headAndStem(0f, 0f, r, top)
        headAndStem(gap, -r * 0.5f, r, top - r * 0.5f)
        val left = r * 0.72f
        val right = gap + r * 0.95f
        val beam = Path().apply {
            moveTo(left, top)
            quadTo((left + right) / 2, top - r * 0.75f, right, top - r * 0.5f)
            lineTo(right, top + r * 0.1f)
            quadTo((left + right) / 2, top - r * 0.15f, left, top + r * 0.6f)
            close()
        }
        op(beam, Path.Op.UNION)
    }

    private fun alpha(colour: Int, a: Float) = (colour and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    private fun blend(a: Int, b: Int, towardB: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - towardB) + ((b shr shift) and 0xFF) * towardB).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
