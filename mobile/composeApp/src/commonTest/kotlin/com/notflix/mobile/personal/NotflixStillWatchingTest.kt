package com.notflix.mobile.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixStillWatchingTest {
    private fun gate(
        enabled: Boolean = true,
        autoPlay: Boolean = true,
        aired: Boolean = true,
        count: Int = 3,
        threshold: Int = 3,
    ) = NotflixStillWatchingRules.shouldEnterStillWatchingPrompt(enabled, autoPlay, aired, count, threshold)

    @Test
    fun gating_is_false_when_the_setting_is_off() = assertFalse(gate(enabled = false, count = 5))

    @Test
    fun gating_is_false_when_auto_play_of_the_next_episode_is_off() = assertFalse(gate(autoPlay = false, count = 5))

    @Test
    fun gating_is_false_when_the_next_episode_has_not_aired() = assertFalse(gate(aired = false, count = 5))

    @Test
    fun gating_is_false_below_the_threshold() = assertFalse(gate(count = 2))

    @Test
    fun gating_is_true_when_every_condition_is_met() = assertTrue(gate(count = 3))

    @Test
    fun an_episode_the_user_started_resets_the_count_and_one_that_started_by_itself_adds_one() {
        assertEquals(0, NotflixStillWatchingRules.nextConsecutiveAutoPlayCount(currentCount = 5, isAutoPlay = false))
        assertEquals(4, NotflixStillWatchingRules.nextConsecutiveAutoPlayCount(currentCount = 3, isAutoPlay = true))
        assertEquals(1, NotflixStillWatchingRules.nextConsecutiveAutoPlayCount(currentCount = 0, isAutoPlay = true))
    }

    @Test
    fun the_threshold_stays_between_2_and_6_and_defaults_to_3() {
        assertEquals(3, NotflixStillWatchingRules.coerceThreshold(null))
        assertEquals(2, NotflixStillWatchingRules.coerceThreshold(0))
        assertEquals(6, NotflixStillWatchingRules.coerceThreshold(40))
        assertEquals(4, NotflixStillWatchingRules.coerceThreshold(4))
    }

    @Test
    fun the_session_count_follows_the_rule_and_reset_clears_it() {
        NotflixStillWatching.reset()
        NotflixStillWatching.noteNextEpisodeStarted(automatic = true)
        NotflixStillWatching.noteNextEpisodeStarted(automatic = true)
        assertEquals(2, NotflixStillWatching.consecutiveAutoPlayCount)
        NotflixStillWatching.noteNextEpisodeStarted(automatic = false)
        assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
        NotflixStillWatching.noteNextEpisodeStarted(automatic = true)
        NotflixStillWatching.reset()
        assertEquals(0, NotflixStillWatching.consecutiveAutoPlayCount)
    }

    private fun recs(
        type: String?, resolved: Boolean, aired: Boolean?, available: Boolean? = null, released: String? = "", enabled: Boolean = true,
    ) = NotflixPostPlayRules.shouldUsePostPlayRecommendation(type, resolved, aired, available, released, enabled)

    @Test
    fun movies_always_use_recommendations_unless_the_setting_is_off() {
        assertTrue(recs("movie", resolved = false, aired = null))
        assertFalse(recs("movie", resolved = false, aired = null, enabled = false))
    }

    @Test
    fun series_use_recommendations_when_the_next_episode_is_unaired_or_missing() {
        assertTrue(recs("series", resolved = true, aired = false))
        assertTrue(recs("tv", resolved = true, aired = null))
    }

    @Test
    fun series_keep_the_episode_flow_when_the_next_episode_has_aired_and_wait_for_the_metadata() {
        assertFalse(recs("series", resolved = true, aired = true))
        assertFalse(recs("series", resolved = false, aired = null))
    }

    @Test
    fun other_types_never_use_them() {
        assertFalse(recs("anime", resolved = true, aired = null))
        assertFalse(recs(null, resolved = true, aired = null))
    }
}
