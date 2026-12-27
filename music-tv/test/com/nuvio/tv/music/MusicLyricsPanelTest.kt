package com.nuvio.tv.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.lyrics.LyricLine
import com.nuvio.tv.ui.screens.home.LayoutTestApp
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = LayoutTestApp::class)
class MusicLyricsPanelTest {
    @get:Rule val compose = createComposeRule()

    private fun lines(vararg text: String, from: Long = 0L) = text.mapIndexed { index, line -> LyricLine(from + index * 1_000L, line) }

    private fun bounds(line: Int) = compose.onNodeWithText("Line number $line").getUnclippedBoundsInRoot()

    @Test
    fun `the line in focus stays in the middle with two on each side`() {
        val words = List(12) { "Line number $it" }.toTypedArray()
        var position by mutableLongStateOf(0L)
        val state = MusicLyricsViewModel.State.Ready(MusicLyricsRepository.Lyrics("LRCLIB", lines(*words, from = 5_000L)))
        compose.setContent { NuvioTheme { Box(Modifier.size(460.dp, 430.dp)) { LyricsPanel(state, position, LyricsSize.SIDE) } } }
        fun assertFocus(line: Int) {
            compose.waitForIdle()
            val middle = bounds(line).let { (it.top + it.bottom) / 2 }
            assertTrue("line $line is at $middle", middle in 210.dp..220.dp)
            for (other in words.indices) {
                val node = compose.onNodeWithText("Line number $other")
                if (other in line - 2..line + 2) bounds(other).let { assertTrue("line $other: $it", it.top >= 0.dp && it.bottom <= 430.dp) }
                else node.assertDoesNotExist()
            }
        }
        assertFocus(0) // before the singing starts
        position = 9_000L
        assertFocus(4)
        position = 10_000L
        assertFocus(5)
        position = 99_000L
        assertFocus(11)
    }

    @Test
    fun `the line coming up is in focus before the singing and during an instrumental stretch`() {
        val song = lines("", "a", "b", "", "c", "")
        assertEquals(listOf(0, 0, 1, 2, 2, 2), song.map { lyricInFocus(song, it.timeMs) })
        assertEquals(0, lyricInFocus(lines("a", "b", from = 9_000L), 0L))
        assertEquals(listOf("a", "b", "c"), readLines(song).map { it.text })
    }

    @Test
    fun `long lines make the lyrics smaller instead of leaving some out`() {
        assertEquals(1f, lyricFit({ s -> List(5) { 40f * s } }, gap = 20f, room = 400f))
        assertEquals(0.8f, lyricFit({ s -> List(5) { 80f * s } }, gap = 20f, room = 400f))
    }
}
