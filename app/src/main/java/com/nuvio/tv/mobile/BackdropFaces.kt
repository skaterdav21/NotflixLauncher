package com.nuvio.tv.mobile

import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Faces for BackdropFocus.kt, which scores shapes and colours: with two people far apart it framed the scenery between
 * them. Android's own face finder needs no internet and no library. It misses faces turned away, so a face adds to the
 * score and never replaces it.
 */

/** A face: its middle ([x]) and the distance between its eyes, both as a share of the picture's width. */
internal class BackdropFace(val x: Float, val eyes: Float)

/** The faces in [picture], a software bitmap; none where they can't be looked for. */
internal fun findBackdropFaces(picture: Bitmap): List<BackdropFace> = runCatching {
    val width = min(FACE_WIDTH, picture.width) / 2 * 2 // The finder takes even widths only
    val height = picture.height * width / picture.width
    val scaled = Bitmap.createScaledBitmap(picture, width, height, true)
    val small = scaled.copy(Bitmap.Config.RGB_565, false)
    val found = arrayOfNulls<FaceDetector.Face>(MAX_FACES)
    val count = FaceDetector(width, height, MAX_FACES).findFaces(small, found)
    if (small !== picture) small.recycle()
    if (scaled !== picture) scaled.recycle()
    val middle = PointF()
    found.take(count).filterNotNull().filter { it.confidence() >= SURE_ENOUGH }.map {
        it.getMidPoint(middle)
        BackdropFace(middle.x / width, it.eyesDistance() / width)
    }
}.getOrDefault(emptyList())

/** This profile with [faces] added, the larger ones counting for more. */
internal fun BackdropFocusProfile.withFaces(faces: List<BackdropFace>): BackdropFocusProfile {
    val eyes = faces.sumOf { it.eyes.toDouble() }.toFloat()
    if (columns.isEmpty() || eyes <= 0f) return this
    val out = columns.copyOf()
    for (face in faces) {
        val middle = face.x * out.size
        val reach = max(2f, face.eyes * out.size * 1.25f)
        val shape = FloatArray(out.size) { i -> ((i + 0.5f - middle) / reach).let { max(0f, 1f - it * it) } }
        val total = shape.sum()
        if (total <= 0f) continue
        val weight = FACE_WEIGHT * min(1f, face.eyes / FULL_SIZE_EYES) * face.eyes / eyes
        for (i in out.indices) out[i] += shape[i] / total * weight
    }
    return BackdropFocusProfile(out, faces)
}

/** [start], a frame [window] of [count] columns wide, slid just enough that the faces in it stand in its middle third. */
internal fun List<BackdropFace>.wellInside(start: Int, window: Int, count: Int): Int {
    val inside = filter { it.x * count in start.toFloat()..(start + window).toFloat() }
    if (inside.isEmpty()) return start
    val middle = inside.sumOf { (it.x * it.eyes).toDouble() }.toFloat() / inside.sumOf { it.eyes.toDouble() }.toFloat() * count
    return start.toFloat().coerceIn(middle - window * 2 / 3f, middle - window / 3f).roundToInt()
}

private const val FACE_WIDTH = 480
private const val MAX_FACES = 12

/** The finder's own scale runs from 0.4 to about 0.53; below this it also saw faces in windows and clouds. */
private const val SURE_ENOUGH = 0.505f

/** Against 1 for all the rest of the picture. Tried on 57 titles' pictures: 8 framed anew, each on a face. */
private const val FACE_WEIGHT = 0.2f
private const val FULL_SIZE_EYES = 0.04f
