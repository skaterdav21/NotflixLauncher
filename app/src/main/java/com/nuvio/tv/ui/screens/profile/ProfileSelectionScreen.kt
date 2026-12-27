package com.nuvio.tv.ui.screens.profile

import androidx.compose.runtime.produceState
import com.nuvio.tv.ui.components.NuvioActionButton
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.util.towardEnd
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioMotion

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.profile.requiresPrimaryPin
import com.nuvio.tv.core.sync.SetProfilePinResult
import com.nuvio.tv.data.remote.supabase.ProfileBackgroundCatalogItem
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.membership.Membership
import com.nuvio.tv.domain.model.ProfileBackgroundSelection
import com.nuvio.tv.domain.model.resolveProfileBackgroundSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object ProfileSelectionSpacing {
    val ScreenPaddingHorizontal = NuvioTheme.spacing.huge
    val ScreenPaddingVertical = NuvioTheme.spacing.xxxl
    val LogoHeight = 72.dp // The launcher logo has two lines (Nuvio, LAUNCHER)
    val LogoToHeading = 28.dp
    val HeadingToSubheading = NuvioTheme.spacing.md
    val GridItemGap = 28.dp
    val CompactGridItemGap = NuvioTheme.spacing.md
    val CardWidth = 152.dp
    val CompactCardWidth = 128.dp
    val CardPaddingHorizontal = 10.dp
    val CardPaddingVertical = NuvioTheme.spacing.sm
    val AvatarContainer = 126.dp
    val CompactAvatarContainer = 104.dp
    val CompactAvatarSize = 82.dp
    val CompactFocusedAvatarSize = 88.dp
    val CompactOuterAvatarSize = 98.dp
    val CompactFocusedOuterAvatarSize = 104.dp
    val AvatarToName = NuvioTheme.spacing.md
    val CompactAvatarToName = 10.dp
    val NameToMeta = NuvioTheme.spacing.sm
    val MetaSlotHeight = NuvioTheme.spacing.lg
    val EditorPanelMaxWidth = 980.dp
    val EditorPanelGap = 28.dp
    val EditorPreviewWidth = 280.dp
    val EditorPreviewAvatarSize = 112.dp
    val EditorFieldRadius = 14.dp
    val EditorPreviewTopOffset = 28.dp
    val EditorDividerHeight = 320.dp
    val EditorDividerSpacing = 18.dp
    val PinKickerToHeading = 14.dp
    val PinHeadingToBoxes = 42.dp
    val PinBoxesToSupport = 26.dp
    val PinBoxSize = 118.dp
    val PinBoxGap = 14.dp
    val PinSupportMaxWidth = 720.dp
}

internal sealed interface ProfileBackgroundArtwork {
    data class Catalog(val background: ProfileBackgroundCatalogItem) : ProfileBackgroundArtwork
    data class Custom(val url: String) : ProfileBackgroundArtwork
}

internal val ProfileCardFocusEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
internal const val ProfilePinLength = 4

enum class ProfileSelectionMode {
    Selection,
    Management
}

internal sealed interface ProfilePinOverlayState {
    val profile: UserProfile

    data class Unlock(override val profile: UserProfile) : ProfilePinOverlayState
    data class Set(override val profile: UserProfile, val currentPin: String? = null) : ProfilePinOverlayState
    data class VerifyCurrentForChange(override val profile: UserProfile) : ProfilePinOverlayState
    data class VerifyCurrentForRemove(override val profile: UserProfile) : ProfilePinOverlayState
    data class VerifyCurrentForDelete(override val profile: UserProfile) : ProfilePinOverlayState

    /** M52: «Editar perfil» asks for that profile's PIN first, exactly like deleting it. */
    data class VerifyCurrentForEdit(override val profile: UserProfile) : ProfilePinOverlayState

    /**
     * M52: changing an age limit needs the primary profile's PIN. The target profile and the new
     * level travel in the state so the verification can apply them in the ViewModel.
     */
    data class UnlockForAgeLimitChange(
        override val profile: UserProfile,
        val targetProfileId: Int,
        val newAgeLimit: com.nuvio.tv.core.profile.AgeLevel?
    ) : ProfilePinOverlayState
    /** Fork: the primary profile's PIN, asked for by a lock it set ([AdminPinPurpose]). */
    data class AdminUnlock(override val profile: UserProfile, val purpose: AdminPinPurpose) : ProfilePinOverlayState
}

/** Why the primary profile's PIN is being asked for. */
internal enum class AdminPinPurpose { AddProfile, Settings, ChangeLock }

internal enum class ProfilePinEntryStage {
    Create,
    Confirm
}

