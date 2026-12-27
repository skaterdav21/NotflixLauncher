package com.nuvio.tv.ui.screens.discover

import android.content.Context
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.discover.DiscoverCatalogProvider
import com.nuvio.tv.core.discover.DiscoverLeaveOut
import com.nuvio.tv.core.discover.DiscoverSliceGroup
import com.nuvio.tv.core.discover.DiscoverSlices
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiscoverPickerViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

    @Test
    fun `a Leave out value that arrives inside init builds the tiles without a crash`() {
        val context = mockk<Context>(relaxed = true) {
            every { getString(any()) } returns "text"
            every { getString(any(), *anyVararg()) } returns "text"
        }
        val provider = mockk<DiscoverCatalogProvider>(relaxed = true) {
            every { leaveOutNow } returns flowOf(DiscoverLeaveOut())
            every { offered(any(), any()) } returns true
            every { bundledCover(any()) } returns "cover"
        }

        val state = DiscoverPickerViewModel(context, provider, mockk(relaxed = true)).state.value

        assertEquals(DiscoverSliceGroup.MOOD, state.group)
        assertEquals(DiscoverSlices.inGroup(DiscoverSliceGroup.MOOD).map { it.id }, state.tiles.map { it.id })
    }
}
