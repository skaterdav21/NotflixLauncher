package com.notflix.mobile.streams

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.nuvio.app.features.settings.StreamAutoPlayModeDialog
import com.nuvio.app.features.streams.StreamAutoPlayMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With the Nuvio appearance the mode picker is NuvioMobile's own: no «Priority list» option. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixPriorityOptionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(notflix: Boolean, selected: StreamAutoPlayMode) = compose.setContent {
        CompositionLocalProvider(LocalNotflixAppearance provides notflix) {
            StreamAutoPlayModeDialog(selectedMode = selected, onModeSelected = {}, onDismiss = {})
        }
    }

    @Test
    fun nuvio_appearance_does_not_offer_the_priority_list() {
        show(notflix = false, selected = StreamAutoPlayMode.MANUAL)
        compose.onNodeWithText("Priority list").assertDoesNotExist()
    }

    @Test
    fun notflix_appearance_offers_it() {
        show(notflix = true, selected = StreamAutoPlayMode.MANUAL)
        compose.onNodeWithText("Priority list").assertExists()
    }

    @Test
    fun a_chosen_priority_list_stays_visible_with_nuvio_so_it_can_be_changed_back() {
        show(notflix = false, selected = StreamAutoPlayMode.PRIORITY_LIST)
        compose.onNodeWithText("Priority list").assertExists()
    }
}
