package com.nuvio.tv.core.profile

/** Pura: sin límite todo pasa; con límite, solo clasificaciones conocidas dentro del nivel. */
fun isAllowed(limit: AgeLevel?, rating: AgeLevel?): Boolean =
    limit == null || (rating != null && rating.ordinal <= limit.ordinal)

/** Decisión 4: el preset KIDS es el límite de todas las edades; Notflix lo representa así. */
fun isKidsAgeLimit(limit: AgeLevel?): Boolean = limit == AgeLevel.TP

/** Clave estable usada por la caché de clasificaciones y el estado de la puerta de edad. */
fun ageRatingKey(apiType: String, id: String): String =
    "${apiType.trim().lowercase()}:${id.trim()}"

private val KIDS_ALWAYS_BLOCKED_GENRES = setOf(
    "horror", "terror", "horreur", "horor", "ужасы", "ホラー",
    "crime", "crimen", "krimi", "криминал", "犯罪"
)
private val KIDS_NON_SCRIPTED_TV_GENRES = setOf(
    "reality", "reality tv", "talk", "talk show", "news", "noticias", "soap", "telenovela",
    "actualités", "nachrichten"
)
private val KIDS_YOUNG_BLOCKED_MOVIE_GENRES = setOf(
    "thriller", "suspense", "suspenso", "триллер",
    "war", "bélica", "belica", "guerra", "krieg", "war & politics", "guerra y política", "guerra y politica"
)
private val KIDS_YOUNG_BLOCKED_TV_GENRES = setOf(
    "mystery", "misterio", "mystère", "mystere", "детектив",
    "war & politics", "guerra y política", "guerra y politica", "war", "guerra"
)

/**
 * Hard genre guard for Kids/children profiles (inspired by kids-plus): even if a title carries
 * an allowed age certificate (e.g. TV-PG reality/talk show or a PG horror/crime title), block
 * genres that do not belong in a children's profile. Empty genre lists pass so catalogs without
 * genre metadata are never hidden.
 */
fun isGenreAllowedForAgeLimit(limit: AgeLevel?, genres: List<String>, apiType: String): Boolean {
    if (limit == null || limit.ordinal > AgeLevel.A12.ordinal || genres.isEmpty()) return true
    val isSeries = apiType.equals("series", ignoreCase = true) || apiType.equals("tv", ignoreCase = true)
    val strictKids = limit.ordinal <= AgeLevel.A7.ordinal
    for (raw in genres) {
        val g = raw.trim().lowercase()
        if (g.isEmpty()) continue
        if (g in KIDS_ALWAYS_BLOCKED_GENRES) return false
        if (isSeries && g in KIDS_NON_SCRIPTED_TV_GENRES) return false
        if (strictKids) {
            if (!isSeries && g in KIDS_YOUNG_BLOCKED_MOVIE_GENRES) return false
            if (isSeries && g in KIDS_YOUNG_BLOCKED_TV_GENRES) return false
        }
    }
    return true
}
