package com.nuvio.tv.music

import android.content.Context
import com.nuvio.tv.R

/**
 * The picture for a song or radio station that has none, or whose picture doesn't load: a white music note on a
 * gradient. The gradient follows the name, so something keeps its colour everywhere.
 */
internal object MusicNoteTile {
    /** Each tile, and the colour of the glow behind it on Home. */
    private val tiles = listOf(
        R.drawable.music_note_tile_1 to 0xFF7C3AED.toInt(), // theme-check: ok: the drawing's own colour
        R.drawable.music_note_tile_2 to 0xFFFB7185.toInt(), // theme-check: ok: the drawing's own colour
        R.drawable.music_note_tile_3 to 0xFF5EEAD4.toInt(), // theme-check: ok: the drawing's own colour
        R.drawable.music_note_tile_4 to 0xFFA78BFA.toInt(), // theme-check: ok: the drawing's own colour
        R.drawable.music_note_tile_5 to 0xFFF59E0B.toInt(), // theme-check: ok: the drawing's own colour
        R.drawable.music_note_tile_6 to 0xFFA3E635.toInt() // theme-check: ok: the drawing's own colour
    )

    private fun tile(name: String?) = tiles[name.orEmpty().hashCode().mod(tiles.size)]

    fun drawable(name: String?): Int = tile(name).first

    fun colour(name: String?): Int = tile(name).second

    /**
     * The tile as an image link, for cards that are drawn from one. By number, the only kind Coil 3 loads. Numbers
     * change between builds, so where a link may have been saved, check [isTile] and take the tile afresh.
     */
    fun uri(context: Context, name: String?): String =
        "android.resource://${context.packageName}/${drawable(name)}" // theme-check: ok: an image link

    fun isTile(url: String?): Boolean = url?.startsWith("android.resource:") == true
}
