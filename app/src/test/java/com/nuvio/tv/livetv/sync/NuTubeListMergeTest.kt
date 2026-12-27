package com.nuvio.tv.livetv.sync

import android.content.Context
import com.nuvio.tv.youtube.NuTubeHiddenRows
import com.nuvio.tv.youtube.NuTubePinnedChannels
import io.mockk.mockk
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class NuTubeListMergeTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val pinsKey = LauncherSettingsSync.PREFIX + "nutube_pinned_channels/pins"

    private fun device(pins: List<String>, hidden: List<String> = emptyList()): JSONObject {
        for (name in listOf("nutube_pinned_channels", "nutube_hidden_rows")) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        pins.forEach { NuTubePinnedChannels.toggle(context, it, "Channel $it") }
        hidden.forEach { NuTubeHiddenRows.hide(context, it) }
        return JSONObject().also { LauncherSettingsSync.exportInto(context, it) }
    }

    private fun merged(base: JSONObject?, local: JSONObject, remote: JSONObject): Pair<List<String>, List<String>> {
        val copy = LiveTvDriveSync(context, mockk(), mockk()).merge(base, local, remote, localWinsWithoutBase = false, removedHere = emptySet())
        LauncherSettingsSync.validate(copy)
        LauncherSettingsSync.restoreFrom(context, copy)
        return NuTubePinnedChannels.all(context).map { it.id } to NuTubeHiddenRows.all(context)
    }

    @Test fun theFirstSyncKeepsBothDevicesPinsAndHiddenRows() {
        val local = device(listOf("a", "b"), listOf("Shorts"))
        val remote = device(listOf("b", "c"), listOf("shorts", "News"))
        assertEquals(listOf("b", "c", "a") to listOf("News", "shorts"), merged(null, local, remote))
    }

    @Test fun laterSyncsKeepWhatWasAddedAndDropWhatWasTakenOff() {
        val base = device(listOf("a", "b", "c"), listOf("News"))
        val local = device(listOf("b", "c", "d"), listOf("News", "Mixes"))
        val remote = device(listOf("a", "b", "e"))
        assertEquals(listOf("b", "e", "d"), merged(base, local, remote).first)
        assertEquals(listOf("a", "b", "c", "e"), merged(null, base, remote).first.sorted())
    }

    @Test fun takingOffTheLastPinIsKept() {
        val base = device(listOf("a"))
        device(listOf("a")); NuTubePinnedChannels.unpin(context, "a")
        val local = JSONObject().also { LauncherSettingsSync.exportInto(context, it) }
        assertEquals(emptyList<String>(), merged(base, local, base).first)
    }

    @Test fun otherSettingsAndOneSidedListsAreLeftToTheUsualRules() {
        val one = device(listOf("a"))
        assertNull(NuTubeListMerge.merge(pinsKey, null, one, JSONObject()))
        assertNull(NuTubeListMerge.merge(LauncherSettingsSync.PREFIX + "launcher_clock/x", null, one, one))
    }
}
