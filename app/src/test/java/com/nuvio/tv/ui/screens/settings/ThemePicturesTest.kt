package com.nuvio.tv.ui.screens.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.theme.NuvioTheme
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The page with every shared part, compared with a saved picture of it in each theme (docs/THEMES.md): a part whose size,
 * colour, corner or highlight changed shows up here, whichever page it was changed for.
 *
 * Meant to change it? Delete the theme's picture in src/test/resources/theme-pictures and run this: it saves the new
 * one and fails once. Look at it before committing it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h1900dp-port-television-mdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemePicturesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `Classic looks as it did`() = compare(AppSkin.CLASSIC)

    @Test fun `Glass looks as it did`() = compare(AppSkin.GLASS)

    @Test fun `Material looks as it did`() = compare(AppSkin.MATERIAL)

    private fun compare(id: AppSkin) {
        val now = picture(id)
        val name = "${id.name.lowercase()}.png"
        val saved = File("src/test/resources/theme-pictures", name)
        if (!saved.exists()) {
            save(now, saved)
            fail("There was no picture of $name: saved one. Look at it, commit it, and run this again.")
        }
        val before = BitmapFactory.decodeFile(saved.path)
        val new = File("build/theme-pictures", name)
        if (before.width != now.width || before.height != now.height) {
            save(now, new)
            fail("$name is ${before.width}x${before.height}, the page now ${now.width}x${now.height}")
        }
        val rows = changedRows(before, now)
        if (rows.sum() > MOST_CHANGED) save(now, new)
        assertTrue(
            "$name: ${rows.sum()} dots changed, between ${rows.indexOfFirst { it > 0 }} and ${rows.indexOfLast { it > 0 }} down the page. " +
                "Compare ${saved.path} with ${new.path}",
            rows.sum() <= MOST_CHANGED
        )
    }

    private fun picture(id: AppSkin): Bitmap {
        lateinit var view: View
        compose.mainClock.autoAdvance = false // The spinner never stops
        compose.setContent {
            view = LocalView.current
            NuvioTheme { ThemeSamplePage({}, id) }
        }
        // Glass blurs its copy of the window on another thread and then fades it in: give it real time as well,
        // or the picture depends on how busy the machine is.
        // The clock still ends at 600 ms, where the saved pictures have the spinner.
        repeat(15) { Thread.sleep(20); compose.mainClock.advanceTimeBy(16) }
        compose.mainClock.advanceTimeBy(360)
        return compose.runOnIdle { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) } }
    }

    /** How many dots of each row are clearly another colour. */
    private fun changedRows(before: Bitmap, now: Bitmap): IntArray {
        val a = IntArray(before.width)
        val b = IntArray(before.width)
        return IntArray(before.height) { y ->
            before.getPixels(a, 0, a.size, 0, y, a.size, 1)
            now.getPixels(b, 0, b.size, 0, y, b.size, 1)
            a.indices.count { x -> listOf(0, 8, 16).any { abs((a[x] shr it and 0xFF) - (b[x] shr it and 0xFF)) > CLEARLY } }
        }
    }

    private fun save(picture: Bitmap, to: File) {
        to.parentFile?.mkdirs()
        to.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        /** Less than this in a colour is not a change anyone sees. */
        const val CLEARLY = 6
        const val MOST_CHANGED = 40
    }
}
