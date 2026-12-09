package com.nuvio.tv.livetv.data

import android.app.Application
import android.content.Context
import com.nuvio.tv.core.profile.ProfileManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [34])
class LiveTvImportProgressPreferencesTest {
    private lateinit var tempDir: File
    private lateinit var preferences: LiveTvPreferences

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("live_tv_import_progress_prefs_test").toFile()
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns tempDir
            every { noBackupFilesDir } returns File(tempDir, "no_backup").apply { mkdirs() }
        }
        val profileManager = mockk<ProfileManager> {
            every { activeProfileId } returns MutableStateFlow(1)
            every { profiles } returns MutableStateFlow(emptyList<com.nuvio.tv.domain.model.UserProfile>())
        }
        preferences = LiveTvPreferences(context, profileManager)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `update banners default on and retain their saved choice across other settings updates`() = runTest {
        assertTrue(preferences.currentSettings().showImportProgress)

        preferences.updateSettings { it.copy(showImportProgress = false) }
        assertFalse(preferences.currentSettings().showImportProgress)

        preferences.updateSettings { it.copy(showChannelNumbers = false) }
        assertFalse(preferences.currentSettings().showImportProgress)

        preferences.updateSettings { it.copy(showImportProgress = true) }
        assertTrue(preferences.currentSettings().showImportProgress)
    }

    @Test
    fun `disabled update banners survive backup serialization and restore`() = runTest {
        preferences.updateSettings { it.copy(showImportProgress = false) }

        val backup = JSONObject(preferences.exportForSync().toString())
        val choice = backup.getJSONObject("show_import_progress")
        assertEquals("b", choice.getString("t"))
        assertFalse(choice.getBoolean("v"))

        preferences.updateSettings { it.copy(showImportProgress = true) }
        assertTrue(preferences.currentSettings().showImportProgress)
        preferences.importFromSync(backup)

        assertFalse(preferences.currentSettings().showImportProgress)
    }

    @Test
    fun `restoring an older backup without update banners uses the enabled default`() = runTest {
        preferences.updateSettings { it.copy(showImportProgress = false) }
        val backup = JSONObject(preferences.exportForSync().toString())
        backup.remove("show_import_progress")

        preferences.importFromSync(backup)

        assertTrue(preferences.currentSettings().showImportProgress)
    }
}
