package com.nuvio.tv.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Typography
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** No text style falls back to the system's font: a style left out of the app's list is drawn in that one. */
@OptIn(ExperimentalTvMaterial3Api::class)
class AppFontTest {
    /** The phone library's MaterialTheme has its own text styles, in the system's font: pages take the TV one's. */
    @Test
    fun `no page takes its text styles from the phone library`() {
        val roots = listOf("src/main/java", "app/src/main/java", "../music-tv/kotlin", "music-tv/kotlin").map(::File).filter { it.isDirectory }
        val files = roots.flatMap { root -> root.walkTopDown().filter { it.extension == "kt" } }
        assertTrue("No source found to look through", files.size > 100)
        assertEquals(emptyList<String>(), files.filter { "androidx.compose.material3.MaterialTheme" in it.readText() }.map { it.name })
    }

    private fun Typography.styles(): Map<String, TextStyle> = mapOf(
        "displayLarge" to displayLarge, "displayMedium" to displayMedium, "displaySmall" to displaySmall,
        "headlineLarge" to headlineLarge, "headlineMedium" to headlineMedium, "headlineSmall" to headlineSmall,
        "titleLarge" to titleLarge, "titleMedium" to titleMedium, "titleSmall" to titleSmall,
        "bodyLarge" to bodyLarge, "bodyMedium" to bodyMedium, "bodySmall" to bodySmall,
        "labelLarge" to labelLarge, "labelMedium" to labelMedium, "labelSmall" to labelSmall
    )

    @Test
    fun `every style is drawn in the font picked in Settings`() {
        for (family in listOf(InterFamily, DMSansFamily, OpenSansFamily)) {
            buildNuvioTypography(family).styles().forEach { (name, style) -> assertEquals(name, family, style.fontFamily) }
        }
    }

    @Test
    fun `a theme's heading font covers every large title`() {
        val styles = buildNuvioTypography(InterFamily).withHeadings(RobotoFlexFamily).styles()
        val headings = styles.filterKeys { it.startsWith("display") || it.startsWith("headline") || it == "titleLarge" }
        headings.forEach { (name, style) -> assertEquals(name, RobotoFlexFamily, style.fontFamily) }
    }
}
