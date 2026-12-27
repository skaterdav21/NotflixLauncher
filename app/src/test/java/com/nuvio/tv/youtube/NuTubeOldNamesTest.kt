package com.nuvio.tv.youtube

import android.content.Context
import com.nuvio.tv.core.launcher.MappablePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** An update keeps what was saved under nuTube's old name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NuTubeOldNamesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val old = NuTubeOldNames.PAGE_ID.lowercase()

    @Test
    fun `sign-ins of every profile move to the new name`() {
        val p = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)
        p.edit().putString("blob_$old.1", "one").putString("blob_$old.2", "two").putString("blob_music.1", "music")
            .putString("active", "$old.2").commit()

        repeat(2) { NuTubeOldNames.moveAccounts(p, "active") }

        assertEquals("one", p.getString("blob_nutube.1", null))
        assertEquals("two", p.getString("blob_nutube.2", null))
        assertEquals("music", p.getString("blob_music.1", null))
        assertEquals("nutube.2", p.getString("active", null))
        assertFalse(p.all.keys.any { old in it })
    }

    @Test
    fun `a newer sign-in is never replaced by an old one`() {
        val p = context.getSharedPreferences("accounts2", Context.MODE_PRIVATE)
        p.edit().putString("blob_$old.1", "old").putString("blob_nutube.1", "new").commit()
        NuTubeOldNames.moveAccounts(p, "active")
        assertEquals("new", p.getString("blob_nutube.1", null))
        assertNull(p.getString("active", null))
    }

    @Test
    fun `not interested videos and mapped buttons carry over`() {
        context.getSharedPreferences("${old}_not_interested", Context.MODE_PRIVATE).edit().putString("ids", "a,b").commit()
        val to = context.getSharedPreferences("new", Context.MODE_PRIVATE)
        NuTubeOldNames.moveNotInterested(context, to, "ids")
        assertEquals("a,b", to.getString("ids", null))
        assertEquals(MappablePage.NUTUBE, MappablePage.fromId(NuTubeOldNames.PAGE_ID))
        assertEquals(MappablePage.NUTUBE, MappablePage.fromId("NUTUBE"))
    }
}
