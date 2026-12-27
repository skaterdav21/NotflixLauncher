package com.nuvio.tv.livetv.sync

import android.content.Context
import android.view.KeyEvent
import com.nuvio.tv.core.launcher.ButtonAction
import com.nuvio.tv.core.launcher.ButtonMapping
import com.nuvio.tv.core.launcher.ButtonMappingDataStore
import com.nuvio.tv.core.launcher.NavigationSounds
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LauncherDeviceBackupTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun shortcutsAndSoundsComeBackAndTheRemotesOwnButtonsStay() = runBlocking {
        val store = ButtonMappingDataStore(context)
        val menu = ButtonMapping(
            keyCode = KeyEvent.KEYCODE_MENU, displayName = "Menu", singleAction = ButtonAction.OpenSearch,
            longAction = ButtonAction.LaunchApp("com.example.app", "Example")
        )
        store.mutate { it.copy(mappings = listOf(ButtonMapping.defaultHomeMapping(), menu), homeCustomizationEnabled = false) }
        NavigationSounds.setEnabled(context, true)
        val snapshot = DeviceSettingsBackup.encode(JSONObject(), JSONObject(), LauncherDeviceBackup.export(context))
        val before = store.currentState()

        store.mutate { it.copy(mappings = emptyList(), homeCustomizationEnabled = true, observedGlobalKeyCodes = setOf(99)) }
        NavigationSounds.setEnabled(context, false)
        val saved = DeviceSettingsBackup.decode(JSONObject().put(DeviceSettingsBackup.KEY, snapshot))!!.getJSONObject("launcher")
        LauncherDeviceBackup.restore(context, saved)

        val after = store.currentState()
        assertEquals(before.mappings, after.mappings)
        assertFalse(after.homeCustomizationEnabled)
        assertEquals(setOf(99), after.observedGlobalKeyCodes)
        assertTrue(NavigationSounds.enabled(context).value)
    }

    @Test fun anUnreadableSnapshotStopsTheRestoreAndAnOlderOneHasNone() {
        val bad = DeviceSettingsBackup.encode(JSONObject(), JSONObject(), JSONObject().put("buttons", JSONObject().put("on", "maybe")))
        assertThrows(Exception::class.java) { DeviceSettingsBackup.decode(JSONObject().put(DeviceSettingsBackup.KEY, bad)) }
        val older = DeviceSettingsBackup.decode(JSONObject().put(DeviceSettingsBackup.KEY, DeviceSettingsBackup.encode(JSONObject(), JSONObject())))!!
        assertFalse(older.has("launcher"))
    }
}
