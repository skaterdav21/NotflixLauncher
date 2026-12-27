package com.nuvio.tv.core.discover

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiscoverProfileFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val engine = mockk<DiscoverEngine>(relaxed = true)
    private val spend = mockk<com.nuvio.tv.core.discover.ask.AskSpend>(relaxed = true)
    private val ratingLimit = mockk<com.nuvio.tv.core.ratinglimit.RatingLimitGate>(relaxed = true)

    private fun files(): DiscoverProfileFiles {
        val context = mockk<Context> { every { filesDir } returns folder.root }
        return DiscoverProfileFiles(context, dagger.Lazy { engine }, spend, dagger.Lazy { ratingLimit })
    }

    private fun seed(): File {
        val discover = File(folder.root, "discover").apply { mkdirs() }
        listOf(2, 3).forEach { id -> listOf("pool", "ai", "taste", "shown", "mood_ai").forEach { File(discover, "${it}_$id.json").writeText("{}") } }
        File(discover, "facts.json").writeText("[]")
        return discover
    }

    private fun left(discover: File) = discover.list().orEmpty().sorted()

    @Test
    fun `deleting a profile removes only its Discover files`() {
        val discover = seed()
        files().removeProfile(2)
        assertEquals(listOf("ai_3.json", "facts.json", "mood_ai_3.json", "pool_3.json", "shown_3.json", "taste_3.json"), left(discover))
        verify { engine.forget(2); spend.forget(2); ratingLimit.forgetProfile(2) }
    }

    @Test
    fun `signing out removes every Discover file`() {
        val discover = seed()
        File(discover, "opened.txt").writeText("movie:1\n")
        files().clearAllProfiles()
        assertFalse(discover.exists())
        verify { engine.forget(null); spend.forget(null); ratingLimit.forgetAll() }
    }

    @Test
    fun `a profile with no Discover files is fine`() {
        files().removeProfile(4)
        verify { engine.forget(4) }
    }
}
