package com.nuvio.tv.livetv.sync

import android.content.Context
import com.nuvio.tv.music.MusicHomeRow
import com.nuvio.tv.music.MusicHomeRowConfig
import com.nuvio.tv.music.MusicHomeRows
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MusicHomeRowsSyncTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun rowOrderHiddenRowsAndPinReachAnotherTvForTheSameProfileOnly() {
        MusicHomeRows.init(context)
        MusicHomeRows.useProfile(2)
        MusicHomeRows.move(MusicHomeRow.FORGOTTEN, -5)
        MusicHomeRows.toggleHidden(MusicHomeRow.BECAUSE)
        MusicHomeRows.setPinLibrary(true)
        val arranged = MusicHomeRows.config.value
        val copy = JSONObject().also { LauncherSettingsSync.exportInto(context, it) }
        assertEquals(3, copy.keys().asSequence().count { "nuvio_music_home_rows/2." in it })

        // The other TV: nothing arranged yet.
        MusicHomeRows.reset()
        assertEquals(MusicHomeRowConfig(), MusicHomeRows.config.value)
        LauncherSettingsSync.validate(copy)
        LauncherSettingsSync.restoreFrom(context, copy)
        assertEquals(arranged, MusicHomeRows.config.value)
        assertTrue(MusicHomeRows.config.value.pinLibrary)

        MusicHomeRows.useProfile(1)
        assertEquals(MusicHomeRowConfig(), MusicHomeRows.config.value)
        MusicHomeRows.removeProfile(context, 2)
        MusicHomeRows.useProfile(2)
        assertEquals(MusicHomeRowConfig(), MusicHomeRows.config.value)
    }
}
