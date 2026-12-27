package com.nuvio.tv.music

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import coil3.Image
import com.nuvio.tv.ui.components.artworkColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Covers' own colours by picture address: sampled once from the cover already on screen, off the main thread. */
internal object MusicArtColors {
    private val cache = LruCache<String, Color>(256)

    fun cached(url: String?): Color? = url?.let { cache.get(it) }

    suspend fun sample(url: String, image: Image): Color? =
        cache.get(url) ?: withContext(Dispatchers.Default) { artworkColor(image) }?.also { cache.put(url, it) }
}

/** The cover's colour if it is known yet, and what to give [MusicArtwork]'s onArtColor so it is once the cover loads. */
@Composable
internal fun rememberArtTint(url: String?): Pair<Color?, (Color) -> Unit> {
    var tint by remember(url) { mutableStateOf(MusicArtColors.cached(url)) }
    return tint to { color: Color -> tint = color }
}
