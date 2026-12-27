package com.nuvio.tv.ui.util

import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RegionalDateTest {
    private val day = LocalDate.of(2026, 12, 24)
    private fun write(parts: String, locale: Locale) = day.format(DateTimeFormatter.ofPattern(datePattern(parts, locale), locale))

    @Test
    fun `the month comes first in the US and the day comes first in the UK`() {
        assertEquals("Thu, Dec 24", write("EEEdMMM", Locale.US))
        assertEquals("Dec 24, 2026", write("dMMMy", Locale.US))
        assertEquals("December 2026", write("MMMMy", Locale.US))
        val uk = write("EEEdMMM", Locale.UK)
        assertTrue(uk, uk.indexOf("24") < uk.indexOf("Dec"))
    }

    @Test
    fun `every language the app has can write every date the app uses`() {
        val languages = java.io.File("src/main/res").list()!!.filter { it.matches(Regex("values-(b\\+.*|[a-z]{2}(-r[A-Z]{2})?)")) }
            .map { Locale.forLanguageTag(it.removePrefix("values-").removePrefix("b+").replace('+', '-').replace("-r", "-")) } + Locale.US
        assertTrue(languages.size > 30)
        for (locale in languages) for (parts in listOf("EEEdMMM", "EEEEdMMM", "EEEEdMMMM", "dMMM", "dMMMM", "EEEdMMMy", "dMMMy", "MMMMy")) {
            assertTrue("$locale $parts", write(parts, locale).isNotBlank())
            if (parts != "MMMMy") assertTrue("$locale $parts", datePattern(parts, locale).contains('d'))
        }
    }

    @Test
    @Config(sdk = [34])
    fun `the clock's line takes it too`() {
        val line = SimpleDateFormat(datePattern("EEEdMMM", Locale.US) + " · h:mm a", Locale.US).format(java.util.Date(126, 11, 24, 20, 5))
        assertEquals("Thu, Dec 24 · 8:05 PM", line)
    }

    @Test
    fun `a week is written once per month`() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        fun week(from: LocalDate) = dateRange(app, from, from.plusDays(6)).replace(Regex("[\\u2009\\u00a0\\u202f]"), " ")
        assertEquals("December 21 – 27", week(LocalDate.of(2026, 12, 21)))
        assertEquals("Sep 28 – Oct 4", week(LocalDate.of(2026, 9, 28)))
    }
}
