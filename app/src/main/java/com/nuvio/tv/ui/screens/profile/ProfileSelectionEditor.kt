package com.nuvio.tv.ui.screens.profile

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.theme.NuvioTheme
import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.data.remote.supabase.AvatarCatalogItem
import com.nuvio.tv.data.remote.supabase.ProfileBackgroundCatalogItem
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.AvatarPickerGrid
import com.nuvio.tv.ui.components.ProfileBackgroundPicker
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.components.ProfileEditorTab
import com.nuvio.tv.ui.components.ProfileEditorTabs

internal data class KeyboardVisibilityState(
    val isVisible: Boolean,
    val bottomPx: Int
)

@Composable
internal fun CreateProfileOverlay(
    profiles: List<UserProfile>,
    avatarCatalog: List<AvatarCatalogItem>,
    isCreating: Boolean,
    onDismiss: () -> Unit,
    onCreateProfile: (
        name: String,
        colorHex: String,
        avatarId: String?,
        copyFromProfileId: Int?,
        copyProviderCredentials: Boolean,
        keepMatched: Boolean
    ) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var profileName by remember { mutableStateOf("") }
    var selectedColorHex by remember { mutableStateOf("#1E88E5") }
    var selectedAvatarId by remember { mutableStateOf<String?>(null) }
    var focusedAvatarName by remember { mutableStateOf<String?>(null) }
    var selectedCopySourceId by remember { mutableStateOf<Int?>(null) }
    var copyProviderCredentials by remember { mutableStateOf(false) }
    var keepMatched by remember { mutableStateOf(false) }
    var showSettingsSourceDialog by remember { mutableStateOf(false) }
    val selectedAvatar = remember(avatarCatalog, selectedAvatarId) {
        avatarCatalog.find { it.id == selectedAvatarId }
    }
    val nameFocusRequester = remember { FocusRequester() }
    val settingsFocusRequester = remember { FocusRequester() }
    val avatarFocusRequester = remember { FocusRequester() }
    var leftPanelFocusRequester by remember { mutableStateOf(nameFocusRequester) }

    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { nameFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    native.keyCode == AndroidKeyEvent.KEYCODE_BACK
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = ProfileSelectionSpacing.EditorPanelMaxWidth)
                .clip(RoundedCornerShape(20.dp))
                .background(NuvioTheme.colors.BackgroundElevated)
                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(NuvioTheme.spacing.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header row: title left, create button right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = NuvioTheme.spacing.xl),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.profile_create_title),
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                    OverlayButton(
                        text = stringResource(R.string.profile_cancel),
                        isPrimary = false,
                        enabled = !isCreating,
                        onClick = onDismiss
                    )
                    OverlayButton(
                        text = if (isCreating) stringResource(R.string.profile_creating)
                               else stringResource(R.string.profile_create_btn),
                        isPrimary = true,
                        enabled = profileName.isNotBlank() && !isCreating,
                        onClick = {
                            onCreateProfile(
                                profileName,
                                selectedColorHex,
                                selectedAvatarId,
                                selectedCopySourceId,
                                copyProviderCredentials,
                                keepMatched && selectedCopySourceId != null
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 360.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .width(ProfileSelectionSpacing.EditorPreviewWidth)
                        .padding(
                            start = NuvioTheme.spacing.xl,
                            top = NuvioTheme.spacing.md,
                            end = NuvioTheme.spacing.xl,
                            bottom = NuvioTheme.spacing.md
                        ),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ProfileAvatarCircle(
                        name = profileName.ifEmpty { "?" },
                        colorHex = selectedColorHex,
                        size = ProfileSelectionSpacing.EditorPreviewAvatarSize,
                        avatarImageUrl = selectedAvatar?.imageUrl
                    )

                    Text(
                        text = profileName.ifBlank { stringResource(R.string.profile_name_placeholder) },
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profileName.contentTextDirection()
                        ),
                        color = if (profileName.isBlank()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    ProfileNameField(
                        value = profileName,
                        onValueChange = { if (it.length <= 20) profileName = it },
                        focusRequester = nameFocusRequester,
                        rightFocusRequester = avatarFocusRequester.takeIf { avatarCatalog.isNotEmpty() },
                        onFocused = { leftPanelFocusRequester = nameFocusRequester }
                    )

                    val selectedCopySource = profiles.firstOrNull { it.id == selectedCopySourceId }
                    OverlayButton(
                        text = if (selectedCopySource == null) {
                            stringResource(R.string.profile_copy_settings_create_fresh)
                        } else {
                            stringResource(
                                R.string.profile_copy_settings_create_source,
                                selectedCopySource.name
                            )
                        },
                        isPrimary = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(settingsFocusRequester)
                            .focusProperties {
                                if (avatarCatalog.isNotEmpty()) end = avatarFocusRequester
                            }
                            .onFocusChanged {
                                if (it.isFocused) leftPanelFocusRequester = settingsFocusRequester
                            },
                        enabled = !isCreating,
                        onClick = { showSettingsSourceDialog = true }
                    )

                }

                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))
                EditorSectionDivider()
                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    Text(
                        text = stringResource(R.string.profile_choose_avatar),
                        modifier = Modifier.fillMaxWidth(),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = stringResource(R.string.profile_custom_avatar_web_panel_note),
                        modifier = Modifier.fillMaxWidth(),
                        color = NuvioTheme.colors.TextTertiary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    if (avatarCatalog.isNotEmpty()) {
                        AvatarPickerGrid(
                            avatars = avatarCatalog,
                            selectedAvatarId = selectedAvatarId,
                            onAvatarSelected = { avatar ->
                                if (selectedAvatarId == avatar.id) {
                                    selectedAvatarId = null
                                    selectedColorHex = "#1E88E5"
                                } else {
                                    selectedAvatarId = avatar.id
                                    avatar.bgColor?.let { selectedColorHex = it }
                                }
                            },
                            onAvatarFocused = { avatar ->
                                focusedAvatarName = avatar?.displayName
                            },
                            entryFocusRequester = avatarFocusRequester,
                            leftFocusRequester = if (isCreating) nameFocusRequester else leftPanelFocusRequester,
                            modifier = Modifier.heightIn(max = 320.dp)
                        )

                        Text(
                            text = focusedAvatarName ?: stringResource(R.string.profile_avatar_focus_hint),
                            modifier = Modifier.fillMaxWidth(),
                            color = if (focusedAvatarName != null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(NuvioTheme.colors.BackgroundCard)
                                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.profile_choose_avatar),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))
        }
    }

    if (showSettingsSourceDialog) {
        ProfileSettingsSourceDialog(
            profiles = profiles,
            selectedSourceProfileId = selectedCopySourceId,
            copyProviderCredentials = copyProviderCredentials,
            keepMatched = keepMatched,
            onDismiss = { showSettingsSourceDialog = false },
            onConfirm = { sourceProfileId, shouldCopyProviderCredentials, shouldKeepMatched ->
                selectedCopySourceId = sourceProfileId
                copyProviderCredentials = shouldCopyProviderCredentials
                keepMatched = shouldKeepMatched
                showSettingsSourceDialog = false
            }
        )
    }
}

