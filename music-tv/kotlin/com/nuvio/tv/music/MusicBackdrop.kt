package com.nuvio.tv.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.artworkAt
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * What Home shows behind a highlighted song, album or station: the artist's picture on the right, where Home writes
 * nothing, fading out towards the text and the rows under it (as a nuTube channel's page and Discover do). Drawn once
 * per picture and kept in the cache folder.
 */
internal object MusicBackdrop {
    private const val WIDTH = 1280
    private const val HEIGHT = 720
    /** Where the picture starts, and where it has fully faded in. */
    private const val LEFT = 0.38f
    private const val FULL = 0.72f
    private const val KEEP = 120
    private const val PREFS = "nuvio_music_artist_pictures"

    /** One picture at a time: they are only ever wanted a card at a time. */
    private val drawing = Mutex()
    private val ready = ConcurrentHashMap<String, String>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** The artist's own wide picture on YouTube Music (kept once found), or null when they have none. */
    suspend fun artistPicture(context: Context, artistId: String?): String? {
        if (artistId.isNullOrBlank()) return null
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(artistId, null)?.let { return it }
        val url = YtMusicRepository.artistLanding(artistId).getOrNull()?.thumbnailUrl.artworkAt(WIDTH)?.takeIf { it.isNotBlank() }
        if (url != null) prefs.edit().putString(artistId, url).apply()
        return url
    }

    /** The backdrop made from the picture at [url] (a file link), or null when it doesn't load. */
    suspend fun of(context: Context, url: String?): String? {
        if (url == null || !url.startsWith("http")) return null
        ready[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            drawing.withLock {
                ready[url] ?: try {
                    make(File(context.applicationContext.cacheDir, "music_backdrops").apply { mkdirs() }, url)?.also { ready[url] = it }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private fun make(folder: File, url: String): String? {
        // The 1 is the drawing's version: raise it when the drawing changes.
        val file = File(folder, "1_%08x_%d.webp".format(url.hashCode(), url.length))
        if (!file.exists()) {
            val picture = download(url) ?: return null
            val drawn = draw(picture)
            picture.recycle()
            val tmp = File(folder, file.name + ".tmp")
            @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11; below quality 100 this is the same.
            tmp.outputStream().use { drawn.compress(Bitmap.CompressFormat.WEBP, 88, it) }
            drawn.recycle()
            tmp.renameTo(file)
            folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
        }
        return file.toURI().toString()
    }

    private fun download(url: String): Bitmap? {
        val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body?.bytes() else null
        } ?: return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val options = BitmapFactory.Options().apply { inSampleSize = (size.outWidth / WIDTH).coerceAtLeast(1) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** [picture] on the right of a see-through page, soft at the edges. */
    internal fun draw(picture: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // On a whole pixel: half a pixel wouldn't fade out, and showed as a thin line down the page.
        val area = RectF((WIDTH * LEFT).toInt().toFloat(), 0f, WIDTH.toFloat(), HEIGHT.toFloat())
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val from = crop(picture, area.width() / area.height())
        // Blurred under the sharp one, so the edges melt away instead of showing half a face.
        val small = Bitmap.createBitmap(24, 22, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(picture, from, Rect(0, 0, small.width, small.height), smooth)
        canvas.drawBitmap(small, null, area, smooth)
        small.recycle()

        val sharp = canvas.saveLayer(area, null)
        canvas.drawBitmap(picture, from, area, smooth)
        fade(canvas, area, area.left, 0f, WIDTH * FULL, 0f)
        fade(canvas, area, 0f, HEIGHT.toFloat(), 0f, HEIGHT * 0.55f)
        canvas.restoreToCount(sharp)

        // Dimmed a little, then the whole thing fades towards the text and the rows.
        canvas.drawRect(area, Paint().apply { color = Color.argb(70, 0, 0, 0) })
        fade(canvas, area, area.left, 0f, WIDTH * 0.6f, 0f)
        fade(canvas, area, 0f, HEIGHT.toFloat(), 0f, HEIGHT * 0.45f)
        return out
    }

    /** Fades what's drawn in [area] out at the first point and in by the second. */
    private fun fade(canvas: Canvas, area: RectF, x0: Float, y0: Float, x1: Float, y1: Float) {
        canvas.drawRect(area, Paint().apply {
            shader = LinearGradient(x0, y0, x1, y1, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        })
    }

    /** The biggest part of [picture] of this shape, from its top (where faces are). */
    private fun crop(picture: Bitmap, ratio: Float): Rect {
        val wide = picture.width > picture.height * ratio
        val w = if (wide) (picture.height * ratio).toInt() else picture.width
        val h = if (wide) picture.height else (picture.width / ratio).toInt().coerceAtMost(picture.height)
        val left = (picture.width - w) / 2
        val top = (picture.height - h) / 5
        return Rect(left, top, left + w, top + h)
    }
}
