package com.nuvio.tv.data.local

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Remember Last Profile is a phone's own, apart from the one the TVs share. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PhoneLastProfileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val synced = booleanPreferencesKey("remember_last_profile_enabled")
    private val store = ProfileDataStore(context, Moshi.Builder().build())
    private suspend fun shared(on: Boolean) { context.profileDataStore.edit { it[synced] = on } }

    @After fun clean(): Unit = runBlocking { context.profileDataStore.edit { it.clear() } }

    @Test @Config(qualifiers = "w411dp-h891dp")
    fun `a phone follows the synced one until it is set there, then never touches it`(): Unit = runBlocking {
        shared(true)
        assertTrue(store.rememberLastProfileEnabled.first())
        store.setRememberLastProfileEnabled(false)
        assertFalse(store.rememberLastProfileEnabled.first())
        assertEquals(true, context.profileDataStore.data.first()[synced])
        store.setRememberLastProfileEnabled(true); shared(false)
        assertTrue(store.rememberLastProfileEnabled.first())
    }

    @Test @Config(qualifiers = "w960dp-h540dp-television")
    fun `a TV uses the synced one`(): Unit = runBlocking {
        assertEquals(Configuration.UI_MODE_TYPE_TELEVISION, context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK)
        store.setRememberLastProfileEnabled(true)
        assertEquals(true, context.profileDataStore.data.first()[synced])
    }
}
