package com.nuvio.tv.core.tmdb

import com.nuvio.tv.data.remote.api.TmdbAggregateCreditsResponse
import com.nuvio.tv.data.remote.api.TmdbCastMember
import com.nuvio.tv.data.remote.api.TmdbCreditsResponse
import com.nuvio.tv.data.remote.api.TmdbCrewMember
import com.nuvio.tv.data.remote.api.TmdbImage
import java.util.Locale
import com.nuvio.tv.core.tmdb.TmdbMetadataService.Companion.DEFAULT_LANGUAGE_REGIONS

internal fun TmdbMetadataService.buildImageUrl(path: String?, size: String): String? {
    val clean = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return "https://image.tmdb.org/t/p/$size$clean"
}
internal fun TmdbMetadataService.normalizeTmdbLanguage(language: String?): String {
    val raw = language
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.replace('_', '-')
        ?: return "en"
    // Normalize region code to uppercase (e.g. pt-br -> pt-BR)
    val normalized = raw.split("-").let { parts ->
        if (parts.size == 2) "${parts[0].lowercase(Locale.US)}-${parts[1].uppercase(Locale.US)}"
        else raw.lowercase(Locale.US)
    }
    // Map codes unsupported by TMDB to their closest equivalent
    return when (normalized) {
        "es-419" -> "es-MX"
        else -> normalized
    }
}
internal fun TmdbMetadataService.selectBestLocalizedImagePath(
    images: List<TmdbImage>,
    normalizedLanguage: String
): String? {
    if (images.isEmpty()) return null
    val languageCode = normalizedLanguage.substringBefore("-")
    val explicitRegion = normalizedLanguage.substringAfter("-", "").uppercase(Locale.US).takeIf { it.length == 2 }
    val regionCode = explicitRegion
        ?: LANGUAGE_DEFAULT_REGION[languageCode]
        ?: DEFAULT_LANGUAGE_REGIONS[languageCode]
    // Once we have any region (explicit like fr-FR, or inferred for a bare "fr" via
    // the default-region map), prefer the exact region match first, then same-language
    // with no region, then same-language from any other region (cross-region fallback
    // e.g. pt-PT for pt-BR), and only then fall back to English.
    return images
        .sortedWith(
            compareByDescending<TmdbImage> { it.iso6391 == languageCode && it.iso31661 == regionCode }
                .thenByDescending { it.iso6391 == languageCode && it.iso31661 == null }
                .thenByDescending { it.iso6391 == languageCode }
                .thenByDescending { it.iso6391 == "en" }
                .thenByDescending { it.iso6391 == null }
        )
        .firstOrNull()
        ?.filePath
}
internal fun TmdbMetadataService.mapAggregateCreditsToStandard(aggregate: TmdbAggregateCreditsResponse): TmdbCreditsResponse {
    return TmdbCreditsResponse(
        cast = aggregate.cast?.map { member ->
            TmdbCastMember(
                id = member.id,
                name = member.name,
                originalName = member.originalName,
                character = member.roles?.firstOrNull()?.character,
                profilePath = member.profilePath
            )
        },
        crew = aggregate.crew?.flatMap { member ->
            member.jobs?.map { job ->
                TmdbCrewMember(
                    id = member.id,
                    name = member.name,
                    originalName = member.originalName,
                    job = job.job,
                    department = member.department,
                    profilePath = member.profilePath
                )
            } ?: emptyList()
        }
    )
}
