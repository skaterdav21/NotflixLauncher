package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.components.pageBackground
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.mobile.MobileTouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileGuardViewModel
import com.nuvio.tv.core.profile.SettingsUnlock
import com.nuvio.tv.ui.screens.profile.AdminPinPurpose
import com.nuvio.tv.ui.screens.profile.ProfilePinOverlay
import com.nuvio.tv.ui.screens.profile.ProfilePinOverlayState

/**
 * Settings on a profile the primary profile has locked (Lock Settings in that profile's options on
 * the profile picker): the primary profile's PIN first, then [content]. Back from the PIN calls
 * [onCancel]. Once opened, Settings stay open while in use and briefly after leaving them.
 */
@Composable
fun SettingsLockGate(onCancel: () -> Unit, content: @Composable () -> Unit) {
    val guard: ProfileGuardViewModel = hiltViewModel()
    val context = LocalContext.current
    val loaded by guard.loaded.collectAsState()
    val activeId by guard.activeProfileId.collectAsState()
    val lockedProfiles by guard.settingsLockSetting.collectAsState()
    val primaryHasPin by guard.primaryHasPin.collectAsState()
    val primary by guard.primaryProfile.collectAsState()
    val working by guard.working.collectAsState()
    var unlocked by remember(activeId) { mutableStateOf(SettingsUnlock.isOpenFor(activeId)) }
    var error by remember(activeId) { mutableStateOf<String?>(null) }

    DisposableEffect(activeId) {
        SettingsUnlock.entered(activeId)
        onDispose { SettingsUnlock.left() }
    }

    val admin = primary
    val locked = activeId in lockedProfiles && primaryHasPin && admin != null && admin.id != activeId
    when {
        !loaded -> Box(Modifier.fillMaxSize())
        !locked || unlocked -> content()
        else -> {
            Box(Modifier.fillMaxSize().pageBackground())
            Dialog(
                onDismissRequest = onCancel,
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                ProfilePinOverlay(
                    state = ProfilePinOverlayState.AdminUnlock(admin!!, AdminPinPurpose.Settings),
                    isWorking = working,
                    errorMessage = error,
                    onClearError = { error = null },
                    onDismiss = onCancel,
                    onSubmit = { pin ->
                        guard.verifyAdminPin(pin) { result ->
                            result.onSuccess { verify ->
                                if (verify.unlocked) {
                                    error = null
                                    SettingsUnlock.opened(activeId)
                                    unlocked = true
                                } else {
                                    error = if (verify.retryAfterSeconds > 0) {
                                        context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                    } else {
                                        context.getString(R.string.profile_pin_incorrect)
                                    }
                                }
                            }.onFailure {
                                error = context.getString(R.string.profile_pin_verify_error)
                            }
                        }
                    }
                )
            }
        }
    }
}