@Composable
internal fun rememberKeyboardVisibilityState(): KeyboardVisibilityState {
    val view = LocalView.current
    var state by remember(view) { mutableStateOf(KeyboardVisibilityState(isVisible = false, bottomPx = 0)) }

    DisposableEffect(view) {
        val rect = Rect()
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            view.getWindowVisibleDisplayFrame(rect)
            val rootHeight = view.rootView.height
            val obscuredHeight = (rootHeight - rect.height()).coerceAtLeast(0)
            val rootInsets = ViewCompat.getRootWindowInsets(view)
            val imeInsets = rootInsets?.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = rootInsets?.isVisible(WindowInsetsCompat.Type.ime()) == true
            val threshold = (rootHeight * 0.12f).toInt()
            val keyboardVisible = imeVisible || obscuredHeight > threshold
            val bottomPx = when {
                imeVisible && imeInsets != null -> imeInsets.bottom
                keyboardVisible -> obscuredHeight
                else -> 0
            }
            state = KeyboardVisibilityState(
                isVisible = keyboardVisible,
                bottomPx = bottomPx
            )
        }

        view.viewTreeObserver.addOnGlobalLayoutListener(listener)
        listener.onGlobalLayout()
        onDispose {
            view.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        }
    }

    return state
}

@Composable
internal fun EditProfileOverlay(
    profile: UserProfile,
    avatarCatalog: List<AvatarCatalogItem>,
    profileBackgroundCatalog: List<ProfileBackgroundCatalogItem>,
    hasProfileBackgroundAccess: Boolean,
    isSaving: Boolean,
    avatarUrlResolver: (String?) -> String?,
    onDismiss: () -> Unit,
    onSaveProfile: (UserProfile) -> Unit
) {
    BackHandler(onBack = onDismiss)

    var profileName by remember { mutableStateOf(profile.name) }
    var selectedColorHex by remember { mutableStateOf(profile.avatarColorHex) }
    var selectedAvatarId by remember(profile.id, profile.avatarId) {
        mutableStateOf(profile.avatarId)
    }
    var selectedBackgroundId by remember(profile.id, profile.profileBackgroundId) {
        mutableStateOf(profile.profileBackgroundId)
    }
    var selectedBackgroundUrl by remember(profile.id, profile.profileBackgroundUrl) {
        mutableStateOf(profile.profileBackgroundUrl?.takeIf { it.isNotBlank() })
    }
    var selectedEditorTab by remember(profile.id) { mutableStateOf(ProfileEditorTab.Avatar) }
    var focusedAvatarName by remember { mutableStateOf<String?>(null) }
    val selectedAvatar = remember(avatarCatalog, selectedAvatarId) {
        avatarCatalog.find { it.id == selectedAvatarId }
    }
    val hasChangedAvatarSelection = selectedAvatarId != profile.avatarId
    val previewAvatarImageUrl = when {
        selectedAvatar != null -> selectedAvatar.imageUrl
        !hasChangedAvatarSelection -> profile.avatarUrl?.takeIf { it.isNotBlank() }
            ?: avatarUrlResolver(profile.avatarId)
        else -> null
    }
    val nameFocusRequester = remember { FocusRequester() }
    val cancelFocusRequester = remember { FocusRequester() }
    val avatarFocusRequester = remember { FocusRequester() }
    var leftPanelFocusRequester by remember { mutableStateOf(nameFocusRequester) }

    val phoneEditor = com.nuvio.tv.mobile.rememberIsMobileView() // No auto-opened keyboard on a phone
    LaunchedEffect(Unit) {
        if (phoneEditor) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { nameFocusRequester.requestFocus() }
    }

    LaunchedEffect(hasProfileBackgroundAccess) {
        if (!hasProfileBackgroundAccess) selectedEditorTab = ProfileEditorTab.Avatar
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    native.keyCode == AndroidKeyEvent.KEYCODE_BACK
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = ProfileSelectionSpacing.EditorPanelMaxWidth)
                .clip(RoundedCornerShape(20.dp))
                .background(NuvioTheme.colors.BackgroundElevated)
                .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(20.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .then(if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.statusBarsPadding().padding(vertical = 16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier) // Scrolls on a phone
                .padding(com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxl, 16.dp)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header row: title left, save button right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xl, 4.dp)),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
                    Text(
                        text = stringResource(R.string.profile_edit_header),
                        color = NuvioTheme.colors.TextSecondary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profile.name.contentTextDirection()
                        ),
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                OverlayButton(
                    text = if (isSaving) stringResource(R.string.profile_saving)
                           else stringResource(R.string.profile_save),
                    isPrimary = true,
                    enabled = profileName.isNotBlank() && !isSaving,
                    onClick = {
                        onSaveProfile(
                            profile.copy(
                                name = profileName,
                                avatarColorHex = selectedColorHex,
                                avatarId = selectedAvatarId,
                                avatarUrl = if (hasChangedAvatarSelection) null else profile.avatarUrl,
                                profileBackgroundId = selectedBackgroundId,
                                profileBackgroundUrl = selectedBackgroundUrl
                            )
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))

            val editorLeft: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                    ProfileAvatarCircle(
                        name = profileName.ifEmpty { "?" },
                        colorHex = selectedColorHex,
                        size = ProfileSelectionSpacing.EditorPreviewAvatarSize,
                        avatarImageUrl = previewAvatarImageUrl
                    )

                    Text(
                        text = profileName.ifBlank { stringResource(R.string.profile_name_placeholder) },
                        style = MaterialTheme.typography.labelLarge.copy(
                            textDirection = profileName.contentTextDirection()
                        ),
                        color = if (profileName.isBlank()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    ProfileNameField(
                        value = profileName,
                        onValueChange = { if (it.length <= 20) profileName = it },
                        focusRequester = nameFocusRequester,
                        rightFocusRequester = avatarFocusRequester.takeIf {
                            selectedEditorTab == ProfileEditorTab.Avatar && avatarCatalog.isNotEmpty()
                        },
                        onFocused = { leftPanelFocusRequester = nameFocusRequester }
                    )

                    OverlayButton(
                        text = stringResource(R.string.profile_cancel),
                        isPrimary = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(cancelFocusRequester)
                            .focusProperties {
                                if (selectedEditorTab == ProfileEditorTab.Avatar && avatarCatalog.isNotEmpty()) {
                                    end = avatarFocusRequester
                                }
                            }
                            .onFocusChanged {
                                if (it.isFocused) leftPanelFocusRequester = cancelFocusRequester
                            },
                        onClick = onDismiss
                    )
            }
            val editorRight: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                    ProfileEditorTabs(
                        selectedTab = selectedEditorTab,
                        showBackgroundTab = hasProfileBackgroundAccess,
                        onTabSelected = { selectedEditorTab = it },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    when (selectedEditorTab) {
                        ProfileEditorTab.Avatar -> {
                            Text(
                                text = stringResource(R.string.profile_choose_avatar),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = stringResource(R.string.profile_custom_avatar_web_panel_note),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            if (avatarCatalog.isNotEmpty()) {
                                AvatarPickerGrid(
                                    avatars = avatarCatalog,
                                    selectedAvatarId = selectedAvatarId,
                                    onAvatarSelected = { avatar ->
                                        if (selectedAvatarId == avatar.id) {
                                            selectedAvatarId = null
                                            selectedColorHex = profile.avatarColorHex
                                        } else {
                                            selectedAvatarId = avatar.id
                                            avatar.bgColor?.let { selectedColorHex = it }
                                        }
                                    },
                                    onAvatarFocused = { avatar ->
                                        focusedAvatarName = avatar?.displayName
                                    },
                                    entryFocusRequester = avatarFocusRequester,
                                    leftFocusRequester = leftPanelFocusRequester,
                                    modifier = Modifier.heightIn(max = 280.dp)
                                )

                                Text(
                                    text = focusedAvatarName ?: stringResource(R.string.profile_avatar_focus_hint),
                                    modifier = Modifier.fillMaxWidth(),
                                    color = if (focusedAvatarName != null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(NuvioTheme.colors.BackgroundCard)
                                        .border(
                                            NuvioTheme.spacing.hairline,
                                            NuvioTheme.colors.Border,
                                            RoundedCornerShape(18.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_choose_avatar),
                                        color = NuvioTheme.colors.TextTertiary,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }

                        ProfileEditorTab.Background -> {
                            Text(
                                text = stringResource(R.string.profile_choose_background),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = stringResource(R.string.profile_background_member_note),
                                modifier = Modifier.fillMaxWidth(),
                                color = NuvioTheme.colors.TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center
                            )

                            ProfileBackgroundPicker(
                                backgrounds = profileBackgroundCatalog,
                                selectedBackgroundId = selectedBackgroundId,
                                customBackgroundUrl = profile.profileBackgroundUrl,
                                selectedBackgroundUrl = selectedBackgroundUrl,
                                standardBackgroundColor = parseProfileColor(selectedColorHex),
                                onStandardBackgroundSelected = {
                                    selectedBackgroundId = null
                                    selectedBackgroundUrl = null
                                },
                                onBackgroundSelected = { background ->
                                    selectedBackgroundId = if (
                                        selectedBackgroundUrl == null &&
                                        selectedBackgroundId == background.id
                                    ) {
                                        null
                                    } else {
                                        background.id
                                    }
                                    selectedBackgroundUrl = null
                                },
                                onCustomBackgroundSelected = {
                                    val customUrl = profile.profileBackgroundUrl
                                        ?.takeIf { it.isNotBlank() }
                                    if (
                                        selectedBackgroundId == null &&
                                        selectedBackgroundUrl == customUrl
                                    ) {
                                        selectedBackgroundUrl = null
                                    } else {
                                        selectedBackgroundId = null
                                        selectedBackgroundUrl = customUrl
                                    }
                                }
                            )
                        }
                    }
            }
            if (com.nuvio.tv.mobile.rememberIsMobileView()) { // Stacked and scrollable on a phone
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = NuvioTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        content = editorLeft
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                        content = editorRight
                    )
                }
            } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 360.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .width(ProfileSelectionSpacing.EditorPreviewWidth)
                        .padding(start = NuvioTheme.spacing.xl, top = NuvioTheme.spacing.xl + ProfileSelectionSpacing.EditorPreviewTopOffset, end = NuvioTheme.spacing.xl, bottom = NuvioTheme.spacing.xl),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = editorLeft
                )

                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))
                EditorSectionDivider()
                Spacer(modifier = Modifier.width(ProfileSelectionSpacing.EditorDividerSpacing))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    content = editorRight
                )
            }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xl))
        }
    }
}

