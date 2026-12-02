package com.notflix.mobile.age


// Escala española de 2026 sin confirmar oficialmente; cambiar solo aquí.
enum class AgeLevel { TP, A7, A12, A16, A18, X }

/**
 * Único mapa de cadenas a niveles. Prioridad España; alias internacionales
 * conservadores. Cualquier cadena no reconocida devuelve null (sin clasificación).
 */
fun ageLevelOf(rating: String?): AgeLevel? {
    val normalized = normalizeRating(rating) ?: return null
    aliases[normalized]?.let { return it }
    val numeric = normalized.toIntOrNull() ?: return null
    return when {
        numeric < 0 -> null // malformed: unknown, never «all ages» in a kids profile
        numeric == 0 -> AgeLevel.TP
        numeric <= 7 -> AgeLevel.A7
        numeric <= 12 -> AgeLevel.A12
        numeric <= 16 -> AgeLevel.A16
        numeric <= 18 -> AgeLevel.A18
        else -> AgeLevel.X
    }
}

/** Etiqueta española para mostrar cuando la clasificación la resolvió TMDB. */
fun AgeLevel.displayRating(): String = when (this) {
    AgeLevel.TP -> "TP"
    AgeLevel.A7 -> "7"
    AgeLevel.A12 -> "12"
    AgeLevel.A16 -> "16"
    AgeLevel.A18 -> "18"
    AgeLevel.X -> "X"
}

private fun normalizeRating(rating: String?): String? {
    var value = rating?.trim()?.uppercase()?.replace(" ", "") ?: return null
    if (value.isEmpty()) return null
    if (value.startsWith("ES-")) value = value.removePrefix("ES-")
    if (value.startsWith("+")) value = value.removePrefix("+")
    return value.ifEmpty { null }
}

private val aliases: Map<String, AgeLevel> = mapOf(
    // España
    "TP" to AgeLevel.TP,
    "APTA" to AgeLevel.TP,
    "A" to AgeLevel.TP,
    "ALL" to AgeLevel.TP,
    "7" to AgeLevel.A7,
    "12" to AgeLevel.A12,
    "16" to AgeLevel.A16,
    "18" to AgeLevel.A18,
    "X" to AgeLevel.X,
    // Estados Unidos, cine
    "G" to AgeLevel.TP,
    "PG" to AgeLevel.A7,
    "PG-13" to AgeLevel.A12,
    "R" to AgeLevel.A16,
    "NC-17" to AgeLevel.A18,
    // Estados Unidos, televisión
    "TV-Y" to AgeLevel.TP,
    "TV-G" to AgeLevel.TP,
    "TV-Y7" to AgeLevel.A7,
    "TV-Y7-FV" to AgeLevel.A7,
    "TV-PG" to AgeLevel.A7,
    "TV-14" to AgeLevel.A12,
    "TV-MA" to AgeLevel.A16,
    // Reino Unido
    "U" to AgeLevel.TP,
    "12A" to AgeLevel.A12,
    "15" to AgeLevel.A16,
    "R18" to AgeLevel.A18,
    // España: TMDB's own Spanish movie certificates use A (apta) and Ai (apta para todos).
    "AI" to AgeLevel.TP,
    // Alemania (FSK), equivalencia prudente: ante la duda, el nivel más alto.
    "FSK0" to AgeLevel.TP,
    "FSK6" to AgeLevel.A7,
    "FSK12" to AgeLevel.A12,
    "FSK16" to AgeLevel.A16,
    "FSK18" to AgeLevel.A18,
    // Italia: T (tutti) y las dos calificaciones por edad vigentes.
    "T" to AgeLevel.TP,
    "VM14" to AgeLevel.A16,
    "VM18" to AgeLevel.A18,
    // Brasil: L (livre). El resto son números y ya pasan por la escala numérica.
    "L" to AgeLevel.TP,
    // Países Bajos: AL (alle leeftijden). El resto son números.
    "AL" to AgeLevel.TP
)
/** Pura: sin límite todo pasa; con límite, solo clasificaciones conocidas dentro del nivel. */
fun isAllowed(limit: AgeLevel?, rating: AgeLevel?): Boolean =
    limit == null || (rating != null && rating.ordinal <= limit.ordinal)

/** Decisión 4: el preset KIDS es el límite de todas las edades; Notflix lo representa así. */
fun isKidsAgeLimit(limit: AgeLevel?): Boolean = limit == AgeLevel.TP

/** Clave estable usada por la caché de clasificaciones y el estado de la puerta de edad. */
fun ageRatingKey(apiType: String, id: String): String =
    "${apiType.trim().lowercase()}:${id.trim()}"
/**
 * Regla pura del PIN de la decisión 4: solo se pide el PIN del perfil principal
 * cuando ese perfil tiene PIN y se cambia un límite o se sale de un perfil limitado.
 */
fun requiresPrimaryPin(
    primaryHasPin: Boolean,
    changingAgeLimit: Boolean,
    leavingLimitedProfile: Boolean
): Boolean = primaryHasPin && (changingAgeLimit || leavingLimitedProfile)
