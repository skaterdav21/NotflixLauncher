package com.notflix.mobile.streams

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.notflix.mobile.age.AgeLevel
import com.notflix.mobile.age.NotflixAgeLimit
import com.notflix.mobile.hidden.NotflixHiddenTitles
import com.notflix.mobile.personal.NotflixPostPlayRules
import com.notflix.mobile.personal.NotflixStillWatching
import com.notflix.mobile.player.NotflixPlayerButtonsRepository
import com.nuvio.app.features.home.MetaPreview
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What lands in the preferences file must have the TV's key names **and value types**
 * (DataStore: stringSet, boolean, int, string), so a later sync can copy it unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixStoredTypesTest {
    private val profile = 7
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("notflix_profile_$profile", Context.MODE_PRIVATE).edit().clear().commit()
        NotflixProfileStorage.initialize(context)
    }

    private fun stored(): Map<String, *> = context.getSharedPreferences("notflix_profile_$profile", Context.MODE_PRIVATE).all

    @Test
    fun an_age_limit_with_a_corrupt_value_type_fails_closed() {
        context.getSharedPreferences("notflix_profile_$profile", Context.MODE_PRIVATE).edit().putInt("level", 18).commit()
        assertEquals(AgeLevel.TP, NotflixAgeLimit.limit(profile))
    }

    @Test
    fun every_key_is_stored_with_the_tv_name_and_type() {
        NotflixHiddenTitles.hide(MetaPreview(id = "tt1234567", type = "movie", name = "Film", poster = "p"), profileId = profile, nowMs = 42)
        NotflixAgeLimit.set(AgeLevel.A12, profile)
        NotflixPlayerButtonsRepository.save(listOf("speed", "sharpen"), profile)
        NotflixStillWatching.setEnabled(true, profile)
        NotflixStillWatching.setThreshold(4, profile)
        NotflixPostPlayRules.setEnabled(false, profile)

        val all = stored()
        assertEquals(setOf("movie:tt1234567"), all["hidden_keys"])
        assertTrue(all["hidden_metadata"] is String)
        assertEquals("""{"movie:tt1234567":{"h":true,"t":42}}""", all["hidden_changes"])
        assertEquals("A12", all["level"])
        assertEquals("speed,sharpen", all["notflix_player_buttons"])
        assertEquals(true, all["still_watching_enabled"])
        assertEquals(4, all["still_watching_episode_threshold"])
        assertEquals(false, all["post_play_recommendations_enabled"])

        // And they read back.
        assertTrue(NotflixStillWatching.enabled(profile))
        assertEquals(4, NotflixStillWatching.threshold(profile))
        assertFalse(NotflixPostPlayRules.enabled(profile))
    }

    @Test
    fun a_value_saved_with_another_type_reads_as_the_default_never_a_crash() {
        context.getSharedPreferences("notflix_profile_$profile", Context.MODE_PRIVATE).edit()
            .putString("still_watching_enabled", "true")
            .putString("still_watching_episode_threshold", "5")
            .putString("hidden_keys", "[\"movie:tt1\"]")
            .commit()
        assertFalse(NotflixStillWatching.enabled(profile))
        assertEquals(3, NotflixStillWatching.threshold(profile))
        assertTrue(NotflixProfileStorage.loadStringSet(profile, "hidden_keys") == null)
    }
}
