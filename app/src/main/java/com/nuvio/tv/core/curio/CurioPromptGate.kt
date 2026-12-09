package com.nuvio.tv.core.curio

/**
 * When the "How was it?" card is allowed to appear at the end of playback.
 *
 * The whole point is that it asks rarely and only when the answer means something. Asking after
 * every episode would be noise, so a series is asked about once, at the end of a season.
 */
internal object CurioPromptGate {

    /**
     * @param isMovie true for a film, false for an episode
     * @param hasNextEpisode whether the player found another episode to play. False means this was
     *   the end of a season or the end of the show, which is the only time a series is asked about.
     * @param episodesWatched how many episodes of this show this profile has finished. One episode
     *   is not enough to judge a show.
     * @param reachedEnd whether playback finished or was left in the last stretch (credits).
     * @param suppressedByPlayer busy states where a question would be in the way: Live TV, party
     *   sync, locked controls.
     */
    fun shouldAsk(
        isMovie: Boolean,
        hasNextEpisode: Boolean,
        episodesWatched: Int = 0,
        reachedEnd: Boolean,
        suppressedByPlayer: Boolean = false,
    ): Boolean {
        if (suppressedByPlayer) return false
        if (!reachedEnd) return false
        if (isMovie) return true
        // A series is asked about only when nothing follows, and only once enough of it has been
        // watched to have an opinion.
        return !hasNextEpisode && episodesWatched >= CURIO_PROMPT_MIN_EPISODES
    }

    /**
     * The key held in the prompted list for a film, or for one season of a show.
     *
     * Kept separate from the reaction key: the question is per season, but the answer applies to
     * the whole show, so rating season three does not bring the question back for season four.
     */
    fun promptKey(kind: CurioKind, id: String, season: Int? = null): String =
        if (kind == CurioKind.Series && season != null) "${kind.key}:${id.trim().lowercase()}:season:$season"
        else "${kind.key}:${id.trim().lowercase()}"

    /** The key a reaction is stored under: always the whole title, never one season. */
    fun reactionKey(kind: CurioKind, id: String): String = "${kind.key}:${id.trim().lowercase()}"
}

/** One episode is not a taste; a few episodes is. */
internal const val CURIO_PROMPT_MIN_EPISODES = 3
