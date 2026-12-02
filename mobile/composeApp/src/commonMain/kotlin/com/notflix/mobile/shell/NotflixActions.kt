package com.notflix.mobile.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.ContentPlayAction

/** Opens Nuvio's profile selection; set around the tabs by [NotflixMainTabs]. */
val LocalNotflixSwitchProfile = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Opens Settings; set around the tabs by [NotflixMainTabs]. */
val LocalNotflixOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Actions that live in Nuvio's navigation and that the Notflix screens need without Nuvio's
 * screens having to pass them down. Nuvio publishes them with the hooks below.
 */
internal object NotflixNavigationActions {
    var play: ContentPlayAction? = null
    var closeDetails: (() -> Unit)? = null
    var openPreview: ((com.nuvio.app.features.home.MetaPreview) -> Unit)? = null
    var previewOwner: Any? = null
}

@Composable
internal fun NotflixPlaybackHook(onPlay: ContentPlayAction) {
    DisposableEffect(onPlay) {
        NotflixNavigationActions.play = onPlay
        onDispose { if (NotflixNavigationActions.play === onPlay) NotflixNavigationActions.play = null }
    }
}

@Composable
internal fun NotflixOpenPreviewHook(onOpen: (com.nuvio.app.features.home.MetaPreview) -> Unit) {
    val owner = remember { Any() }
    SideEffect {
        NotflixNavigationActions.previewOwner = owner
        NotflixNavigationActions.openPreview = onOpen
    }
    DisposableEffect(owner) {
        onDispose {
            if (NotflixNavigationActions.previewOwner === owner) {
                NotflixNavigationActions.previewOwner = null
                NotflixNavigationActions.openPreview = null
                com.notflix.mobile.library.NotflixMyNotflixState.clear()
                com.notflix.mobile.calendar.NotflixCalendarState.clear()
            }
        }
    }
}

@Composable
internal fun NotflixCloseDetailsHook(onClose: () -> Unit) {
    DisposableEffect(onClose) {
        NotflixNavigationActions.closeDetails = onClose
        onDispose { if (NotflixNavigationActions.closeDetails === onClose) NotflixNavigationActions.closeDetails = null }
    }
}

/** Opens the system share sheet with [text]. */
expect fun notflixShareText(text: String)
