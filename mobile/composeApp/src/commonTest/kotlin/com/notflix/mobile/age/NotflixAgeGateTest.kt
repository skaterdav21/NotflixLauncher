package com.notflix.mobile.age

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixAgeGateTest {

    @kotlin.test.Test
    fun kidsPresetMatchesTvAndRequiresPrimaryPinToChangeOrLeave() {
        kotlin.test.assertTrue(isKidsProfile(AgeLevel.TP))
        kotlin.test.assertFalse(isKidsProfile(AgeLevel.A7))
        kotlin.test.assertFalse(isKidsProfile(null))
        kotlin.test.assertTrue(requiresPrimaryPin(true, changingAgeLimit = true, leavingLimitedProfile = false))
        kotlin.test.assertTrue(requiresPrimaryPin(true, changingAgeLimit = false, leavingLimitedProfile = true))
        kotlin.test.assertFalse(requiresPrimaryPin(false, changingAgeLimit = true, leavingLimitedProfile = true))
    }

    private class FakeSource(var lookup: AgeRatingLookup = AgeRatingLookup(AgeLevel.A16, cacheable = true)) : AgeRatingSource {
        var calls = 0
        override suspend fun lookup(apiType: String, id: String): AgeRatingLookup {
            calls++
            return lookup
        }
    }

    @Test
    fun uses_the_title_own_rating_without_asking_the_source() = runTest {
        val source = FakeSource()
        assertEquals(AgeLevel.A12, AgeRatingResolver(source).resolve("movie", "tt1", "+12"))
        assertEquals(0, source.calls)
    }

    @Test
    fun falls_back_to_the_source_and_keeps_the_answer() = runTest {
        val source = FakeSource()
        val resolver = AgeRatingResolver(source)
        assertEquals(AgeLevel.A16, resolver.resolve("movie", "tt1"))
        assertEquals(AgeLevel.A16, resolver.resolve("movie", "tt1"))
        assertEquals(1, source.calls)
        assertEquals(AgeLevel.A16, resolver.known(ageRatingKey("movie", "tt1")))
    }

    @Test
    fun an_answer_that_is_not_cacheable_is_asked_again() = runTest {
        val source = FakeSource(AgeRatingLookup(null, cacheable = false))
        val resolver = AgeRatingResolver(source)
        assertNull(resolver.resolve("movie", "tt1"))
        assertNull(resolver.resolve("movie", "tt1"))
        assertEquals(2, source.calls)
        assertFalse(resolver.contains(ageRatingKey("movie", "tt1")))
    }

    @Test
    fun a_failing_source_gives_no_rating_and_is_not_remembered() = runTest {
        var calls = 0
        val resolver = AgeRatingResolver { _, _ ->
            calls++
            error("offline")
        }
        assertNull(resolver.resolve("movie", "tt1"))
        assertNull(resolver.resolve("movie", "tt1"))
        assertEquals(2, calls)
    }

    @Test
    fun concurrent_requests_for_the_same_title_are_coalesced() = runTest {
        val source = FakeSource()
        val resolver = AgeRatingResolver(source)
        coroutineScope { (1..8).map { async { resolver.resolve("movie", "tt1") } }.awaitAll() }
        assertEquals(1, source.calls)
    }

    @Test
    fun a_stored_limit_that_is_corrupt_or_unknown_applies_TP_never_no_limit() {
        assertNull(ageLimitFromStored(null))
        assertEquals(AgeLevel.A12, ageLimitFromStored("A12"))
        assertEquals(AgeLevel.TP, ageLimitFromStored("PEGI3"))
        assertEquals(AgeLevel.TP, ageLimitFromStored(""))
    }

    @Test
    fun the_kids_ceiling_lets_in_own_and_known_TP_ratings_only() {
        val gate = AgeGateSnapshot(AgeLevel.TP, mapOf(ageRatingKey("movie", "rated-by-source") to AgeLevel.TP))
        val allowed = listOf("own-tp" to "TP", "adult" to "16", "unknown" to null, "rated-by-source" to null)
            .filter { (id, own) -> gate.allows("movie", id, own) }
            .map { it.first }
        assertEquals(listOf("own-tp", "rated-by-source"), allowed)
    }

    @Test
    fun without_a_limit_everything_passes_even_unrated_titles() {
        assertTrue(AgeGateSnapshot(null).allows("movie", "tt1", null))
    }
}
