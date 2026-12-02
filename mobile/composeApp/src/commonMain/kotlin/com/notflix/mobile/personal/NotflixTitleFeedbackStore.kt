package com.notflix.mobile.personal

import com.notflix.mobile.streams.NotflixProfileStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal enum class NotflixTitleFeedback { NONE, LIKE, DISLIKE }

/**
 * Per-profile "Like" / "Not interested" feedback on titles.
 * - Like boosts the title (and its related titles) in "For You".
 * - Dislike removes the title from "For You" and downweights similar titles (both related items and shared genres).
 */
internal object NotflixTitleFeedbackStore {
    private const val LIKES_KEY = "notflix_title_likes"
    private const val DISLIKES_KEY = "notflix_title_dislikes"

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun normalizeType(type: String): String = when (type.trim().lowercase()) {
        "tv", "show", "tvshow", "series" -> "series"
        else -> type.trim().lowercase().ifBlank { "movie" }
    }

    private fun normalizeId(id: String): String = id.trim().lowercase()

    private fun normalizeGenres(genres: List<String>): String = genres.asSequence()
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() && '|' !in it && ',' !in it }
        .distinct()
        .take(6)
        .joinToString(",")

    private fun encode(type: String, id: String, genres: List<String>): String =
        "${normalizeType(type)}|${normalizeId(id)}|${normalizeGenres(genres)}"

    private data class Entry(val type: String, val id: String, val genres: Set<String>)

    private fun decode(raw: String): Entry? {
        val parts = raw.split('|')
        if (parts.size < 2) return null
        val type = parts[0].trim().lowercase().ifBlank { return null }
        val id = parts[1].trim().lowercase().ifBlank { return null }
        val genres = parts.getOrNull(2).orEmpty()
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        return Entry(type, id, genres)
    }

    private fun readSet(profileId: Int, key: String): Set<String> =
        NotflixProfileStorage.loadStringSet(profileId, key).orEmpty()

    private fun writeSets(profileId: Int, likes: Set<String>, dislikes: Set<String>) {
        NotflixProfileStorage.saveStringSet(profileId, LIKES_KEY, likes)
        NotflixProfileStorage.saveStringSet(profileId, DISLIKES_KEY, dislikes)
        _revision.update { it + 1 }
    }

    fun get(profileId: Int, type: String, id: String): NotflixTitleFeedback {
        val normType = normalizeType(type)
        val normId = normalizeId(id)
        if (normId.isEmpty()) return NotflixTitleFeedback.NONE
        if (readSet(profileId, LIKES_KEY).any { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }) {
            return NotflixTitleFeedback.LIKE
        }
        if (readSet(profileId, DISLIKES_KEY).any { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }) {
            return NotflixTitleFeedback.DISLIKE
        }
        return NotflixTitleFeedback.NONE
    }

    fun toggleLike(profileId: Int, type: String, id: String, genres: List<String> = emptyList()) {
        val normType = normalizeType(type)
        val normId = normalizeId(id)
        if (normId.isEmpty()) return
        val likes = readSet(profileId, LIKES_KEY).toMutableSet()
        val dislikes = readSet(profileId, DISLIKES_KEY).toMutableSet()
        val wasLiked = likes.removeAll { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }
        dislikes.removeAll { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }
        if (!wasLiked) {
            likes += encode(normType, normId, genres)
        }
        writeSets(profileId, likes, dislikes)
    }

    fun toggleDislike(profileId: Int, type: String, id: String, genres: List<String> = emptyList()) {
        val normType = normalizeType(type)
        val normId = normalizeId(id)
        if (normId.isEmpty()) return
        val likes = readSet(profileId, LIKES_KEY).toMutableSet()
        val dislikes = readSet(profileId, DISLIKES_KEY).toMutableSet()
        likes.removeAll { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }
        val wasDisliked = dislikes.removeAll { decode(it)?.let { e -> e.type == normType && e.id == normId } == true }
        if (!wasDisliked) {
            dislikes += encode(normType, normId, genres)
        }
        writeSets(profileId, likes, dislikes)
    }

    fun likedEntries(profileId: Int): List<Pair<String, String>> =
        readSet(profileId, LIKES_KEY).mapNotNull { decode(it)?.let { e -> e.type to e.id } }

    fun dislikedEntries(profileId: Int): List<Pair<String, String>> =
        readSet(profileId, DISLIKES_KEY).mapNotNull { decode(it)?.let { e -> e.type to e.id } }

    fun dislikedIds(profileId: Int): Set<String> =
        readSet(profileId, DISLIKES_KEY).mapNotNullTo(mutableSetOf()) { decode(it)?.id }

    fun likedGenres(profileId: Int): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        readSet(profileId, LIKES_KEY).forEach { raw ->
            decode(raw)?.genres?.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 }
        }
        return counts
    }

    fun dislikedGenres(profileId: Int): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        readSet(profileId, DISLIKES_KEY).forEach { raw ->
            decode(raw)?.genres?.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 }
        }
        return counts
    }
}
