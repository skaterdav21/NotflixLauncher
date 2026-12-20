package com.notflix.mobile.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notflix.mobile.appearance.NotflixColors
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.isIos
import com.notflix.mobile.streams.NotflixProfileContext
import com.notflix.mobile.streams.StreamAutoPlayPriorityConfig

/** Uncommitted editor state shares the lifetime of its open screen, including pane reconstruction. */
internal class NotflixEditorDraft<T>(val initial: T) {
    private val context = NotflixProfileContext()
    val profileId get() = context.profileId
    var working by androidx.compose.runtime.mutableStateOf(initial)

    fun isCurrent(): Boolean = context.isCurrent()
}

/** Per-host stack of open [NotflixFullScreen]s so multiple iOS UIViewControllers never collide. */
internal class NotflixFullScreenStack {
    val open = mutableStateListOf<NotflixFullScreens.Entry>()
}

internal val LocalNotflixFullScreenStack = staticCompositionLocalOf<NotflixFullScreenStack?> { null }

/** Fallback stack for standalone tests that compose [NotflixFullScreenHost] without [NotflixTheme]. */
internal object NotflixFullScreens {
    class Entry(val content: @Composable () -> Unit)

    val open = mutableStateListOf<Entry>()
}

/**
 * Draws the open [NotflixFullScreen]s over the app. Placed once, inside the Notflix theme, so these
 * screens cover the tabs and bars like any page and turn with the phone (a pop-up window would not).
 */
@Composable
fun NotflixFullScreenHost() {
    val list = LocalNotflixFullScreenStack.current?.open ?: NotflixFullScreens.open
    list.forEach { entry -> key(entry) { entry.content() } }
}

/**
 * A page of its own over the whole screen, with ← to go back (promoter's rule: lists and settings with
 * several options are screens, not pop-ups). ←, the system Back and the back gesture call [onBack].
 * The caller keeps it open by composing it; it closes when the caller stops composing it.
 */
@Composable
fun NotflixFullScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val settings = com.notflix.mobile.settings.LocalNotflixSettingsFrame.current
    val settingsRoute = settings?.route
    val targetList = LocalNotflixFullScreenStack.current?.open ?: NotflixFullScreens.open
    val currentTitle by rememberUpdatedState(title)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentContent by rememberUpdatedState(content)
    val entry = remember {
        NotflixFullScreens.Entry {
            if (settings?.active == false) return@Entry
            val useFocusTrap = settings != null && !isIos
            val pageFocus = remember { FocusRequester() }
            DisposableEffect(pageFocus, useFocusTrap) {
                if (useFocusTrap) settings?.modalFocus?.add(pageFocus)
                onDispose { if (useFocusTrap) settings?.modalFocus?.remove(pageFocus) }
            }
            LaunchedEffect(pageFocus, useFocusTrap) {
                if (useFocusTrap) { withFrameNanos { }; runCatching { pageFocus.requestFocus() } }
            }
            PlatformBackHandler(enabled = true) { currentOnBack() }
            // Keep the backdrop touch-blocker as a sibling behind the scrollable Column so
            // iOS/iPadOS touch scrolling inside LazyColumn / verticalScroll is never intercepted.
            Box(Modifier.fillMaxSize().background(NotflixColors.Background)) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                )
                CompositionLocalProvider(LocalContentColor provides NotflixColors.Text) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .then(if (!useFocusTrap) Modifier else Modifier
                                .focusRequester(pageFocus)
                                .focusProperties { onExit = { cancelFocusChange() } }
                                .focusGroup())
                            .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                            .testTag("notflix-full-screen"),
                    ) {
                        CompositionLocalProvider(
                            com.nuvio.app.navigation.LocalUseNativeNavigation provides
                                (settings == null && com.nuvio.app.navigation.LocalUseNativeNavigation.current),
                        ) {
                            NuvioScreenHeader(title = currentTitle, onBack = { currentOnBack() }, modifier = Modifier.padding(horizontal = 16.dp))
                        }
                        currentContent()
                    }
                }
            }
        }
    }
    DisposableEffect(entry, targetList, settings, settingsRoute) {
        settings?.let { it.openLayers++ }
        targetList.add(entry)
        onDispose {
            settings?.let { it.openLayers-- }
            targetList.remove(entry)
            if (settings != null && settingsRoute != null && settings.route == settingsRoute) settings.restoreAfterOverlay(settingsRoute)
        }
    }
}

/** A list of choices on a screen of its own (categories, seasons): tap one to choose it and go back. */
@Composable
fun <T> NotflixChoiceScreen(
    title: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onBack: () -> Unit,
) = NotflixChoiceScreen(title, options, selected, label, { null }, onSelect, onBack)

/** The same picker with the existing explanatory text of an option. */
@Composable
fun <T> NotflixChoiceScreen(
    title: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    description: @Composable (T) -> String?,
    onSelect: (T) -> Unit,
    onBack: () -> Unit,
) {
    val settings = com.notflix.mobile.settings.LocalNotflixSettingsFrame.current
    NotflixFullScreen(title = title, onBack = onBack) {
        val selectedIndex = options.indexOfFirst { it == selected }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = if (settings != null) selectedIndex.coerceAtLeast(0) else 0)
        val selectedFocus = remember { FocusRequester() }
        LaunchedEffect(selectedIndex) {
            if (settings != null && selectedIndex >= 0) {
                withFrameNanos { }; withFrameNanos { }
                runCatching { selectedFocus.requestFocus() }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            items(options.size) { index ->
                val option = options[index]
                val isSelected = option == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (settings != null && isSelected) Modifier.focusRequester(selectedFocus) else Modifier)
                        .clickable(role = Role.Button) { onSelect(option); onBack() }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                      Text(
                        label(option),
                        color = if (isSelected) NotflixColors.Text else NotflixColors.Secondary,
                        fontSize = 18.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                      )
                      description(option)?.takeIf { it.isNotBlank() }?.let { Text(it, color = NotflixColors.Secondary, fontSize = 14.sp) }
                    }
                    if (isSelected) Icon(Icons.Filled.Check, null, tint = NotflixColors.Accent)
                }
            }
        }
    }
}

/**
 * Which Notflix screens are open. Kept here and not in the page that opens them: turning the phone can
 * rebuild that page somewhere else (Settings goes from one to two panes, Home and the detail change
 * layout) and a flag remembered inside the page would be lost, closing the screen.
 */
object NotflixOpenScreens {
    internal var priorityDraft: NotflixEditorDraft<StreamAutoPlayPriorityConfig>? = null
    internal var buttonsDraft: NotflixEditorDraft<List<String>>? = null

    fun closeAll() {
        priority = false
        hidden = false
        age = false
        buttons = false
        threshold = false
        categories = false
        seasons = false
        calendar = false
        priorityDraft = null
        buttonsDraft = null
    }

    var priority by androidx.compose.runtime.mutableStateOf(false)
    var hidden by androidx.compose.runtime.mutableStateOf(false)
    var age by androidx.compose.runtime.mutableStateOf(false)
    var buttons by androidx.compose.runtime.mutableStateOf(false)
    var threshold by androidx.compose.runtime.mutableStateOf(false)
    var categories by androidx.compose.runtime.mutableStateOf(false)
    var seasons by androidx.compose.runtime.mutableStateOf(false)
    var calendar by androidx.compose.runtime.mutableStateOf(false)
}