@Composable
private fun EditorSectionDivider() {
    Box(
        modifier = Modifier
            .padding(top = ProfileSelectionSpacing.EditorPreviewTopOffset)
            .width(NuvioTheme.spacing.hairline)
            .height(ProfileSelectionSpacing.EditorDividerHeight)
            .background(NuvioTheme.colors.Border.copy(alpha = 0.9f))
    )
}

@Composable
internal fun ProfileNameField(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
    rightFocusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier,
    // M52: Notflix draws the same editable field with its own flat surface.
    notflixSkin: Boolean = false
) {
    if (notflixSkin) {
        NotflixProfileNameField(
            value = value,
            onValueChange = onValueChange,
            focusRequester = focusRequester,
            modifier = modifier
        )
        return
    }
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val isRtl = isRtlLayout()
    val moveToAvatarsKey = if (isRtl) AndroidKeyEvent.KEYCODE_DPAD_LEFT else AndroidKeyEvent.KEYCODE_DPAD_RIGHT
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) NuvioTheme.colors.FocusBackground else Color.White.copy(alpha = 0.05f),
        animationSpec = tween(120),
        label = "profileNameBackground"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
        animationSpec = tween(120),
        label = "profileNameBorderWidth"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ProfileSelectionSpacing.EditorFieldRadius))
            .background(backgroundColor)
            .border(
                border = if (isFocused) {
                    NuvioTheme.focusRing.border(borderWidth)
                } else {
                    BorderStroke(borderWidth, NuvioTheme.colors.Border)
                },
                shape = RoundedCornerShape(ProfileSelectionSpacing.EditorFieldRadius)
            )
            .padding(horizontal = NuvioTheme.spacing.lg, vertical = 14.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.profile_name_placeholder),
                color = NuvioTheme.colors.TextTertiary,
                fontSize = 16.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (rightFocusRequester != null &&
                        native.action == AndroidKeyEvent.ACTION_DOWN &&
                        native.keyCode == moveToAvatarsKey
                    ) {
                        rightFocusRequester.requestFocus()
                    } else {
                        false
                    }
                }
                .focusRequester(focusRequester)
                .focusProperties {
                    if (rightFocusRequester != null) end = rightFocusRequester
                }
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .verticalDpadLeavesField(focusManager),
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 16.sp,
                textDirection = TextDirection.Content
            ),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.moveFocus(FocusDirection.Down)
                }
            ),
            cursorBrush = NuvioTheme.focusRing.brush()
        )
    }
}

