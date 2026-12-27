package com.nuvio.tv.livetv.home

import kotlin.math.pow

/**
 * Whether a channel logo can be read straight on its card, or needs the white tile. It counts how much of the logo
 * stands out from the card's own colour: a colourful club crest mostly does, a black or navy logo doesn't.
 * Colours are 0xAARRGGBB; plain sums only, so it can be tested without Android.
 */
internal object LogoContrast {
    /** How much lighter or darker than the card a part must be to count (the web's contrast ratio, 1 to 21). */
    private const val STANDS_OUT = 1.8

    /** The share of the logo that must stand out for it to go without a tile. */
    private const val ENOUGH = 0.6

    fun needsTile(logo: IntArray, card: Int): Boolean {
        if (logo.isEmpty()) return false
        val back = luminance(card)
        return logo.count { ratio(luminance(it), back) >= STANDS_OUT } < logo.size * ENOUGH
    }

    private fun ratio(a: Double, b: Double): Double = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)

    private fun luminance(color: Int): Double =
        0.2126 * linear(color shr 16 and 0xFF) + 0.7152 * linear(color shr 8 and 0xFF) + 0.0722 * linear(color and 0xFF)

    private fun linear(channel: Int): Double {
        val v = channel / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
}
