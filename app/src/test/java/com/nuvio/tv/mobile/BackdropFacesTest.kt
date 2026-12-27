package com.nuvio.tv.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropFacesTest {
    private val even = BackdropFocusProfile(FloatArray(96) { 1f / 96 })

    private fun shown(profile: BackdropFocusProfile, x: Float): Boolean {
        val start = (1f - VISIBLE) * (1f + profile.horizontalBias(VISIBLE)) / 2f
        return x in start..(start + VISIBLE)
    }

    @Test
    fun `a face far to one side is in the frame`() {
        assertTrue(!shown(even, 0.18f))
        assertTrue(shown(even.withFaces(listOf(BackdropFace(0.18f, 0.042f))), 0.18f))
        assertTrue(shown(even.withFaces(listOf(BackdropFace(0.85f, 0.042f))), 0.85f))
    }

    @Test
    fun `a face is not left at the edge of the frame`() {
        val start = (1f - VISIBLE) * (1f + even.withFaces(listOf(BackdropFace(0.18f, 0.042f))).horizontalBias(VISIBLE)) / 2f
        assertTrue((0.18f - start) / VISIBLE in 0.3f..0.7f)
    }

    @Test
    fun `of two faces far apart the larger one is framed`() {
        assertTrue(shown(even.withFaces(listOf(BackdropFace(0.1f, 0.03f), BackdropFace(0.9f, 0.08f))), 0.9f))
    }

    @Test
    fun `a face does not outweigh a much stronger subject`() {
        val right = BackdropFocusProfile(FloatArray(96) { if (it >= 60) 1f / 36 else 0f })
        assertEquals(right.horizontalBias(VISIBLE), right.withFaces(listOf(BackdropFace(0.05f, 0.04f))).horizontalBias(VISIBLE), 0f)
    }

    @Test
    fun `without faces nothing changes`() {
        assertSame(even, even.withFaces(emptyList()))
    }

    private companion object {
        const val VISIBLE = 0.42f
    }
}
