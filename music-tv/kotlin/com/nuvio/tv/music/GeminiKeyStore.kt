package com.nuvio.tv.music

import android.content.Context
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Each profile's Gemini API key, encrypted with this device's own key. Never logged, never part of a settings backup and
 * never shown again once saved.
 */
@Singleton
class GeminiKeyStore @Inject constructor(
    @ApplicationContext context: Context
) : ProfileScopedCredentialStore {
    private val prefs = ProtectedProfilePreferences(
        context.applicationContext,
        "nuvio_music_gemini_secure",
        "nuvio_music_gemini_key"
    )

    fun read(profileId: Int): String? = prefs.read(profileId)?.takeIf { it.isNotBlank() }

    fun write(profileId: Int, key: String?) {
        prefs.write(profileId, key?.trim()?.takeIf { it.isNotBlank() })
    }

    override fun removeProfile(profileId: Int) {
        write(profileId, null)
    }

    override fun clearAllProfiles() {
        prefs.clear()
    }
}
