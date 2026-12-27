package com.nuvio.tv.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A page added with Navigation's own `composable` has no room for the phone's bottom bar: its last rows are under it. */
class PhonePagesLeaveRoomTest {
    @Test
    fun `every page of the app is added with mobilePage`() {
        val folder = File("src/main/java/com/nuvio/tv/ui/navigation")
        val files = folder.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue(files.size > 5)
        // DetailChildHost's pages are inside a title's page, which has the room already.
        val plain = files.filter { "import androidx.navigation.compose.composable\n" in it.readText().replace("\r\n", "\n") }.map { it.name }
        assertEquals(listOf("DetailChildHost.kt"), plain)
    }
}
