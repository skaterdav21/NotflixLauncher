package com.notflix.mobile.appearance

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.notflix.mobile.ReviewProfileFixture
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsStorage
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.TmdbSettingsStorage
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixLiveDefaultsTest {
    private lateinit var profiles: ReviewProfileFixture
    private val originalLocale = Locale.getDefault()

    @Before fun setUp() {
        profiles = ReviewProfileFixture().also { it.select(1) }
        val context = ApplicationProvider.getApplicationContext<Context>()
        listOf("nuvio_player_settings", "nuvio_tmdb_settings").forEach {
            context.getSharedPreferences(it, 0).edit().clear().commit()
        }
        PlayerSettingsStorage.initialize(context)
        TmdbSettingsStorage.initialize(context)
        Locale.setDefault(Locale.ENGLISH)
        NotflixAppearanceRepository.select(AppAppearance.NUVIO)
        PlayerSettingsRepository.onProfileChanged()
        TmdbSettingsRepository.onProfileChanged()
    }

    @After fun tearDown() {
        Locale.setDefault(originalLocale)
        profiles.close()
    }

    @Test fun switching_appearance_refreshes_only_unsaved_playback_defaults() {
        assertFalse(PlayerSettingsRepository.uiState.value.streamReuseLastLinkEnabled)
        assertEquals(24, PlayerSettingsRepository.uiState.value.streamReuseLastLinkCacheHours)
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        assertTrue(PlayerSettingsRepository.uiState.value.streamReuseLastLinkEnabled)
        assertEquals(168, PlayerSettingsRepository.uiState.value.streamReuseLastLinkCacheHours)
        assertEquals(null, PlayerSettingsStorage.loadStreamReuseLastLinkEnabled())
        NotflixAppearanceRepository.select(AppAppearance.NUVIO)
        assertFalse(PlayerSettingsRepository.uiState.value.streamReuseLastLinkEnabled)
        assertEquals(24, PlayerSettingsRepository.uiState.value.streamReuseLastLinkCacheHours)
    }

    @Test fun explicit_playback_choices_survive_appearance_changes() {
        PlayerSettingsStorage.saveStreamReuseLastLinkEnabled(false)
        PlayerSettingsStorage.saveStreamReuseLastLinkCacheHours(48)
        PlayerSettingsRepository.onProfileChanged()
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        assertFalse(PlayerSettingsRepository.uiState.value.streamReuseLastLinkEnabled)
        assertEquals(48, PlayerSettingsRepository.uiState.value.streamReuseLastLinkCacheHours)
    }

    @Test fun automatic_metadata_language_follows_the_app_and_nuvio_keeps_english() {
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        assertEquals("en", TmdbSettingsRepository.snapshot().language)
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        assertEquals("es", TmdbSettingsRepository.snapshot().language)
        NotflixAppearanceRepository.select(AppAppearance.NUVIO)
        assertEquals("en", TmdbSettingsRepository.snapshot().language)
        assertEquals(null, TmdbSettingsStorage.loadLanguage())
    }

    @Test fun an_explicit_metadata_language_survives_app_language_and_appearance_changes() {
        TmdbSettingsRepository.setLanguage("fr")
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        assertEquals("fr", TmdbSettingsRepository.snapshot().language)
        NotflixAppearanceRepository.select(AppAppearance.NUVIO)
        assertEquals("fr", TmdbSettingsRepository.snapshot().language)
    }

    @Test fun choosing_the_current_automatic_language_is_still_an_explicit_choice() {
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        TmdbSettingsRepository.setLanguage("en")
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        assertEquals("en", TmdbSettingsRepository.snapshot().language)
        assertEquals("en", TmdbSettingsStorage.loadLanguage())
    }
}
