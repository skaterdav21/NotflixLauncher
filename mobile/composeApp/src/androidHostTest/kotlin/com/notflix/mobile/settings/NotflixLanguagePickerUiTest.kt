package com.notflix.mobile.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.nuvio.app.core.ui.AppTheme
import com.nuvio.app.features.settings.AppIconSettingsState
import com.nuvio.app.features.settings.AppLanguage
import com.nuvio.app.features.settings.appearanceSettingsContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
class NotflixLanguagePickerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun choose(label: String, target: AppLanguage): AppLanguage {
        var selected = AppLanguage.ENGLISH
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixAppearance provides true) {
                    LazyColumn(Modifier.testTag("locale-settings-test")) {
                        appearanceSettingsContent(
                            isTablet = false, selectedTheme = AppTheme.CRIMSON, onThemeSelected = {},
                            amoledEnabled = false, onAmoledToggle = {}, appIconState = AppIconSettingsState(),
                            onAppIconSelected = {}, onAppIconFailureDismissed = {}, selectedAppLanguage = selected,
                            onAppLanguageSelected = { selected = it },
                        )
                    }
                }
            }
        }
        // Scroll by content: the Notflix appearance section has fewer rows than the Nuvio one.
        compose.onNodeWithTag("locale-settings-test").performScrollToNode(hasText("App Language"))
        compose.onNodeWithText("App Language").performScrollTo().performClick()
        // Lazy lists do not compose off-screen rows until scrolled to their index.
        compose.onNode(hasScrollToIndexAction() and !hasTestTag("locale-settings-test"))
            .performScrollToIndex(AppLanguage.entries.indexOf(target) + 1)
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitForIdle()
        return selected
    }

    @Test fun the_real_picker_can_scroll_to_and_select_an_added_tv_language() {
        assertEquals(AppLanguage.CHINESE_SIMPLIFIED, choose("Chinese (Simplified)", AppLanguage.CHINESE_SIMPLIFIED))
    }

    @Test fun the_real_picker_still_selects_the_mobile_urdu_language() {
        assertEquals(AppLanguage.URDU, choose("Urdu", AppLanguage.URDU))
    }
}
