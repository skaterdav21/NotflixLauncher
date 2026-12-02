package com.notflix.mobile.home

private val spanishGenres = mapOf(
    "Action" to "Acción", "Adventure" to "Aventura", "Animation" to "Animación",
    "Biography" to "Biografía", "Comedy" to "Comedia", "Crime" to "Crimen",
    "Documentary" to "Documental", "Drama" to "Drama", "Family" to "Familia",
    "Fantasy" to "Fantasía", "History" to "Historia", "Horror" to "Terror",
    "Music" to "Música", "Musical" to "Musical", "Mystery" to "Misterio",
    "Romance" to "Romance", "Sci-Fi" to "Ciencia ficción", "Sport" to "Deporte",
    "Thriller" to "Suspense", "War" to "Bélica", "Western" to "Western",
    "Action & Adventure" to "Acción y aventura", "Sci-Fi & Fantasy" to "Ciencia ficción y fantasía",
    "War & Politics" to "Guerra y política", "Kids" to "Infantil", "Reality" to "Telerrealidad",
)

private val genreKeys = buildMap {
    spanishGenres.forEach { (key, label) ->
        put(key.lowercase(), key)
        put(label.lowercase(), key)
    }
    put("science fiction", "Sci-Fi")
    put("suspenso", "Thriller")
    put("acción y aventuras", "Action & Adventure")
}

internal fun notflixGenreKey(raw: String): String = raw.trim().let { genreKeys[it.lowercase()] ?: it }

internal fun notflixGenreLabel(raw: String, language: String): String {
    val key = notflixGenreKey(raw)
    return when (language) {
        "es" -> spanishGenres[key] ?: raw
        "en" -> key
        else -> raw
    }
}
