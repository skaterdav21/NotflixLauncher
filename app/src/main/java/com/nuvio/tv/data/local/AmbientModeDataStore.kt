package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.AmbientModeSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class AmbientModeDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        const val FEATURE = "ambient_mode_settings"
        private const val USE_PHOTOS = "ambient_use_photos"
        private const val PHOTO_ALBUM = "ambient_photo_album"

        /** Never synced: the pictures are on one device, so another must not be switched to them. */
        val LOCAL_ONLY_KEYS = setOf(USE_PHOTOS, PHOTO_ALBUM)
    }

    private fun store() = factory.get(profileManager.activeProfileId.value, FEATURE)

    private val enabledKey = booleanPreferencesKey("ambient_enabled")
    private val timeoutMinutesKey = intPreferencesKey("ambient_timeout_minutes")
    private val catalogKeysKey = stringPreferencesKey("ambient_catalog_keys")
    private val showDuringMusicKey = booleanPreferencesKey("ambient_show_during_music")
    private val usePhotosKey = booleanPreferencesKey(USE_PHOTOS)
    private val photoAlbumKey = stringPreferencesKey(PHOTO_ALBUM)

    val settings: Flow<AmbientModeSettings> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            AmbientModeSettings(
                enabled = prefs[enabledKey] ?: true,
                timeoutMinutes = prefs[timeoutMinutesKey] ?: AmbientModeSettings.DEFAULT_TIMEOUT_MINUTES,
                catalogKeys = decodeKeys(prefs[catalogKeysKey]),
                showDuringMusic = prefs[showDuringMusicKey] ?: false,
                usePhotos = prefs[usePhotosKey] ?: false,
                photoAlbumId = prefs[photoAlbumKey]
            )
        }
    }.distinctUntilChanged()

    suspend fun setEnabled(enabled: Boolean) {
        store().edit { it[enabledKey] = enabled }
    }

    suspend fun setTimeoutMinutes(minutes: Int) {
        store().edit { it[timeoutMinutesKey] = minutes }
    }

    suspend fun setShowDuringMusic(enabled: Boolean) {
        store().edit { it[showDuringMusicKey] = enabled }
    }

    suspend fun setUsePhotos(enabled: Boolean) {
        store().edit { it[usePhotosKey] = enabled }
    }

    suspend fun setPhotoAlbum(albumId: String?) {
        store().edit { if (albumId == null) it.remove(photoAlbumKey) else it[photoAlbumKey] = albumId }
    }

    suspend fun setCatalogKeys(keys: List<String>) {
        val limited = keys.distinct().take(AmbientModeSettings.MAX_CATALOGS)
        store().edit { it[catalogKeysKey] = JSONArray(limited).toString() }
    }

    private fun decodeKeys(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index -> array.getString(index) }
        }.getOrDefault(emptyList())
    }
}
