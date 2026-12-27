package com.nuvio.tv.ui.screens.profile

import androidx.compose.foundation.layout.Row
import com.nuvio.tv.ui.theme.faded
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.createFocusRingStyle
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.mobile.mobileTapLong
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.CustomProfileBackgroundImage
import com.nuvio.tv.ui.components.LauncherLogo
import com.nuvio.tv.ui.components.ProfileGlowBackground
import com.nuvio.tv.ui.components.ProfileBackgroundImage
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import com.nuvio.tv.ui.util.spokenMore

@Composable
internal fun ProfileSelectionBackground(
    focusedAvatarColor: Color,
    profileBackground: ProfileBackgroundArtwork?,
    notflixSkin: Boolean = false
) {
    if (notflixSkin && profileBackground == null) {
        Box(Modifier.fillMaxSize().background(com.nuvio.tv.ui.appearance.NotflixVisualSpec.Background))
        return
    }
    AnimatedContent(
        targetState = profileBackground,
        transitionSpec = {
            fadeIn(tween(320)) togetherWith fadeOut(tween(240))
        },
        contentKey = { background ->
            when (background) {
                is ProfileBackgroundArtwork.Catalog -> "catalog:${background.background.id}"
                is ProfileBackgroundArtwork.Custom -> "custom:${background.url}"
                null -> null
            }
        },
        modifier = Modifier.fillMaxSize(),
        label = "profileBackground"
    ) { background ->
        when (background) {
            is ProfileBackgroundArtwork.Catalog -> ProfileBackgroundImage(
                background = background.background,
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
            )
            is ProfileBackgroundArtwork.Custom -> CustomProfileBackgroundImage(
                imageUrl = background.url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize()
            )
            // Home's Apps-row glow in the profile's colour.
            null -> ProfileGlowBackground(focusedAvatarColor, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun ProfileSelectionMainContent(
    notflixSkin: Boolean = false,
    screenTitle: String,
    screenSubtitle: String,
    screenHint: String,
    isManagementMode: Boolean,
    enabled: Boolean,
    profiles: List<UserProfile>,
    activeProfileId: Int,
    canAddProfile: Boolean,
    profilePinEnabled: Map<Int, Boolean>,
    avatarImageUrlsById: Map<String, String>,
    profileThemes: Map<Int, com.nuvio.tv.domain.model.AppTheme> = emptyMap(),
    kidsProfileIds: Set<Int> = emptySet(),
    onProfileFocused: (UserProfile?) -> Unit,
    onProfileSelected: (UserProfile) -> Unit,
    onProfileLongPress: (UserProfile) -> Unit,
    onAddProfileClick: () -> Unit
) {
    val phoneLook = com.nuvio.tv.mobile.rememberIsPhoneDevice() || com.nuvio.tv.mobile.rememberIsMobileView() // Nuvio's phone look: logo, one centred title, the profiles
    val low = com.nuvio.tv.mobile.rememberIsCompact() && !com.nuvio.tv.mobile.rememberIsMobileView() // Held sideways there's little height: the names must still fit
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (phoneLook) Modifier.statusBarsPadding() else Modifier)
            .padding(
                horizontal = if (phoneLook) 16.dp else ProfileSelectionSpacing.ScreenPaddingHorizontal,
                vertical = if (low) 8.dp else if (phoneLook) 40.dp else ProfileSelectionSpacing.ScreenPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LauncherLogo(modifier = Modifier.height(if (low) 48.dp else ProfileSelectionSpacing.LogoHeight))

        Spacer(modifier = Modifier.height(if (low) 8.dp else ProfileSelectionSpacing.LogoToHeading))

        Text(
            text = screenTitle,
            color = NuvioTheme.colors.TextPrimary,
            fontSize = if (phoneLook) 32.sp else 44.sp,
            lineHeight = com.nuvio.tv.mobile.mobileTitleLineHeight(if (phoneLook) 32.sp else 44.sp), // Wrapped title lines do not overlap in the mobile view
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        if (!phoneLook || isManagementMode) {
            Spacer(modifier = Modifier.height(ProfileSelectionSpacing.HeadingToSubheading))

            Text(
                text = screenSubtitle,
                color = NuvioTheme.colors.TextSecondary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))

        ProfileGrid(
            profiles = profiles,
            activeProfileId = activeProfileId,
            isManagementMode = isManagementMode,
            enabled = enabled,
            canAddProfile = canAddProfile,
            profilePinEnabled = profilePinEnabled,
            avatarImageUrlsById = avatarImageUrlsById,
            profileThemes = profileThemes,
            kidsProfileIds = kidsProfileIds,
            onProfileFocused = onProfileFocused,
            onProfileSelected = onProfileSelected,
            onProfileLongPress = onProfileLongPress,
            onAddProfileClick = onAddProfileClick
        )

        Spacer(modifier = Modifier.weight(1f, fill = true))

        if (!phoneLook || isManagementMode) Text(
            text = screenHint,
            color = NuvioTheme.colors.TextTertiary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
internal fun ProfileGrid(
    profiles: List<UserProfile>,
    activeProfileId: Int,
    isManagementMode: Boolean,
    enabled: Boolean,
    canAddProfile: Boolean,
    profilePinEnabled: Map<Int, Boolean>,
    avatarImageUrlsById: Map<String, String>,
    profileThemes: Map<Int, com.nuvio.tv.domain.model.AppTheme> = emptyMap(),
    kidsProfileIds: Set<Int> = emptySet(),
    onProfileFocused: (UserProfile?) -> Unit,
    onProfileSelected: (UserProfile) -> Unit,
    onProfileLongPress: (UserProfile) -> Unit,
    onAddProfileClick: () -> Unit
) {
    val totalItems = profiles.size + if (canAddProfile) 1 else 0
    val initialFocusIndex = remember(profiles, activeProfileId, canAddProfile) {
        profiles.indexOfFirst { it.id == activeProfileId }
            .takeIf { it >= 0 }
            ?: if (profiles.isNotEmpty()) 0 else if (canAddProfile) 0 else -1
    }
    val focusRequesters = remember(totalItems) {
        List(totalItems) { FocusRequester() }
    }
    var lastFocusedIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(totalItems, initialFocusIndex, isManagementMode, enabled) {
        repeat(2) { withFrameNanos { } }
        val focusIndex = lastFocusedIndex?.takeIf { it in focusRequesters.indices } ?: initialFocusIndex
        if (enabled && focusIndex in focusRequesters.indices) {
            runCatching { focusRequesters[focusIndex].requestFocus() }
        }
    }

    if (profiles.isEmpty() && !canAddProfile) {
        Text(
            text = stringResource(R.string.profile_selection_empty),
            color = NuvioTheme.colors.TextSecondary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium
        )
    } else {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val defaultGridWidth = profileGridWidth(
                itemCount = totalItems,
                cardWidth = ProfileSelectionSpacing.CardWidth,
                itemGap = ProfileSelectionSpacing.GridItemGap
            )
            val fullSizeTightGridWidth = profileGridWidth(
                itemCount = totalItems,
                cardWidth = ProfileSelectionSpacing.CardWidth,
                itemGap = ProfileSelectionSpacing.CompactGridItemGap
            )
            val useCompactCards = defaultGridWidth > maxWidth && fullSizeTightGridWidth > maxWidth
            val gridItemGap = if (defaultGridWidth > maxWidth) {
                ProfileSelectionSpacing.CompactGridItemGap
            } else {
                ProfileSelectionSpacing.GridItemGap
            }

            com.nuvio.tv.mobile.MobileWrapRow( // Wraps onto more lines in the mobile view
                horizontalArrangement = Arrangement.spacedBy(gridItemGap),
                verticalAlignment = Alignment.Top
            ) {
                profiles.forEachIndexed { index, profile ->
                    ProfileCard(
                        profile = profile,
                        avatarImageUrl = profile.avatarUrl?.takeIf { it.isNotBlank() }
                            ?: profile.avatarId?.let(avatarImageUrlsById::get),
                        focusRequester = focusRequesters[index],
                        enabled = enabled,
                        compact = useCompactCards,
                        profileTheme = profileThemes[profile.id],
                        kids = profile.id in kidsProfileIds,
                        onFocused = {
                            lastFocusedIndex = index
                            onProfileFocused(profile)
                        },
                        onClick = { onProfileSelected(profile) },
                        onLongPress = { onProfileLongPress(profile) }
                    )
                }
                if (canAddProfile) {
                    AddProfileCard(
                        focusRequester = focusRequesters[profiles.size],
                        enabled = enabled,
                        compact = useCompactCards,
                        onFocused = {
                            lastFocusedIndex = profiles.size
                            onProfileFocused(null)
                        },
                        onClick = onAddProfileClick
                    )
                }
            }
        }
    }
}

private fun profileGridWidth(
    itemCount: Int,
    cardWidth: Dp,
    itemGap: Dp
): Dp {
    if (itemCount <= 0) return 0.dp
    val gapCount = itemCount - 1
    return (cardWidth.value * itemCount + itemGap.value * gapCount).dp
}

@Composable
private fun ProfileCard(
    profile: UserProfile,
    avatarImageUrl: String?,
    focusRequester: FocusRequester,
    enabled: Boolean,
    compact: Boolean,
    profileTheme: com.nuvio.tv.domain.model.AppTheme? = null,
    kids: Boolean = false,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val interactionSource = remember { MutableInteractionSource() }
    val focusProgress by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(durationMillis = 210, easing = ProfileCardFocusEasing),
        label = "profileFocusProgress"
    )
    val profileFocusRing = remember(profileTheme) {
        profileTheme?.let {
            createFocusRingStyle(ThemeColors.getColorPalette(it))
        }
    }
    val itemScale = 1f + (0.04f * focusProgress)
    val avatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactAvatarSize else 96.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedAvatarSize else 102.dp,
        focusProgress
    )
    val outerAvatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactOuterAvatarSize else 114.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedOuterAvatarSize else 122.dp,
        focusProgress
    )
    val ringWidth = androidx.compose.ui.unit.lerp(NuvioTheme.spacing.hairline, 3.dp, focusProgress)
    val nameColor = lerp(
        NuvioTheme.colors.TextSecondary,
        NuvioTheme.colors.TextPrimary,
        focusProgress
    )
    val nameWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium

    Column(
        modifier = Modifier
            .width(
                if (compact) ProfileSelectionSpacing.CompactCardWidth
                else ProfileSelectionSpacing.CardWidth
            )
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
            }
            .focusRequester(focusRequester)
            .focusProperties { canFocus = enabled }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                        longPressTriggered = true
                        onLongPress()
                        return@onPreviewKeyEvent true
                    }
                }
                if (longPressKeyTracker.handle(native, ::isProfileSelectKey) {
                        longPressTriggered = true
                        onLongPress()
                    }
                ) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) {
                        longPressTriggered = false
                    }
                    return@onPreviewKeyEvent true
                }
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    longPressTriggered &&
                    (isProfileSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU)
                ) {
                    longPressTriggered = false
                    return@onPreviewKeyEvent true
                }
                false
            }
            .then(
                if (com.nuvio.tv.mobile.rememberIsPhoneDevice() || com.nuvio.tv.mobile.rememberIsMobileView()) { // A finger long-press manages the profile
                    Modifier.mobileTapLong(enabled, onClick, onLongPress)
                } else {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        enabled = enabled,
                        onClick = onClick
                    )
                }
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) this.onClick { onClick(); true } else disabled() // The finger's own tap says neither
            }
            .spokenMore(onLongPress.takeIf { enabled })
            .padding(
                horizontal = ProfileSelectionSpacing.CardPaddingHorizontal,
                vertical = ProfileSelectionSpacing.CardPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(
                if (compact) ProfileSelectionSpacing.CompactAvatarContainer
                else ProfileSelectionSpacing.AvatarContainer
            ).clearAndSetSemantics {}, // The name and badge below say what the picture and star show
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(outerAvatarSize)
                    .clip(CircleShape)
                    .border(
                        width = NuvioTheme.spacing.hairline,
                        color = NuvioTheme.colors.Border.faded(0.75f),
                        shape = CircleShape
                    )
                    .border(
                        border = (profileFocusRing ?: NuvioTheme.focusRing).border(ringWidth, focusProgress),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                // KIDS profiles without their own picture show the KIDS logo instead of the initial.
                if (kids && avatarImageUrl == null) Box(
                    Modifier.size(avatarSize).clip(CircleShape).background(parseProfileColor(profile.avatarColorHex)),
                    contentAlignment = Alignment.Center
                ) { KidsLogo((avatarSize.value * 0.26f).sp, kColor = Color.White) }
                else ProfileAvatarCircle(
                    name = profile.name,
                    colorHex = profile.avatarColorHex,
                    size = avatarSize,
                    avatarImageUrl = avatarImageUrl
                )
            }

            if (profile.isPrimary) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = NuvioTheme.spacing.xxs, y = NuvioTheme.spacing.hairline)
                        .size(if (compact) 22.dp else 26.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFB300), CircleShape)
                        .border(
                            width = NuvioTheme.spacing.xxs,
                            color = NuvioTheme.colors.Background,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "\u2605",
                        color = Color.White,
                        fontSize = if (compact) 12.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (compact) ProfileSelectionSpacing.CompactAvatarToName
                else ProfileSelectionSpacing.AvatarToName
            )
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.labelLarge.copy(
                    textDirection = profile.name.contentTextDirection()
                ),
                color = nameColor,
                fontSize = if (compact) 15.sp else 17.sp,
                fontWeight = nameWeight,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (kids) KidsLogo(if (compact) 13.sp else 15.sp)
        }

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.NameToMeta))

        Box(
            modifier = Modifier.height(ProfileSelectionSpacing.MetaSlotHeight),
            contentAlignment = Alignment.TopCenter
        ) {
            if (profile.isPrimary) {
                Text(
                    text = stringResource(R.string.profile_selection_primary_badge),
                    color = Color(0xFFFFB300),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

internal fun parseProfileColor(colorHex: String): Color {
    return runCatching { Color(android.graphics.Color.parseColor(colorHex)) }
        .getOrDefault(NuvioPrimitives.blue500)
}

@Composable
private fun AddProfileCard(
    focusRequester: FocusRequester,
    enabled: Boolean,
    compact: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val focusProgress by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(durationMillis = 210, easing = ProfileCardFocusEasing),
        label = "addFocusProgress"
    )
    val itemScale = 1f + (0.04f * focusProgress)
    val outerAvatarSize = androidx.compose.ui.unit.lerp(
        if (compact) ProfileSelectionSpacing.CompactOuterAvatarSize else 114.dp,
        if (compact) ProfileSelectionSpacing.CompactFocusedOuterAvatarSize else 122.dp,
        focusProgress
    )
    val ringWidth = androidx.compose.ui.unit.lerp(NuvioTheme.spacing.hairline, 3.dp, focusProgress)
    val nameColor = lerp(
        NuvioTheme.colors.TextTertiary,
        NuvioTheme.colors.TextPrimary,
        focusProgress
    )
    val plusColor = lerp(
        NuvioTheme.colors.TextTertiary,
        Color.White,
        focusProgress
    )
    val addBackgroundColor = lerp(
        Color.White.copy(alpha = 0.06f),
        Color.White.copy(alpha = 0.12f),
        focusProgress
    )

    Column(
        modifier = Modifier
            .width(
                if (compact) ProfileSelectionSpacing.CompactCardWidth
                else ProfileSelectionSpacing.CardWidth
            )
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
            }
            .focusRequester(focusRequester)
            .focusProperties { canFocus = enabled }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .semantics { role = Role.Button }
            .padding(
                horizontal = ProfileSelectionSpacing.CardPaddingHorizontal,
                vertical = ProfileSelectionSpacing.CardPaddingVertical
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(
                if (compact) ProfileSelectionSpacing.CompactAvatarContainer
                else ProfileSelectionSpacing.AvatarContainer
            ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(outerAvatarSize)
                    .clip(CircleShape)
                    .border(
                        width = NuvioTheme.spacing.hairline,
                        color = NuvioTheme.colors.Border.faded(0.5f),
                        shape = CircleShape
                    )
                    .border(
                        border = NuvioTheme.focusRing.border(ringWidth, focusProgress),
                        shape = CircleShape
                    )
                    .background(addBackgroundColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier.size(if (compact) 30.dp else 34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (compact) 22.dp else 26.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(plusColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(if (compact) 22.dp else 26.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(plusColor)
                    )
                }
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (compact) ProfileSelectionSpacing.CompactAvatarToName
                else ProfileSelectionSpacing.AvatarToName
            )
        )

        Text(
            text = stringResource(R.string.profile_add_new),
            color = nameColor,
            fontSize = if (compact) 15.sp else 17.sp,
            fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(ProfileSelectionSpacing.NameToMeta))
        Box(modifier = Modifier.height(ProfileSelectionSpacing.MetaSlotHeight))
    }
}
