package com.nuvio.tv.core.image

/** A full-size TMDB picture's address at the smallest TMDB size that still covers [width] pixels. */
fun sizedHomeArtworkUrl(data: String, width: Int?): String {
    if (!data.startsWith("https://image.tmdb.org/t/p/original/") || width == null || width !in 1..780) return data
    val bucket = when { width <= 342 -> "w342"; width <= 500 -> "w500"; else -> "w780" }
    return data.replace("/t/p/original/", "/t/p/$bucket/")
}
