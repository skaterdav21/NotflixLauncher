package com.nuvio.tv.ui.theme

import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A profile's added themes. */
class MyThemesTest {
    private fun theme(name: String, author: String = "Me", spec: SkinSpec = NuvioSkins.spec(AppSkin.GLASS)) = UserTheme(name, author, spec)

    @Test
    fun `what is saved comes back`() {
        val themes = listOf(MyTheme("a", theme("One")), MyTheme("b", theme("Two \"quoted\" ✓", "", SkinSpec())))
        val saved = MyThemes.encode(themes)
        val back = MyThemes.decode(saved)
        assertEquals(themes.map { it.id to it.theme.name }, back.map { it.id to it.theme.name })
        assertEquals("saving again changes nothing, so nothing syncs", saved, MyThemes.encode(back))
    }

    @Test
    fun `a broken entry is left out, and the others stay`() {
        val good = MyThemes.encode(listOf(MyTheme("a", theme("One"))))
        assertEquals(listOf("a"), MyThemes.decode(good.dropLast(1) + """,{"id":"b"},7,{"id":"c","theme":{"name":"no mark"}}]""").map { it.id })
        for (broken in listOf(null, "", "{}", "[", "text")) assertTrue(MyThemes.decode(broken).isEmpty())
    }

    @Test
    fun `the same name and maker is an update that keeps its place and its use`() {
        val (first, entry) = MyThemes.add(emptyList(), theme("One"), "a")!!
        val (both, _) = MyThemes.add(first, theme("Two"), "b")!!
        val (updated, again) = MyThemes.add(both, theme("One", spec = SkinSpec()), "c")!!
        assertEquals(listOf("a", "b"), updated.map { it.id })
        assertEquals(entry.key, again.key)
        assertEquals(SkinSpec(), updated[0].theme.spec)
        assertEquals(3, MyThemes.add(both, theme("One", "Someone else"), "c")!!.first.size)
    }

    @Test
    fun `a full list takes updates only`() {
        val full = List(MyThemes.MOST) { MyTheme("$it", theme("Theme $it")) }
        assertNull(MyThemes.add(full, theme("One more"), "x"))
        assertEquals(MyThemes.MOST, MyThemes.add(full, theme("Theme 3"), "x")!!.first.size)
        assertTrue("a full list is small enough to sync", MyThemes.encode(full).length < 64 * 1024)
    }

    @Test
    fun `a theme that is gone, or that this version doesn't know, is Classic`() {
        val mine = MyTheme("a", theme("One"))
        assertEquals(mine, MyThemes.choice("mine:a", listOf(mine)))
        assertEquals(AppSkin.CLASSIC, MyThemes.choice("mine:a", emptyList()))
        assertEquals(AppSkin.GLASS, MyThemes.choice("GLASS", listOf(mine)))
        assertEquals(AppSkin.CLASSIC, MyThemes.choice(null, listOf(mine)))
    }

    @Test
    fun `two devices keep each other's themes`() {
        val phone = MyThemes.encode(listOf(MyTheme("p", theme("Phone"))))
        val tv = MyThemes.encode(listOf(MyTheme("t", theme("TV"))))
        val both = MyThemes.merge(remote = tv, local = phone)
        assertEquals(listOf("t", "p"), MyThemes.decode(both).map { it.id })
        assertEquals("the TV has nothing to add, so nothing is sent back", both, MyThemes.merge(both, tv))
        assertEquals(phone, MyThemes.merge(phone, null))
        assertEquals(phone, MyThemes.merge(phone, phone))
        assertEquals(listOf("p"), MyThemes.decode(MyThemes.merge(null, phone)).map { it.id })
        assertNull(MyThemes.merge(null, "[]"))
    }

    @Test
    fun `a theme removed on one device doesn't come back from the other`() {
        val both = MyThemes.encode(listOf(MyTheme("p", theme("Phone")), MyTheme("t", theme("TV"))))
        val less = MyThemes.encode(listOf(MyTheme("p", theme("Phone"))), removed = setOf("t"))
        assertEquals(setOf("t"), MyThemes.removed(less))
        assertEquals("the phone gets the removal", less, MyThemes.merge(remote = less, local = both))
        assertEquals("a removal not sent yet holds", less, MyThemes.merge(remote = both, local = less))
        assertEquals(less, MyThemes.merge(less, less))
    }

    @Test
    fun `the account's version of a theme wins`() {
        val newer = MyThemes.encode(listOf(MyTheme("a", theme("One", spec = SkinSpec()))))
        assertEquals(newer, MyThemes.merge(newer, MyThemes.encode(listOf(MyTheme("a", theme("One"))))))
    }

    @Test
    fun `an added theme is drawn, with its colours checked`() {
        val white = MyTheme("a", UserTheme("Bright", "", SkinSpec(palette = SkinPaletteSpec(card = SkinTone.Fixed(androidx.compose.ui.graphics.Color.White)))))
        val base = ThemeColors.getColorPalette(AppTheme.OCEAN)
        val skin = NuvioSkins.of(white, base)
        assertNotEquals(base.backgroundCard, skin.palette.backgroundCard)
        assertTrue(contrast(androidx.compose.ui.graphics.Color.White, skin.palette.backgroundCard) >= 4.4f)
    }
}
