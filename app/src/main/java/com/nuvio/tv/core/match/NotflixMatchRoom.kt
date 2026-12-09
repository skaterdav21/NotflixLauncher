package com.nuvio.tv.core.match

import java.security.SecureRandom

/** One title in the shared deck. [type] is the Stremio api type ("movie" or "series"). */
data class MatchCard(
    val id: String,
    val type: String,
    val title: String,
    val year: String?,
    val poster: String?,
    val backdrop: String?,
    val overview: String?,
    val genres: List<String> = emptyList(),
)

enum class MatchPhase { LOBBY, VOTING, MATCH, RESULTS, ENDED }

data class MatchMemberView(val id: String, val name: String, val voted: Int, val active: Boolean)

data class MatchSnapshot(
    val version: Long,
    val phase: MatchPhase,
    val members: List<MatchMemberView>,
    val deckSize: Int,
    val matchIndex: Int?,
    /** Deck indexes with the most likes, best first (only in RESULTS). */
    val results: List<Int>,
    val likes: Map<Int, Int>,
)

/**
 * A Match room hosted by the TV. Everything lives in memory and dies with the screen.
 * A member who stops polling for [presenceTimeoutMs] no longer blocks unanimity.
 */
class NotflixMatchRoom(
    val token: String,
    val deck: List<MatchCard>,
    private val maxMembers: Int = 12,
    private val presenceTimeoutMs: Long = 20_000,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Member(val id: String, val name: String, var lastSeen: Long) {
        val votes = HashMap<Int, Boolean>()
    }

    private val members = LinkedHashMap<String, Member>()
    private val dismissed = HashSet<Int>()
    private var phase = MatchPhase.LOBBY
    private var matchIndex: Int? = null
    private var results: List<Int> = emptyList()
    private var version = 0L

    /** Returns the new member id, or null when the room is full or over. */
    @Synchronized
    fun join(name: String): String? {
        if (phase == MatchPhase.ENDED || members.size >= maxMembers) return null
        val clean = name.replace(Regex("[\\p{Cntrl}<>]"), "").trim().take(MAX_NAME).ifBlank { "?" }
        val id = newId(10)
        members[id] = Member(id, clean, now())
        changed()
        evaluate()
        return id
    }

    @Synchronized
    fun touch(memberId: String): Boolean {
        val member = members[memberId] ?: return false
        member.lastSeen = now()
        evaluate()
        return true
    }

    /** Re-checks the room when someone may have left. */
    @Synchronized
    fun tick() = evaluate()

    @Synchronized
    fun start(): Boolean {
        if (phase != MatchPhase.LOBBY || members.isEmpty()) return false
        phase = MatchPhase.VOTING
        changed()
        evaluate()
        return true
    }

    @Synchronized
    fun vote(memberId: String, index: Int, like: Boolean): Boolean {
        val member = members[memberId] ?: return false
        if (index !in deck.indices || phase == MatchPhase.LOBBY || phase == MatchPhase.ENDED) return false
        member.lastSeen = now()
        if (member.votes[index] == like) return true
        member.votes[index] = like
        changed()
        evaluate()
        return true
    }

    /** Host rejected the current Match: keep voting without it. */
    @Synchronized
    fun keepLooking() {
        val current = matchIndex
        if (phase != MatchPhase.MATCH && phase != MatchPhase.RESULTS) return
        current?.let(dismissed::add)
        dismissed.addAll(results)
        matchIndex = null
        results = emptyList()
        phase = MatchPhase.VOTING
        changed()
        evaluate()
    }

    @Synchronized
    fun end() {
        if (phase == MatchPhase.ENDED) return
        phase = MatchPhase.ENDED
        changed()
    }

    @Synchronized
    fun nextIndexFor(memberId: String): Int? {
        val member = members[memberId] ?: return null
        return deck.indices.firstOrNull { it !in member.votes }
    }

    @Synchronized
    fun snapshot(): MatchSnapshot {
        val t = now()
        return MatchSnapshot(
            version = version,
            phase = phase,
            members = members.values.map { MatchMemberView(it.id, it.name, it.votes.size, t - it.lastSeen <= presenceTimeoutMs) },
            deckSize = deck.size,
            matchIndex = matchIndex,
            results = results,
            likes = likeCounts(),
        )
    }

    private fun likeCounts(): Map<Int, Int> {
        val counts = HashMap<Int, Int>()
        members.values.forEach { m -> m.votes.forEach { (i, like) -> if (like) counts[i] = (counts[i] ?: 0) + 1 } }
        return counts
    }

    private fun evaluate() {
        if (phase != MatchPhase.VOTING) return
        val t = now()
        val active = members.values.filter { t - it.lastSeen <= presenceTimeoutMs }
        if (active.isEmpty()) return
        val match = deck.indices.firstOrNull { i -> i !in dismissed && active.all { it.votes[i] == true } }
        if (match != null) {
            matchIndex = match
            phase = MatchPhase.MATCH
            changed()
            return
        }
        if (active.all { m -> deck.indices.all { it in m.votes } }) {
            results = likeCounts().filterKeys { it !in dismissed }.entries
                .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
                .take(3)
                .map { it.key }
            phase = MatchPhase.RESULTS
            changed()
        }
    }

    private fun changed() {
        version++
    }

    companion object {
        const val MAX_NAME = 20
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val random = SecureRandom()

        fun newId(length: Int = 8): String = buildString(length) {
            repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
        }
    }
}
