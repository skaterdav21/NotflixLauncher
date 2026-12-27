package com.nuvio.tv.radio

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.toArgb
import com.nuvio.tv.core.apps.mainColour
import com.nuvio.tv.music.MusicNoteTile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What's behind a radio station, on Home when it's highlighted and in Now Playing: a glow in the main colour
 * of its logo (not white, black or grey), as the Apps row does for apps, with music notes on curved lines over
 * it ([RadioNotesBackdrop]). A station with no logo glows in its [MusicNoteTile]'s colour,
 * and a logo with no main colour gets a plain dark glow. The pictures are kept in the cache folder, one per colour,
 * and each logo's colour is saved, so a logo is downloaded for it only once.
 */
object RadioGlow {
    private const val NEUTRAL = 0xFF2A2D34.toInt()
    private const val PREFS_NAME = "nuvio_radio_glow_colours"
    /** Logos are opened at about this size: plenty for [mainColour], which looks at 24 by 24 points. */
    private const val SAMPLE_PX = 96

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(3)
    private val asked = HashSet<String>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /** Logo link -> its main colour. */
    private var colours: SharedPreferences? = null

    @Volatile
    private var dir: File? = null

    /** Station id -> its picture (a file link). */
    private val _glows = MutableStateFlow<Map<String, String>>(emptyMap())
    val glows: StateFlow<Map<String, String>> = _glows.asStateFlow()

    fun init(context: Context) {
        if (dir != null) return
        colours = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        dir = File(context.applicationContext.cacheDir, "radio_glow").apply { mkdirs() }
    }

    /** Station id -> the colour its picture was made in. */
    private val stationColours = ConcurrentHashMap<String, Int>()

    /** Makes the pictures of [stations] not done yet, from the logo [logoFor] gives each. */
    fun prefetch(stations: List<RadioStation>, logoFor: (RadioStation) -> String) {
        val todo = synchronized(asked) { stations.filter { asked.add(it.id) } }
        todo.forEach { station -> scope.launch { glowOf(station, logoFor(station)) } }
    }

    /** [station]'s picture (a file link), made now if it isn't there yet; null when it can't be. */
    suspend fun glowOf(station: RadioStation, logo: String): String? = withContext(Dispatchers.IO) {
        _glows.value[station.id]?.let { return@withContext it }
        val folder = dir ?: return@withContext null
        val colour = savedColour(logo) ?: permits.withPermit { runCatching { colourOf(logo) }.getOrNull() } ?: tileColour(station.name)
        val link = runCatching { fileLink(folder, colour) }.getOrNull() ?: return@withContext null
        stationColours[station.id] = colour
        _glows.update { it + (station.id to link) }
        link
    }

    /** [station]'s picture for Now Playing: the same glow, with the notes softer behind the text there. */
    suspend fun playerGlowOf(station: RadioStation, logo: String): String? = withContext(Dispatchers.IO) {
        glowOf(station, logo) ?: return@withContext null
        val folder = dir ?: return@withContext null
        stationColours[station.id]?.let { runCatching { fileLink(folder, it, player = true) }.getOrNull() }
    }

    /** The picture for a song with no cover, in its tile's colour. Null before [init]. Call off the main thread. */
    fun glowForTile(name: String): String? = dir?.let { runCatching { fileLink(it, tileColour(name)) }.getOrNull() }

    private fun tileColour(name: String): Int = MusicNoteTile.colour(name)

    private fun savedColour(logo: String): Int? = colours?.takeIf { it.contains(logo) }?.getInt(logo, NEUTRAL)

    /** The main colour of the picture at [logo], saved for next time; [NEUTRAL] when it has none, null when there's no picture. */
    private fun colourOf(logo: String): Int? {
        if (!logo.startsWith("http")) return null
        val bytes = http.newCall(Request.Builder().url(logo).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.bytes()
        } ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        options.inSampleSize = (minOf(options.outWidth, options.outHeight) / SAMPLE_PX).coerceAtLeast(1)
        options.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val colour = mainColour(bitmap)?.toArgb() ?: NEUTRAL
        bitmap.recycle()
        colours?.edit()?.putInt(logo, colour)?.apply()
        return colour
    }

    /** The picture for [colour], made once. One at a time: two stations can share a colour. */
    @Synchronized
    private fun fileLink(folder: File, colour: Int, player: Boolean = false): String {
        // The 4 is the drawing's version: raise it when the drawing changes, or TVs keep the old pictures.
        val file = File(folder, "%s4_%08x.jpg".format(if (player) "player" else "notes", colour))
        if (!file.exists()) {
            val bitmap = RadioNotesBackdrop.draw(colour, player)
            val tmp = File(folder, file.name + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bitmap.recycle()
            tmp.renameTo(file)
        }
        return file.toURI().toString()
    }
}