/**
 * BasicTextField keeps Up/Down for its cursor even when single-line, so with the keyboard closed the
 * remote could never leave the name field (promoter 09-11). Up/Down move focus; Left/Right stay with the text.
 */
private fun Modifier.verticalDpadLeavesField(focusManager: androidx.compose.ui.focus.FocusManager): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            androidx.compose.ui.input.key.Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
            androidx.compose.ui.input.key.Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
            else -> false
        }
    }

/** M52: flat Notflix name field; 2 dp ink focus ring, Surface fill and brand body type. */
@Composable
private fun NotflixProfileNameField(
    value: String,
    onValueChange: (String) -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    val spec = com.nuvio.tv.ui.appearance.NotflixVisualSpec
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(spec.Surface, shape)
            .border(2.dp, if (isFocused) spec.Text else spec.Divider, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        if (value.isEmpty()) {
            Text(
                text = stringResource(R.string.profile_name_placeholder),
                color = spec.Secondary,
                fontFamily = spec.BodyFont,
                fontSize = 16.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { isFocused = it.isFocused }
                .verticalDpadLeavesField(focusManager),
            textStyle = TextStyle(
                color = spec.Text,
                fontSize = 16.sp,
                fontFamily = spec.BodyFont,
                textDirection = TextDirection.Content
            ),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.moveFocus(FocusDirection.Down)
                }
            ),
            cursorBrush = SolidColor(spec.Accent)
        )
    }
}

