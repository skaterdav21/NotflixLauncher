package com.nuvio.tv.core.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pages, the gear menu and background audio as Button Mapper actions. */
class ButtonMapperExtraActionsTest {

    private class Bridge(
        var googleHome: Boolean = true,
        var external: Boolean = false,
        var audio: Boolean = true,
        var recents: Boolean = true,
    ) : ButtonActionPlatformBridge {
        val nuvioIntentActions = mutableListOf<ButtonAction>()
        override fun dispatchMediaKey(keyCode: Int) = true
        override fun launchInstalledPackage(packageName: String, appLabel: String) = true
        override fun openAndroidSettings() = true
        override fun openDisplaySettings() = true
        override fun startNuvioWithAction(action: ButtonAction): Boolean { nuvioIntentActions += action; return true }
        override fun openGoogleHome() = googleHome
        override fun openExternalNowPlaying() = external
        override fun toggleBackgroundAudio() = audio
        override fun openRecentApps() = recents
    }

    @Test
    fun `every new action survives saving and loading`() {
        val actions = MappablePage.entries.map { ButtonAction.OpenPage(it) } + listOf(
            ButtonAction.OpenQuickSettings,
            ButtonAction.OpenGoogleHome,
            ButtonAction.OpenNowPlaying,
            ButtonAction.BackgroundAudioPlayPause,
            ButtonAction.OpenRecentApps,
            ButtonAction.PreviousChannel,
        )
        actions.forEach { assertEquals(it, ButtonAction.fromStorageKey(it.storageKey)) }
    }

    @Test
    fun `an unknown page loads as not assigned`() {
        assertEquals(ButtonAction.None, ButtonAction.fromStorageKey("OPEN_PAGE:NOPE"))
    }

    @Test
    fun `pages and the gear menu run inside Nuvio, or launch it`() {
        val bridge = Bridge()
        val executor = ButtonActionExecutor(bridge)
        val page = ButtonAction.OpenPage(MappablePage.NUTUBE)
        assertEquals(ActionExecutionResult.ExecutedViaLauncherIntent(page), executor.execute(page))
        assertEquals(
            ActionExecutionResult.ExecutedViaLauncherIntent(ButtonAction.OpenQuickSettings),
            executor.execute(ButtonAction.OpenQuickSettings),
        )
        assertEquals(listOf(page, ButtonAction.OpenQuickSettings), bridge.nuvioIntentActions)

        val owner = Any()
        val seen = mutableListOf<ButtonAction>()
        executor.attachForegroundHandler(owner) { seen += it; true }
        assertEquals(ActionExecutionResult.ExecutedInForeground(page), executor.execute(page))
        assertEquals(listOf(page), seen)
    }

    @Test
    fun `google home opens directly and fails where the TV has none`() {
        val bridge = Bridge()
        val executor = ButtonActionExecutor(bridge)
        assertEquals(
            ActionExecutionResult.ExecutedViaLauncherIntent(ButtonAction.OpenGoogleHome),
            executor.execute(ButtonAction.OpenGoogleHome),
        )
        bridge.googleHome = false
        assert(executor.execute(ButtonAction.OpenGoogleHome) is ActionExecutionResult.Failed)
        assert(bridge.nuvioIntentActions.isEmpty())
    }

    @Test
    fun `now playing opens another app's player, or Nuvio's own page`() {
        val bridge = Bridge(external = true)
        val executor = ButtonActionExecutor(bridge)
        assertEquals(
            ActionExecutionResult.ExecutedViaLauncherIntent(ButtonAction.OpenNowPlaying),
            executor.execute(ButtonAction.OpenNowPlaying),
        )
        assert(bridge.nuvioIntentActions.isEmpty())
        bridge.external = false
        executor.execute(ButtonAction.OpenNowPlaying)
        assertEquals(listOf<ButtonAction>(ButtonAction.OpenNowPlaying), bridge.nuvioIntentActions)
    }

    @Test
    fun `background audio play pause reports when nothing is playing`() {
        val bridge = Bridge()
        val executor = ButtonActionExecutor(bridge)
        assertEquals(
            ActionExecutionResult.ExecutedInForeground(ButtonAction.BackgroundAudioPlayPause),
            executor.execute(ButtonAction.BackgroundAudioPlayPause),
        )
        bridge.audio = false
        assert(executor.execute(ButtonAction.BackgroundAudioPlayPause) is ActionExecutionResult.Failed)
    }

    @Test
    fun `recent apps opens through the override and fails where the TV has none`() {
        val bridge = Bridge()
        val executor = ButtonActionExecutor(bridge)
        assertEquals(
            ActionExecutionResult.ExecutedViaLauncherIntent(ButtonAction.OpenRecentApps),
            executor.execute(ButtonAction.OpenRecentApps),
        )
        bridge.recents = false
        assert(executor.execute(ButtonAction.OpenRecentApps) is ActionExecutionResult.Failed)
        assert(bridge.nuvioIntentActions.isEmpty())
    }
}
