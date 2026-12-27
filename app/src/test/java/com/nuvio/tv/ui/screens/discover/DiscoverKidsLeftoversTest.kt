package com.nuvio.tv.ui.screens.discover

import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.discover.DiscoverMixPreview
import com.nuvio.tv.core.discover.DiscoverMixRecipe
import com.nuvio.tv.core.discover.DiscoverReadyMixBuilder
import com.nuvio.tv.core.discover.DiscoverWidened
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DiscoverKidsLeftoversTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val builder = mockk<DiscoverReadyMixBuilder>()
    private val nothing = DiscoverMixPreview(emptyList(), DiscoverWidened.NONE, true)

    @Test
    fun `Mix your own on a limited profile waits for the limit before its first preview`() = runTest(mainDispatcherRule.dispatcher) {
        val answer = CompletableDeferred<Boolean>()
        coEvery { builder.limited() } coAnswers { answer.await() }
        coEvery { builder.preview(any(), any(), any()) } returns nothing

        val model = DiscoverMixOwnViewModel(SavedStateHandle(), builder)
        advanceUntilIdle()
        coVerify(exactly = 0) { builder.preview(any(), any(), any()) }

        answer.complete(true)
        advanceUntilIdle()
        coVerify(exactly = 1) { builder.preview(match { it.family }, any(), any()) }
        coVerify(exactly = 0) { builder.preview(match { !it.family }, any(), any()) }
        assertTrue(model.state.value.recipe.family)
        assertEquals(false, model.state.value.finding)
    }

    @Test
    fun `Mix your own without a limit previews the recipe as it came`() = runTest(mainDispatcherRule.dispatcher) {
        coEvery { builder.limited() } returns false
        coEvery { builder.preview(any(), any(), any()) } returns nothing

        DiscoverMixOwnViewModel(SavedStateHandle(), builder)
        advanceUntilIdle()
        coVerify(exactly = 1) { builder.preview(DiscoverMixRecipe(), any(), any()) }
    }

    @Test
    fun `a choice made before the limit answers is previewed again as a family recipe`() = runTest(mainDispatcherRule.dispatcher) {
        val answer = CompletableDeferred<Boolean>()
        coEvery { builder.limited() } coAnswers { answer.await() }
        coEvery { builder.preview(any(), any(), any()) } returns nothing

        val model = DiscoverMixOwnViewModel(SavedStateHandle(), builder)
        val blend = com.nuvio.tv.core.discover.DiscoverMixBlend.entries.last()
        model.change { it.copy(blend = blend) }
        answer.complete(true)
        advanceUntilIdle()
        assertEquals(DiscoverMixRecipe(blend = blend, family = true), model.state.value.recipe)
        assertEquals(false, model.state.value.finding)
        coVerify(exactly = 0) { builder.preview(match { !it.family }, any(), any()) }
    }

    @Test
    fun `the who chip names Family night when nobody else is ticked`() {
        assertEquals(DiscoverWhoLabel.JUST_ME, discoverWhoLabel(0, family = false))
        assertEquals(DiscoverWhoLabel.FAMILY, discoverWhoLabel(0, family = true))
        assertEquals(DiscoverWhoLabel.WITH_ONE, discoverWhoLabel(1, family = true))
        assertEquals(DiscoverWhoLabel.COUNT, discoverWhoLabel(2, family = false))
    }

    @Test
    fun `Mix it pressed before the limit answers waits and builds a family mix`() = runTest(mainDispatcherRule.dispatcher) {
        val answer = CompletableDeferred<Boolean>()
        coEvery { builder.limited() } coAnswers { answer.await() }
        coEvery { builder.preview(any(), any(), any()) } returns nothing
        coEvery { builder.own(any(), any()) } returns null

        val model = DiscoverMixOwnViewModel(SavedStateHandle(), builder)
        model.mixIt("Mine")
        advanceUntilIdle()
        coVerify(exactly = 0) { builder.own(any(), any()) }

        answer.complete(true)
        advanceUntilIdle()
        coVerify(exactly = 1) { builder.own(match { it.family }, "Mine") }
    }

    @Test
    fun `a forced family recipe drops a mood Family night does not offer`() {
        val dark = com.nuvio.tv.core.discover.DISCOVER_NOT_FAMILY_FEELS.first()
        assertEquals(com.nuvio.tv.core.discover.DiscoverMixFeel.ANY, discoverFamilyRecipe(DiscoverMixRecipe(feel = dark)).feel)
        val kept = com.nuvio.tv.core.discover.DiscoverMixFeel.entries.first {
            it != com.nuvio.tv.core.discover.DiscoverMixFeel.ANY && it !in com.nuvio.tv.core.discover.DISCOVER_NOT_FAMILY_FEELS
        }
        assertEquals(DiscoverMixRecipe(feel = kept, family = true), discoverFamilyRecipe(DiscoverMixRecipe(feel = kept)))
    }

    @Test
    fun `an empty build is not tried again for half an hour, then it is`() {
        var clock = 1_000L
        val empty = com.nuvio.tv.core.discover.DiscoverEmptyBuilds { clock }
        assertEquals(false, empty.recent("1|ready_x|true|PG"))
        empty.remember("1|ready_x|true|PG")
        clock += com.nuvio.tv.core.discover.DiscoverEmptyBuilds.WAIT_MS - 1
        assertTrue(empty.recent("1|ready_x|true|PG"))
        assertEquals(false, empty.recent("1|ready_x|false|PG"))
        clock += 1
        assertEquals(false, empty.recent("1|ready_x|true|PG"))
    }
}