@Composable
internal fun OverlayButton(
    text: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.04f)
            isPrimary && isFocused -> NuvioTheme.colors.SecondaryVariant
            isPrimary -> NuvioTheme.colors.Secondary
            isFocused -> NuvioTheme.colors.FocusBackground
            else -> Color.White.copy(alpha = 0.06f)
        },
        animationSpec = tween(120),
        label = "btnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> NuvioTheme.colors.Border
            isFocused -> NuvioTheme.colors.FocusRing
            isPrimary -> NuvioTheme.colors.Secondary
            else -> NuvioTheme.colors.Border
        },
        animationSpec = tween(120),
        label = "btnBorder"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
        animationSpec = tween(120),
        label = "btnBorderWidth"
    )
    val textColor = when {
        !enabled -> NuvioTheme.colors.TextSecondary
        isPrimary && isFocused -> NuvioTheme.colors.OnSecondaryVariant
        isFocused -> NuvioTheme.colors.FocusContent
        isPrimary -> NuvioTheme.colors.OnSecondary
        else -> NuvioTheme.colors.TextPrimary
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(NuvioTheme.radii.md))
            .background(bgColor)
            .border(
                border = if (isFocused && enabled) {
                    NuvioTheme.focusRing.border(borderWidth)
                } else {
                    BorderStroke(borderWidth, borderColor)
                },
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (enabled && native.action == AndroidKeyEvent.ACTION_UP && isProfileSelectKey(native.keyCode)) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .semantics { role = Role.Button }
            .padding(horizontal = 28.dp, vertical = NuvioTheme.spacing.md),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