@Composable
fun ProfileSelectionScreen(
    onProfileSelected: () -> Unit,
    onProfileClicked: () -> Unit = {},
    onProfileSelectionFailed: () -> Unit = {},
    onProfileFocusChanged: ((colorHex: String?, backgroundUrl: String?, memoryCacheKey: String?) -> Unit)? = null,
    screenMode: ProfileSelectionMode = ProfileSelectionMode.Selection,
    onBackPress: (() -> Unit)? = null,
    viewModel: ProfileSelectionViewModel = hiltViewModel(),
    onProfileSessionSelected: (Int) -> Unit = {},
    // Notflix: plain black background and the NOTFLIX wordmark instead of the Nuvio one.
    notflixSkin: Boolean = false
) {
    val context = LocalContext.current
    val profiles by viewModel.profiles.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val avatarCatalog by viewModel.avatarCatalog.collectAsState()
    // M53: the private gallery only exists when the build packaged the asset; otherwise this is empty
    // and «Elegir foto» shows the public Xperience QR instead. Reading + parsing ~150 KB of assets
    // must not run on the main thread: it loads on IO while the screen composes, long before the
    // picker can be opened (an empty list falls back to the public panel, which is also correct).
    val notflixPrivateAvatars by produceState(initialValue = emptyList<NotflixAvatar>()) {
        if (BuildConfig.NOTFLIX_PRIVATE_AVATARS) {
            value = withContext(Dispatchers.IO) { loadNotflixPrivateAvatars(context) }
        }
    }
    val profileBackgroundCatalog by viewModel.profileBackgroundCatalog.collectAsState()
    val hasProfileBackgroundAccess by viewModel.hasProfileBackgroundAccess.collectAsState()
    val isCreating by viewModel.isCreating.collectAsState()
    val isSaving by viewModel.isSaving.collectAsState()
    val isCopyingSettings by viewModel.isCopyingSettings.collectAsState()
    val profileMatchGroups by viewModel.profileMatchGroups.collectAsState()
    val profilePinEnabled by viewModel.profilePinEnabled.collectAsState()
    val activeAgeLimit by viewModel.activeAgeLimit.collectAsState()
    val isPinOperationInProgress by viewModel.isPinOperationInProgress.collectAsState()
    // Fork: locks opened with the primary profile's PIN (Add Profile, a profile's Settings).
    val guard: com.nuvio.tv.core.profile.ProfileGuardViewModel = hiltViewModel()
    val guardWorking by guard.working.collectAsState()
    val addProfileLockSetting by guard.addProfileLockSetting.collectAsState()
    val settingsLockSetting by guard.settingsLockSetting.collectAsState()
    val primaryHasPin by guard.primaryHasPin.collectAsState()
    val avatarImageUrlsById = remember(avatarCatalog, profiles) {
        buildMap {
            avatarCatalog.forEach { avatar -> put(avatar.id, avatar.imageUrl) }
            profiles.mapNotNull(UserProfile::avatarId).forEach { avatarId ->
                viewModel.getAvatarImageUrl(avatarId)?.let { imageUrl -> putIfAbsent(avatarId, imageUrl) }
            }
        }
    }
    val profileBackgroundsById = remember(profileBackgroundCatalog) {
        profileBackgroundCatalog.associateBy { it.id }
    }
    val memberAccess = Membership.access
    var focusedAvatarColor by remember { mutableStateOf(NuvioPrimitives.blue500) }
    var focusedProfileId by remember { mutableStateOf<Int?>(null) }
    var showCreateProfile by remember { mutableStateOf(false) }
    val createOverlayVisibility = remember { MutableTransitionState(false) }
    createOverlayVisibility.targetState = showCreateProfile
    var longPressedProfile by remember { mutableStateOf<UserProfile?>(null) }
    var suppressOptionsDialogFirstKeyUp by remember { mutableStateOf(true) }
    var profileToDelete by remember { mutableStateOf<UserProfile?>(null) }
    var profileToEdit by remember { mutableStateOf<UserProfile?>(null) }
    var settingsCopyTarget by remember { mutableStateOf<UserProfile?>(null) }
    var settingsCopyError by remember { mutableStateOf<String?>(null) }
    var pinOverlayState by remember { mutableStateOf<ProfilePinOverlayState?>(null) }
    var pinOverlayError by remember { mutableStateOf<String?>(null) }
    var pendingProfileSelection by remember { mutableStateOf<Int?>(null) }
    var profileActionMessage by remember { mutableStateOf<String?>(null) }
    // Fork: what to do once the primary profile's PIN is entered, or once it has a PIN at all.
    var afterAdminPin by remember { mutableStateOf<(() -> Unit)?>(null) }
    var afterPinSet by remember { mutableStateOf<(() -> Unit)?>(null) }
    val onProfileFocusedChange = remember(onProfileFocusChanged) {
        { profile: UserProfile? ->
            focusedProfileId = profile?.id
            focusedAvatarColor = profile?.avatarColorHex?.let(::parseProfileColor) ?: Color(0xFF555555)
            Unit
        }
    }
    val focusedProfile = profiles.firstOrNull { it.id == focusedProfileId }
    val profileThemes by viewModel.profileThemes.collectAsState()
    val kidsProfileIds by viewModel.kidsProfileIds.collectAsState()
    val selectProfile: (Int) -> Unit = { profileId ->
        if (!viewModel.isSelectingProfile) {
            onProfileClicked()
            viewModel.selectProfile(
                id = profileId,
                notflix = notflixSkin,
                onComplete = {
                    onProfileSessionSelected(profileId)
                    onProfileSelected()
                },
                onFailure = {
                    onProfileSelectionFailed()
                    profileActionMessage = context.getString(R.string.account_error_generic_retry)
                }
            )
        }
    }
    val isManagementMode = screenMode == ProfileSelectionMode.Management
    val screenTitle = if (isManagementMode) {
        stringResource(R.string.profile_manage_title)
    } else {
        stringResource(R.string.profile_selection_title)
    }
    val screenSubtitle = if (isManagementMode) {
        stringResource(R.string.profile_manage_subtitle)
    } else {
        stringResource(R.string.profile_selection_subtitle)
    }
    val screenHint = if (isManagementMode) {
        stringResource(R.string.profile_manage_hint)
    } else {
        stringResource(R.string.profile_selection_hint)
    }

    // Nothing is behind the start-up picker (Nuvio is Home): Back there left for the TV's own launcher for a moment.
    BackHandler { onBackPress?.invoke() }

    LaunchedEffect(profiles, activeProfileId) {
        val targetProfile = profiles.firstOrNull { it.id == focusedProfileId }
            ?: profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()
        targetProfile?.let { profile ->
            focusedProfileId = profile.id
            focusedAvatarColor = parseProfileColor(profile.avatarColorHex)
        }
    }

    val profileIds = remember(profiles) { profiles.map { it.id } }
    LaunchedEffect(notflixSkin, profileIds) {
        if (notflixSkin) kotlinx.coroutines.coroutineScope {
            profileIds.forEach { id -> launch { viewModel.loadSelectorAgeLimit(id) } }
        }
    }

    LaunchedEffect(profileToEdit, hasProfileBackgroundAccess) {
        if (profileToEdit != null && hasProfileBackgroundAccess) {
            viewModel.preloadProfileBackgrounds()
        }
    }

    // Close overlay when profile creation succeeds
    LaunchedEffect(isCreating) {
        if (!isCreating && showCreateProfile) {
            // Check if a new profile was just added
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val overlayProfileColor = pinOverlayState?.profile?.avatarColorHex?.let(::parseProfileColor)
        val backgroundProfile = pinOverlayState?.profile ?: focusedProfile
        val backgroundSelection = resolveProfileBackgroundSelection(
            profile = backgroundProfile,
            entitlements = memberAccess.entitlements
        )
        LaunchedEffect(backgroundSelection) {
            val selectedId = (backgroundSelection as? ProfileBackgroundSelection.Catalog)?.id
            if (selectedId != null) viewModel.loadProfileBackground(selectedId)
        }
        val profileBackground = when (backgroundSelection) {
            is ProfileBackgroundSelection.Catalog -> profileBackgroundsById[backgroundSelection.id]
                ?.takeIf { it.imageFile != null }
                ?.let {
                ProfileBackgroundArtwork.Catalog(it)
            }
            is ProfileBackgroundSelection.Custom -> ProfileBackgroundArtwork.Custom(backgroundSelection.url)
            null -> null
        }

        // Keep splash background in sync with whichever profile is focused
        // so the splash matches after the user clicks.
        LaunchedEffect(profileBackground, backgroundProfile) {
            val bgUrl = when (profileBackground) {
                is ProfileBackgroundArtwork.Custom -> profileBackground.url
                is ProfileBackgroundArtwork.Catalog -> profileBackground.background.imageFile?.toURI()?.toString()
                null -> null
            }
            val cacheKey = when (profileBackground) {
                is ProfileBackgroundArtwork.Catalog -> "profile-background-${profileBackground.background.id}-v${profileBackground.background.assetVersion}"
                is ProfileBackgroundArtwork.Custom -> "custom-profile-background-${profileBackground.url}"
                null -> null
            }
            onProfileFocusChanged?.invoke(
                backgroundProfile?.avatarColorHex,
                bgUrl,
                cacheKey
            )
        }

        ProfileSelectionBackground(
            focusedAvatarColor = overlayProfileColor ?: focusedAvatarColor,
            profileBackground = profileBackground,
            notflixSkin = notflixSkin
        )

        val slideRtl = isRtlLayout()
        AnimatedContent(
            targetState = pinOverlayState,
            transitionSpec = {
                val entering = fadeIn(tween(240)) + slideInHorizontally(
                    animationSpec = tween(320, easing = ProfileCardFocusEasing),
                    initialOffsetX = { fullWidth ->
                        (if (targetState == null) -fullWidth / 10 else fullWidth / 12).towardEnd(slideRtl)
                    }
                )
                val exiting = fadeOut(tween(NuvioMotion.tokens.durations.fast)) + slideOutHorizontally(
                    animationSpec = tween(240),
                    targetOffsetX = { fullWidth ->
                        (if (targetState == null) fullWidth / 12 else -fullWidth / 12).towardEnd(slideRtl)
                    }
                )
                entering togetherWith exiting
            },
            modifier = Modifier.fillMaxSize(),
            label = "profilePinTransition"
        ) { activePinOverlay ->
            if (activePinOverlay == null) {
                ProfileSelectionMainContent(
                    notflixSkin = notflixSkin,
                    screenTitle = screenTitle,
                    screenSubtitle = screenSubtitle,
                    screenHint = screenHint,
                    isManagementMode = isManagementMode,
                    enabled = !createOverlayVisibility.currentState &&
                        !createOverlayVisibility.targetState && profileToEdit == null,
                    profiles = profiles,
                    activeProfileId = activeProfileId,
                    canAddProfile = viewModel.canAddProfile,
                    profilePinEnabled = profilePinEnabled,
                    avatarImageUrlsById = avatarImageUrlsById,
                    profileThemes = profileThemes,
                    kidsProfileIds = kidsProfileIds,
                    onProfileFocused = onProfileFocusedChange,
                    onProfileSelected = { profile ->
                        if (isManagementMode) {
                            suppressOptionsDialogFirstKeyUp = false
                            longPressedProfile = profile
                        } else {
                            val primaryProfile = profiles.firstOrNull { it.isPrimary }
                            val primaryHasPin = profilePinEnabled[1] == true
                            val leavingLimitedProfile = profile.id != activeProfileId && requiresPrimaryPin(
                                primaryHasPin = primaryHasPin,
                                changingAgeLimit = false,
                                leavingLimitedProfile = activeAgeLimit != null
                            ) && primaryProfile != null
                            when {
                                leavingLimitedProfile -> {
                                    pinOverlayError = null
                                    pendingProfileSelection = profile.id
                                    pinOverlayState = ProfilePinOverlayState.Unlock(primaryProfile)
                                }
                                profilePinEnabled[profile.id] == true -> {
                                    pinOverlayError = null
                                    pendingProfileSelection = null
                                    pinOverlayState = ProfilePinOverlayState.Unlock(profile)
                                }
                                else -> selectProfile(profile.id)
                            }
                        }
                    },
                    onProfileLongPress = { profile ->
                        suppressOptionsDialogFirstKeyUp = true
                        longPressedProfile = profile
                    },
                    onAddProfileClick = {
                        val primary = guard.primaryProfile.value
                        if (guard.isAddProfileLocked() && primary != null) {
                            pinOverlayError = null
                            afterAdminPin = { showCreateProfile = true }
                            pinOverlayState = ProfilePinOverlayState.AdminUnlock(primary, AdminPinPurpose.AddProfile)
                        } else {
                            showCreateProfile = true
                        }
                    }
                )
            } else {
                ProfilePinOverlay(
                    state = activePinOverlay,
                    isWorking = isPinOperationInProgress || guardWorking,
                    notflixSkin = notflixSkin,
                    errorMessage = pinOverlayError,
                    onClearError = { pinOverlayError = null },
                    onDismiss = {
                        pinOverlayState = null
                        pinOverlayError = null
                        pendingProfileSelection = null
                        afterAdminPin = null
                        afterPinSet = null
                    },
                    onSubmit = { pin ->
                        when (activePinOverlay) {
                            is ProfilePinOverlayState.AdminUnlock -> {
                                guard.verifyAdminPin(pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                            afterAdminPin?.invoke()
                                            afterAdminPin = null
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.Set -> {
                                viewModel.setProfilePin(
                                    activePinOverlay.profile.id,
                                    pin,
                                    activePinOverlay.currentPin
                                ) { result ->
                                    when (result) {
                                        is SetProfilePinResult.Success -> {
                                            pinOverlayState = null
                                            pinOverlayError = null
                                            profileActionMessage = context.getString(R.string.profile_pin_saved_for_profile, activePinOverlay.profile.name)
                                            afterPinSet?.invoke() // Fork: a lock that waited for this PIN
                                            afterPinSet = null
                                        }
                                        is SetProfilePinResult.CurrentPinRequired -> {
                                            pinOverlayState = ProfilePinOverlayState.VerifyCurrentForChange(
                                                activePinOverlay.profile
                                            )
                                            pinOverlayError = context.getString(R.string.profile_pin_current_required)
                                        }
                                        is SetProfilePinResult.Failure -> {
                                            pinOverlayError = context.getString(R.string.profile_pin_save_error)
                                        }
                                    }
                                }
                            }

                            is ProfilePinOverlayState.Unlock -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                            val pendingId = pendingProfileSelection
                                            pendingProfileSelection = null
                                            if (pendingId != null) {
                                                val target = profiles.firstOrNull { it.id == pendingId }
                                                if (target != null && target.id != 1 && profilePinEnabled[target.id] == true) {
                                                    pinOverlayState = ProfilePinOverlayState.Unlock(target)
                                                } else {
                                                    selectProfile(pendingId)
                                                }
                                            } else {
                                                selectProfile(activePinOverlay.profile.id)
                                            }
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_invalid)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForEdit -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                            profileToEdit = activePinOverlay.profile
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.UnlockForAgeLimitChange -> {
                                viewModel.setAgeLimit(
                                    profileId = activePinOverlay.targetProfileId,
                                    level = activePinOverlay.newAgeLimit,
                                    primaryPin = pin
                                ) { result ->
                                    when (result) {
                                        AgeLimitUpdateResult.Applied -> {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                        }
                                        is AgeLimitUpdateResult.InvalidPin -> {
                                            pinOverlayError = if (result.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, result.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                        AgeLimitUpdateResult.VerificationFailed -> {
                                            pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                        }
                                        AgeLimitUpdateResult.AuthorizationRequired -> {
                                            pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                        }
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForChange -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = ProfilePinOverlayState.Set(
                                                profile = activePinOverlay.profile,
                                                currentPin = pin
                                            )
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForRemove -> {
                                viewModel.clearProfilePin(
                                    profileId = activePinOverlay.profile.id,
                                    currentPin = pin
                                ) { success ->
                                    if (success) {
                                        pinOverlayError = null
                                        pinOverlayState = null
                                        profileActionMessage = context.getString(R.string.profile_pin_lock_removed_for_profile, activePinOverlay.profile.name)
                                    } else {
                                        pinOverlayError = context.getString(R.string.profile_pin_incorrect)
                                    }
                                }
                            }

                            is ProfilePinOverlayState.VerifyCurrentForDelete -> {
                                viewModel.verifyProfilePin(activePinOverlay.profile.id, pin) { result ->
                                    result.onSuccess { verify ->
                                        if (verify.unlocked) {
                                            pinOverlayError = null
                                            pinOverlayState = null
                                            profileToDelete = activePinOverlay.profile
                                        } else {
                                            pinOverlayError = if (verify.retryAfterSeconds > 0) {
                                                context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                            } else {
                                                context.getString(R.string.profile_pin_incorrect)
                                            }
                                        }
                                    }.onFailure {
                                        pinOverlayError = context.getString(R.string.profile_pin_verify_error)
                                    }
                                }
                            }
                        }
                    }
                )
            }
        }

        // Create Profile Overlay
        AnimatedVisibility(
            visibleState = createOverlayVisibility,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(150))
        ) {
            if (notflixSkin) NotflixCreateProfileOverlay(
                isCreating = isCreating,
                onDismiss = { if (!isCreating) showCreateProfile = false },
                privateAvatars = notflixPrivateAvatars,
                onCreate = { name, colorHex, ageLimit, avatarUrl ->
                    viewModel.createProfile(name = name, avatarColorHex = colorHex, ageLimit = ageLimit,
                        avatarUrl = avatarUrl, usesPrimaryLibrary = true) { result ->
                        when (result) {
                            is CreateProfileResult.Created -> showCreateProfile = false
                            CreateProfileResult.Failed -> profileActionMessage = context.getString(R.string.profile_create_error)
                        }
                    }
                }
            ) else CreateProfileOverlay(
                profiles = profiles,
                avatarCatalog = avatarCatalog,
                isCreating = isCreating,
                onDismiss = { if (!isCreating) showCreateProfile = false },
                onCreateProfile = { name, colorHex, avatarId, copyFromProfileId, copyProviderCredentials, keepMatched ->
                    viewModel.createProfile(
                        name = name,
                        avatarColorHex = colorHex,
                        avatarId = avatarId,
                        copyFromProfileId = copyFromProfileId,
                        copyProviderCredentials = copyProviderCredentials,
                        keepMatched = keepMatched
                    ) { result ->
                        when (result) {
                            is CreateProfileResult.Created -> {
                                showCreateProfile = false
                                val sourceName = profiles.firstOrNull { it.id == copyFromProfileId }?.name
                                if (result.settingsCopyResult?.isSuccess == true && sourceName != null) {
                                    profileActionMessage = context.getString(
                                        R.string.profile_copy_settings_created_success,
                                        sourceName
                                    )
                                } else if (result.settingsCopyResult?.isFailure == true) {
                                    profileActionMessage = context.getString(
                                        R.string.profile_copy_settings_created_error
                                    )
                                }
                            }
                            CreateProfileResult.Failed -> {
                                profileActionMessage = context.getString(R.string.profile_create_error)
                            }
                        }
                    }
                }
            )
        }

        // Edit Profile Overlay
        profileToEdit?.let { profile ->
            if (notflixSkin) {
                val storedAgeLimit by remember(profile.id) { viewModel.observeAgeLimit(profile.id) }
                    .collectAsState(initial = null)
                NotflixEditProfileOverlay(
                    profile = profile,
                    avatarCatalog = avatarCatalog,
                    storedAgeLimit = storedAgeLimit,
                    isSaving = isSaving,
                    currentAvatarUrl = viewModel.getAvatarImageUrl(profile.avatarId) ?: profile.avatarUrl,
                    privateAvatars = notflixPrivateAvatars,
                    onDismiss = { profileToEdit = null },
                    onSave = { updated, ageLimit ->
                        profileToEdit = null
                        // The rest of the edit always saves; the age limit only after its own check.
                        viewModel.updateProfile(updated)
                        // Untouched age (still the stored value, or null before it loads) is left alone: a quick
                        // name edit must never wipe a KIDS limit. Real changes go through the PIN rule.
                        if (ageLimit != storedAgeLimit) viewModel.setAgeLimit(profile.id, ageLimit) { result ->
                            if (result is AgeLimitUpdateResult.AuthorizationRequired) {
                                val primary = profiles.firstOrNull { it.isPrimary }
                                if (primary != null) {
                                    pinOverlayError = null
                                    pinOverlayState = ProfilePinOverlayState.UnlockForAgeLimitChange(
                                        profile = primary,
                                        targetProfileId = profile.id,
                                        newAgeLimit = ageLimit
                                    )
                                }
                            }
                        }
                    }
                )
                return@let
            }
            EditProfileOverlay(
                profile = profile,
                avatarCatalog = avatarCatalog,
                profileBackgroundCatalog = profileBackgroundCatalog,
                hasProfileBackgroundAccess = hasProfileBackgroundAccess,
                isSaving = isSaving,
                avatarUrlResolver = { avatarId -> viewModel.getAvatarImageUrl(avatarId) },
                onDismiss = { profileToEdit = null },
                onSaveProfile = { updated ->
                    viewModel.updateProfile(updated)
                    profileToEdit = null
                }
            )
        }

        LaunchedEffect(profileActionMessage) {
            if (profileActionMessage != null) {
                delay(2600)
                profileActionMessage = null
            }
        }

        AnimatedVisibility(
            visible = profileActionMessage != null,
            enter = fadeIn(tween(NuvioMotion.tokens.durations.fast)),
            exit = fadeOut(tween(NuvioMotion.tokens.durations.fast)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            profileActionMessage?.let { message ->
                Box(
                    modifier = Modifier
                        .padding(bottom = 34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(
                            width = NuvioTheme.spacing.hairline,
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp)
                        )
                        .padding(horizontal = NuvioTheme.spacing.xl, vertical = 14.dp)
                ) {
                    Text(
                        text = message,
                        color = NuvioTheme.colors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Long-press options dialog (Edit / Delete)
        longPressedProfile?.let { profile ->
            if (notflixSkin) {
                NotflixProfileMenuDialog(
                    profile = profile,
                    avatarUrl = profile.avatarId?.let { avatarImageUrlsById[it] } ?: profile.avatarUrl,
                    pinEnabled = profilePinEnabled[profile.id] == true,
                    canCopySettings = profiles.size > 1,
                    suppressFirstSelectKeyUp = suppressOptionsDialogFirstKeyUp,
                    onDismiss = { longPressedProfile = null },
                    onAction = { action ->
                        longPressedProfile = null
                        when (action) {
                            NotflixProfileMenuAction.Edit -> {
                                if (profilePinEnabled[profile.id] == true) {
                                    pinOverlayError = null
                                    pinOverlayState = ProfilePinOverlayState.VerifyCurrentForEdit(profile)
                                } else {
                                    profileToEdit = profile
                                }
                            }
                            NotflixProfileMenuAction.CopySettings -> {
                                settingsCopyError = null
                                settingsCopyTarget = profile
                            }
                            NotflixProfileMenuAction.SetPin,
                            NotflixProfileMenuAction.ChangePin -> {
                                pinOverlayError = null
                                pinOverlayState = if (profilePinEnabled[profile.id] == true) {
                                    ProfilePinOverlayState.VerifyCurrentForChange(profile)
                                } else {
                                    ProfilePinOverlayState.Set(profile)
                                }
                            }
                            NotflixProfileMenuAction.RemovePin -> {
                                pinOverlayError = null
                                pinOverlayState = ProfilePinOverlayState.VerifyCurrentForRemove(profile)
                            }
                            NotflixProfileMenuAction.Delete -> {
                                if (profilePinEnabled[profile.id] == true) {
                                    pinOverlayError = null
                                    pinOverlayState = ProfilePinOverlayState.VerifyCurrentForDelete(profile)
                                } else {
                                    profileToDelete = profile
                                }
                            }
                        }
                    }
                )
                return@let
            }
            val primaryDialogFocusRequester = remember(profile.id) { FocusRequester() }
            LaunchedEffect(profile.id) {
                repeat(2) { withFrameNanos { } }
                runCatching { primaryDialogFocusRequester.requestFocus() }
            }
            NuvioMenuDialog(
                title = stringResource(R.string.profile_selection_options_title),
                onDismiss = { longPressedProfile = null },
                suppressFirstKeyUp = suppressOptionsDialogFirstKeyUp
            ) {
                NuvioMenuRow(
                    stringResource(R.string.profile_edit_label),
                    modifier = Modifier.focusRequester(primaryDialogFocusRequester),
                    onClick = {
                        longPressedProfile = null
                        profileToEdit = profile
                    }
                )

                if (profiles.size > 1) {
                    NuvioMenuRow(
                        stringResource(R.string.profile_copy_settings_label),
                        onClick = {
                            longPressedProfile = null
                            settingsCopyError = null
                            settingsCopyTarget = profile
                        }
                    )
                }

                // Matched profiles (kept the same as each other).
                val matchedWith = profileMatchGroups.firstOrNull { profile.id in it }
                    ?.let { group -> profiles.filter { it.id in group && it.id != profile.id } }
                    .orEmpty()
                if (matchedWith.isNotEmpty()) {
                    NuvioMenuRow(
                        stringResource(R.string.profile_stop_matching),
                        description = stringResource(
                            R.string.profile_matched_with,
                            matchedWith.joinToString(", ") { it.name }
                        ),
                        onClick = {
                            longPressedProfile = null
                            viewModel.stopMatching(profile.id)
                            profileActionMessage = context.getString(
                                R.string.profile_stopped_matching,
                                profile.name
                            )
                        }
                    )
                }

                NuvioMenuRow(
                    if (profilePinEnabled[profile.id] == true) {
                        stringResource(R.string.profile_pin_change)
                    } else {
                        stringResource(R.string.profile_pin_set)
                    },
                    onClick = {
                        longPressedProfile = null
                        pinOverlayError = null
                        pinOverlayState = if (profilePinEnabled[profile.id] == true) {
                            ProfilePinOverlayState.VerifyCurrentForChange(profile)
                        } else {
                            ProfilePinOverlayState.Set(profile)
                        }
                    }
                )

                if (profilePinEnabled[profile.id] == true) {
                    NuvioMenuRow(
                        stringResource(R.string.profile_pin_remove),
                        onClick = {
                            longPressedProfile = null
                            pinOverlayError = null
                            pinOverlayState = ProfilePinOverlayState.VerifyCurrentForRemove(profile)
                        }
                    )
                }

                // Fork: locks opened with the primary profile's PIN.
                val primaryForLocks = profiles.firstOrNull { it.isPrimary }
                if (primaryForLocks != null) {
                    val lockedNow = if (profile.isPrimary) addProfileLockSetting else profile.id in settingsLockSetting
                    NuvioMenuRow(
                        stringResource(if (profile.isPrimary) R.string.profile_guard_add_title else R.string.profile_guard_settings_title),
                        value = stringResource(
                            when {
                                !lockedNow -> R.string.profile_guard_off
                                !primaryHasPin -> R.string.profile_guard_needs_pin
                                else -> R.string.profile_guard_on
                            }
                        ),
                        description = if (profile.isPrimary) {
                            stringResource(R.string.profile_guard_add_description, primaryForLocks.name)
                        } else {
                            stringResource(R.string.profile_guard_settings_description, primaryForLocks.name)
                        },
                        onClick = {
                            longPressedProfile = null
                            pinOverlayError = null
                            val apply: (Boolean) -> Unit = { locked ->
                                if (profile.isPrimary) guard.setAddProfileLocked(locked)
                                else guard.setSettingsLocked(profile.id, locked)
                                profileActionMessage = context.getString(
                                    when {
                                        !locked && profile.isPrimary -> R.string.profile_guard_add_unlocked
                                        !locked -> R.string.profile_guard_settings_unlocked
                                        profile.isPrimary -> R.string.profile_guard_add_locked
                                        else -> R.string.profile_guard_settings_locked
                                    },
                                    if (profile.isPrimary) primaryForLocks.name else profile.name,
                                    primaryForLocks.name
                                )
                            }
                            when {
                                // Turning a lock off needs the primary profile's PIN.
                                lockedNow && primaryHasPin -> {
                                    afterAdminPin = { apply(false) }
                                    pinOverlayState = ProfilePinOverlayState.AdminUnlock(primaryForLocks, AdminPinPurpose.ChangeLock)
                                }
                                lockedNow -> apply(false)
                                // Nothing to lock with yet: give the primary profile a PIN first.
                                !primaryHasPin -> {
                                    afterPinSet = { apply(true) }
                                    pinOverlayState = ProfilePinOverlayState.Set(primaryForLocks)
                                }
                                else -> apply(true)
                            }
                        }
                    )
                }

                if (!profile.isPrimary) {
                    NuvioMenuRow(
                        stringResource(R.string.profile_delete),
                        onClick = {
                            longPressedProfile = null
                            if (profilePinEnabled[profile.id] == true) {
                                pinOverlayError = null
                                pinOverlayState = ProfilePinOverlayState.VerifyCurrentForDelete(profile)
                            } else {
                                profileToDelete = profile
                            }
                        }
                    )
                }
            }
        }

        settingsCopyTarget?.let { targetProfile ->
            if (notflixSkin) {
                NotflixCopyProfileSettingsDialog(
                    profiles = profiles,
                    targetProfile = targetProfile,
                    avatarImageUrl = { source ->
                        source.avatarId?.let { avatarImageUrlsById[it] } ?: source.avatarUrl
                    },
                    isCopying = isCopyingSettings,
                    errorMessage = settingsCopyError,
                    onDismiss = {
                        settingsCopyError = null
                        settingsCopyTarget = null
                    },
                    onCopy = { sourceProfileId, copyProviderCredentials ->
                        settingsCopyError = null
                        val sourceName = profiles.firstOrNull { it.id == sourceProfileId }?.name.orEmpty()
                        viewModel.copyProfileSettings(
                            sourceProfileId = sourceProfileId,
                            targetProfileId = targetProfile.id,
                            copyProviderCredentials = copyProviderCredentials
                        ) { result ->
                            if (result.isSuccess) {
                                settingsCopyTarget = null
                                profileActionMessage = context.getString(
                                    R.string.profile_copy_settings_success,
                                    sourceName,
                                    targetProfile.name
                                )
                            } else {
                                settingsCopyError = context.getString(R.string.profile_copy_settings_error)
                            }
                        }
                    }
                )
                return@let
            }
            CopyProfileSettingsDialog(
                profiles = profiles,
                targetProfile = targetProfile,
                isCopying = isCopyingSettings,
                errorMessage = settingsCopyError,
                onDismiss = {
                    settingsCopyError = null
                    settingsCopyTarget = null
                },
                onChooseSettings = if (screenMode == ProfileSelectionMode.Management && onBackPress != null && activeProfileId == 1) {
                    {
                        settingsCopyError = null
                        settingsCopyTarget = null
                        com.nuvio.tv.settings.sharing.SharingLaunch.copyTarget = targetProfile.id
                        com.nuvio.tv.settings.sharing.SharingLaunch.pending.value = com.nuvio.tv.settings.sharing.SharingLaunch.Mode.COPY
                        onBackPress()
                    }
                } else null,
                onCopy = { sourceProfileId, copyProviderCredentials, copyLiveTv, keepMatched ->
                    settingsCopyError = null
                    val sourceName = profiles.firstOrNull { it.id == sourceProfileId }?.name.orEmpty()
                    viewModel.copyProfileSettings(
                        sourceProfileId = sourceProfileId,
                        targetProfileId = targetProfile.id,
                        copyProviderCredentials = copyProviderCredentials,
                        copyLiveTv = copyLiveTv,
                        keepMatched = keepMatched
                    ) { result ->
                        if (result.isSuccess) {
                            settingsCopyTarget = null
                            profileActionMessage = context.getString(
                                R.string.profile_copy_settings_success,
                                sourceName,
                                targetProfile.name
                            )
                        } else {
                            settingsCopyError = context.getString(R.string.profile_copy_settings_error)
                        }
                    }
                }
            )
        }

        // Delete confirmation dialog
        profileToDelete?.let { profile ->
            if (notflixSkin) {
                NotflixDeleteProfileDialog(
                    onDismiss = { profileToDelete = null },
                    onConfirm = {
                        viewModel.deleteProfile(profile.id)
                        profileToDelete = null
                    }
                )
                return@let
            }
            val primaryDialogFocusRequester = remember(profile.id) { FocusRequester() }
            LaunchedEffect(profile.id) {
                repeat(2) { withFrameNanos { } }
                runCatching { primaryDialogFocusRequester.requestFocus() }
            }
            NuvioDialog(
                onDismiss = { profileToDelete = null },
                title = stringResource(R.string.profile_delete_confirm_title),
                subtitle = stringResource(R.string.profile_delete_confirm_subtitle),
                width = 420.dp,
                suppressFirstKeyUp = false
            ) {
                NuvioActionButton(
                    text = stringResource(R.string.profile_delete_btn),
                    onClick = {
                        viewModel.deleteProfile(profile.id)
                        profileToDelete = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(primaryDialogFocusRequester),
                    danger = true
                )
            }
        }
    }
}
