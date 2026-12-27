package com.nuvio.tv.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NavSessionViewModelStoreTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** hiltViewModel() works on an owner only when it hands on the activity's factory; without it, picking a profile crashed. */
    @Test fun `the session owner has its own store and the activity's factory`() {
        var owner: ViewModelStoreOwner? = null
        compose.setContent { owner = rememberNavSessionViewModelStoreOwner(rememberNavController()) }
        compose.waitForIdle()
        assertNotSame(compose.activity.viewModelStore, owner!!.viewModelStore)
        assertSame(
            compose.activity.defaultViewModelProviderFactory,
            (owner as HasDefaultViewModelProviderFactory).defaultViewModelProviderFactory
        )
    }
}
