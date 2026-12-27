package com.nuvio.tv.ui.screens.profile

import androidx.compose.ui.input.key.key
import com.nuvio.tv.ui.util.tapBehind
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.UserProfile

internal fun isProfileSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}

private fun keyCodeToDigit(keyCode: Int): Char? {
    return when (keyCode) {
        AndroidKeyEvent.KEYCODE_0,
        AndroidKeyEvent.KEYCODE_NUMPAD_0 -> '0'
        AndroidKeyEvent.KEYCODE_1,
        AndroidKeyEvent.KEYCODE_NUMPAD_1 -> '1'
        AndroidKeyEvent.KEYCODE_2,
        AndroidKeyEvent.KEYCODE_NUMPAD_2 -> '2'
        AndroidKeyEvent.KEYCODE_3,
        AndroidKeyEvent.KEYCODE_NUMPAD_3 -> '3'
        AndroidKeyEvent.KEYCODE_4,
        AndroidKeyEvent.KEYCODE_NUMPAD_4 -> '4'
        AndroidKeyEvent.KEYCODE_5,
        AndroidKeyEvent.KEYCODE_NUMPAD_5 -> '5'
        AndroidKeyEvent.KEYCODE_6,
        AndroidKeyEvent.KEYCODE_NUMPAD_6 -> '6'
        AndroidKeyEvent.KEYCODE_7,
        AndroidKeyEvent.KEYCODE_NUMPAD_7 -> '7'
        AndroidKeyEvent.KEYCODE_8,
        AndroidKeyEvent.KEYCODE_NUMPAD_8 -> '8'
        AndroidKeyEvent.KEYCODE_9,
        AndroidKeyEvent.KEYCODE_NUMPAD_9 -> '9'
        else -> null
    }
}

@Composable
internal fun ProfileUnlockDialog(
    profile: UserProfile,
    isWorking: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    com.nuvio.tv.mobile.MobileTouchDialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProfilePinOverlay(
            state = ProfilePinOverlayState.Unlock(profile),
            isWorking = isWorking,
            errorMessage = errorMessage,
            onClearError = onClearError,
            onDismiss = onDismiss,
            onSubmit = onSubmit,
        )
    }
}

@Composable
internal fun ProfilePinOverlay(
    state: ProfilePinOverlayState,
    isWorking: Boolean,
    errorMessage: String?,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
    // M52: Notflix skin draws the same state machine with its own numeral pad.
    notflixSkin: Boolean = false
) {
    val density = LocalDensity.current
    val keyboardState = rememberKeyboardVisibilityState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember(state) { FocusRequester() }
    val isSingleEntryMode = state !is ProfilePinOverlayState.Set
    var pin by remember(state) { mutableStateOf("") }
    var draftPin by remember(state) { mutableStateOf<String?>(null) }
    var entryStage by remember(state) { mutableStateOf(ProfilePinEntryStage.Create) }
    var internalErrorMessage by remember(state) { mutableStateOf<String?>(null) }
    var isInputFocused by remember(state) { mutableStateOf(false) }
    val shakeOffset = remember(state) { androidx.compose.animation.core.Animatable(0f) }
    val cursorAlpha by rememberInfiniteTransition(label = "pinCursor").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(520),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pinCursorAlpha"
    )
    val resolvedErrorMessage = if (isSingleEntryMode) errorMessage else internalErrorMessage ?: errorMessage
    val isErrorState = !resolvedErrorMessage.isNullOrEmpty()
    val mismatchMessage = stringResource(R.string.profile_pin_overlay_mismatch)
    val shouldUseCompactLayout = keyboardState.isVisible
    val headerFontSize by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 28f else 42f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeaderFontSize"
    )
    val headerLineHeight by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 34f else 48f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeaderLineHeight"
    )
    val supportFontSize by animateFloatAsState(
        targetValue = if (shouldUseCompactLayout) 16f else 18f,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinSupportFontSize"
    )
    val topPadding by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 40.dp else NuvioTheme.spacing.none,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinOverlayTopPadding"
    )
    val headingGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 10.dp else ProfileSelectionSpacing.PinKickerToHeading,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinHeadingGap"
    )
    val boxesGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) NuvioTheme.spacing.xl else ProfileSelectionSpacing.PinHeadingToBoxes,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxesGap"
    )
    val supportGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 18.dp else ProfileSelectionSpacing.PinBoxesToSupport,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinSupportGap"
    )
    val backHintGap by animateDpAsState(
        targetValue = if (shouldUseCompactLayout) 10.dp else 14.dp,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBackHintGap"
    )
    val contentBottomPadding = if (keyboardState.isVisible) {
        with(density) { keyboardState.bottomPx.toDp() } + 28.dp
    } else {
        28.dp
    }

    // The hidden PIN field is the overlay's only focusable, so focus always returns to it. It does
    // not open the keyboard on focus (that reopened it right after Back closed it, so Back could
    // never leave the overlay); the keyboard opens with the overlay and on OK instead. Back while
    // the keyboard is open only closes it, as the keyboard handles that key itself.
    BackHandler(onBack = onDismiss)

    suspend fun playErrorAnimation() {
        shakeOffset.snapTo(0f)
        listOf(-22f, 18f, -14f, 10f, -6f, 0f).forEach { offset ->
            shakeOffset.animateTo(offset, animationSpec = tween(42))
        }
    }

    LaunchedEffect(state) {
        if (notflixSkin) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrEmpty()) {
            pin = ""
            playErrorAnimation()
        }
    }

    LaunchedEffect(pin, entryStage, isWorking) {
        if (pin.length != ProfilePinLength || isWorking) return@LaunchedEffect
        // Clear pin before dispatching so the effect can't re-trigger with the
        // same input after isWorking flips back to false at the end of the RPC.
        if (isSingleEntryMode) {
            val submitted = pin
            pin = ""
            onSubmit(submitted)
        } else {
            if (entryStage == ProfilePinEntryStage.Create) {
                draftPin = pin
                pin = ""
                internalErrorMessage = null
                entryStage = ProfilePinEntryStage.Confirm
            } else if (draftPin == pin) {
                val submitted = pin
                pin = ""
                onSubmit(submitted)
            } else {
                pin = ""
                draftPin = null
                entryStage = ProfilePinEntryStage.Create
                internalErrorMessage = mismatchMessage
                playErrorAnimation()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (notflixSkin) Modifier else Modifier.tapBehind {
                runCatching { focusRequester.requestFocus() }
                keyboardController?.show()
            })
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != AndroidKeyEvent.ACTION_DOWN) {
                    return@onPreviewKeyEvent false
                }
                when (native.keyCode) {
                    AndroidKeyEvent.KEYCODE_BACK,
                    AndroidKeyEvent.KEYCODE_ESCAPE -> {
                        onDismiss()
                        true
                    }

                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        // Notflix Launcher: the Notflix skin has its own number pad, so OK must reach the
                        // focused pad key. Opening the keyboard here sent digits to a field that isn't there.
                        if (notflixSkin) return@onPreviewKeyEvent false
                        runCatching { focusRequester.requestFocus() }
                        keyboardController?.show()
                        true
                    }

                    AndroidKeyEvent.KEYCODE_DEL,
                    AndroidKeyEvent.KEYCODE_CLEAR -> {
                        if (!isWorking && pin.isNotEmpty()) {
                            pin = pin.dropLast(1)
                            if (!errorMessage.isNullOrEmpty()) onClearError()
                            if (!isSingleEntryMode) internalErrorMessage = null
                        }
                        true
                    }

                    else -> {
                        val digit = keyCodeToDigit(native.keyCode)
                        if (digit != null && !isWorking && pin.length < ProfilePinLength) {
                            pin += digit
                            if (!errorMessage.isNullOrEmpty()) onClearError()
                            if (!isSingleEntryMode) internalErrorMessage = null
                            true
                        } else {
                            false
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val headingText = when {
            state is ProfilePinOverlayState.Unlock -> stringResource(R.string.profile_pin_overlay_unlock_heading, state.profile.name)
            state is ProfilePinOverlayState.UnlockForAgeLimitChange -> stringResource(R.string.profile_pin_overlay_age_limit_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForEdit -> stringResource(R.string.profile_pin_overlay_edit_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForChange -> stringResource(R.string.profile_pin_overlay_change_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForRemove -> stringResource(R.string.profile_pin_overlay_remove_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.VerifyCurrentForDelete -> stringResource(R.string.profile_pin_overlay_delete_verify_heading, state.profile.name)
            state is ProfilePinOverlayState.AdminUnlock -> stringResource(R.string.profile_guard_pin_heading, state.profile.name)
            entryStage == ProfilePinEntryStage.Confirm -> stringResource(R.string.profile_pin_overlay_confirm_heading)
            else -> stringResource(R.string.profile_pin_overlay_set_heading, state.profile.name)
        }
        val supportText = when {
            !resolvedErrorMessage.isNullOrEmpty() -> resolvedErrorMessage
            isWorking && isSingleEntryMode -> stringResource(R.string.profile_pin_verifying)
            isWorking -> stringResource(R.string.action_saving)
            state is ProfilePinOverlayState.Unlock -> stringResource(R.string.profile_pin_overlay_unlock_support)
            state is ProfilePinOverlayState.UnlockForAgeLimitChange -> stringResource(R.string.profile_pin_overlay_age_limit_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForEdit -> stringResource(R.string.profile_pin_overlay_edit_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForChange -> stringResource(R.string.profile_pin_overlay_change_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForRemove -> stringResource(R.string.profile_pin_overlay_remove_verify_support)
            state is ProfilePinOverlayState.VerifyCurrentForDelete -> stringResource(R.string.profile_pin_overlay_delete_verify_support)
            state is ProfilePinOverlayState.AdminUnlock -> adminPinSupport(state.purpose)
            entryStage == ProfilePinEntryStage.Confirm -> stringResource(R.string.profile_pin_overlay_confirm_support)
            else -> stringResource(R.string.profile_pin_overlay_set_support)
        }
        val supportTextColor = if (isErrorState) {
            Color(0xFFFF8E8E)
        } else {
            NuvioTheme.colors.TextSecondary
        }

        if (notflixSkin) {
            NotflixPinOverlayContent(
                heading = headingText,
                support = supportText,
                isError = isErrorState,
                isWorking = isWorking,
                value = pin,
                showForgotHint = state is ProfilePinOverlayState.Unlock ||
                    state is ProfilePinOverlayState.UnlockForAgeLimitChange ||
                    state is ProfilePinOverlayState.VerifyCurrentForEdit ||
                    state is ProfilePinOverlayState.VerifyCurrentForChange ||
                    state is ProfilePinOverlayState.VerifyCurrentForRemove ||
                    state is ProfilePinOverlayState.VerifyCurrentForDelete,
                onDigit = { digit ->
                    if (!isWorking && pin.length < ProfilePinLength) {
                        pin += digit
                        if (!errorMessage.isNullOrEmpty()) onClearError()
                        if (!isSingleEntryMode) internalErrorMessage = null
                    }
                },
                onDelete = {
                    if (!isWorking && pin.isNotEmpty()) {
                        pin = pin.dropLast(1)
                        if (!errorMessage.isNullOrEmpty()) onClearError()
                        if (!isSingleEntryMode) internalErrorMessage = null
                    }
                }
            )
            return@Box
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = com.nuvio.tv.mobile.mobileDp(ProfileSelectionSpacing.ScreenPaddingHorizontal, 16.dp)),
            verticalArrangement = if (shouldUseCompactLayout) Arrangement.Top else Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            Spacer(modifier = Modifier.height(headingGap))

            Text(
                text = headingText,
                color = NuvioTheme.colors.TextPrimary,
                fontSize = headerFontSize.sp,
                lineHeight = headerLineHeight.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(boxesGap))

            ProfilePinBoxes(
                value = pin,
                isWorking = isWorking,
                isErrorState = isErrorState,
                isInputFocused = isInputFocused,
                cursorAlpha = cursorAlpha,
                compactMode = shouldUseCompactLayout,
                modifier = Modifier.graphicsLayer {
                    translationX = shakeOffset.value
                }
            )

            Spacer(modifier = Modifier.height(supportGap))

            Text(
                text = supportText,
                modifier = Modifier
                    .widthIn(max = ProfileSelectionSpacing.PinSupportMaxWidth)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = supportTextColor,
                fontSize = supportFontSize.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp
            )

            if (state is ProfilePinOverlayState.Unlock ||
                state is ProfilePinOverlayState.UnlockForAgeLimitChange ||
                state is ProfilePinOverlayState.VerifyCurrentForEdit ||
                state is ProfilePinOverlayState.VerifyCurrentForChange ||
                state is ProfilePinOverlayState.VerifyCurrentForRemove ||
                state is ProfilePinOverlayState.VerifyCurrentForDelete ||
                state is ProfilePinOverlayState.AdminUnlock
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.profile_pin_overlay_forgot_hint),
                    modifier = Modifier.widthIn(max = ProfileSelectionSpacing.PinSupportMaxWidth),
                    color = NuvioTheme.colors.TextTertiary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp
                )
            }

            Spacer(modifier = Modifier.height(backHintGap))

            if (com.nuvio.tv.mobile.rememberIsMobileView()) { // A Cancel button instead of "press back" on a phone
                OverlayButton(
                    text = stringResource(R.string.profile_cancel),
                    isPrimary = false,
                    modifier = Modifier.widthIn(min = 200.dp),
                    onClick = onDismiss
                )
            } else {
            Text(
                text = stringResource(R.string.profile_pin_overlay_back_hint),
                color = NuvioTheme.colors.TextTertiary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            }

            Spacer(modifier = Modifier.height(contentBottomPadding))
        }

        val pinFieldLabel = stringResource(R.string.profile_pin_enter)

        BasicTextField( // theme-check: ok: the page handles OK, and the highlight has nowhere else to go
            value = pin,
            onValueChange = { value ->
                if (!isWorking) {
                    pin = value.filter(Char::isDigit).take(ProfilePinLength)
                    if (!errorMessage.isNullOrEmpty()) onClearError()
                    if (!isSingleEntryMode) internalErrorMessage = null
                }
            },
            modifier = Modifier
                .size(NuvioTheme.spacing.hairline)
                .graphicsLayer { alpha = 0f }
                .semantics { contentDescription = pinFieldLabel }
                .focusRequester(focusRequester)
                .onFocusChanged { state ->
                    isInputFocused = state.isFocused
                },
            singleLine = true,
            textStyle = TextStyle(color = Color.Transparent, textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                showKeyboardOnFocus = false
            ),
            cursorBrush = SolidColor(Color.Transparent)
        )
    }
}

@Composable
private fun ProfilePinBoxes(
    value: String,
    isWorking: Boolean,
    isErrorState: Boolean,
    isInputFocused: Boolean,
    cursorAlpha: Float,
    compactMode: Boolean,
    modifier: Modifier = Modifier
) {
    val boxSize by animateDpAsState(
        targetValue = com.nuvio.tv.mobile.mobileDp(if (compactMode) 90.dp else ProfileSelectionSpacing.PinBoxSize, 64.dp), // Four boxes fit a phone
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxSize"
    )
    val boxGap by animateDpAsState(
        targetValue = com.nuvio.tv.mobile.mobileDp(if (compactMode) 10.dp else ProfileSelectionSpacing.PinBoxGap, 10.dp),
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinBoxGap"
    )
    val activeCursorHeight by animateDpAsState(
        targetValue = if (compactMode) 28.dp else 40.dp,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinCursorHeight"
    )
    val dotSize by animateDpAsState(
        targetValue = if (compactMode) NuvioTheme.spacing.md else NuvioTheme.spacing.lg,
        animationSpec = tween(NuvioMotion.tokens.durations.fast),
        label = "pinDotSize"
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(boxGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(ProfilePinLength) { index ->
            val isFilled = index < value.length
            val isActive = index == value.length.coerceAtMost(ProfilePinLength - 1) &&
                value.length < ProfilePinLength &&
                isInputFocused &&
                !isWorking
            val borderColor by animateColorAsState(
                targetValue = when {
                    isErrorState -> Color(0xFFE35D5D)
                    isFilled -> Color.White.copy(alpha = 0.92f)
                    isActive -> Color.White
                    else -> Color.White.copy(alpha = 0.72f)
                },
                animationSpec = tween(140),
                label = "pinBoxBorder"
            )
            val backgroundColor by animateColorAsState(
                targetValue = when {
                    isErrorState -> Color(0xFF311818).copy(alpha = 0.76f)
                    isFilled -> Color.White.copy(alpha = 0.07f)
                    isActive -> Color.White.copy(alpha = 0.04f)
                    else -> Color.Transparent
                },
                animationSpec = tween(140),
                label = "pinBoxBackground"
            )
            val borderWidth by animateDpAsState(
                targetValue = if (isActive || isErrorState) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
                animationSpec = tween(140),
                label = "pinBoxBorderWidth"
            )

            Box(
                modifier = Modifier
                    .size(boxSize)
                    .clip(RoundedCornerShape(NuvioTheme.radii.xxs))
                    .background(backgroundColor)
                    .border(
                        border = if (isActive && !isErrorState) {
                            NuvioTheme.focusRing.border(borderWidth)
                        } else {
                            BorderStroke(borderWidth, borderColor)
                        },
                        shape = RoundedCornerShape(NuvioTheme.radii.xxs)
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isFilled -> {
                        Box(
                            modifier = Modifier
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }

                    isActive -> {
                        Box(
                            modifier = Modifier
                                .width(NuvioTheme.spacing.xxs)
                                .height(activeCursorHeight)
                                .background(Color.White.copy(alpha = cursorAlpha))
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun adminPinSupport(purpose: AdminPinPurpose): String = stringResource(
    when (purpose) {
        AdminPinPurpose.AddProfile -> R.string.profile_guard_pin_add_support
        AdminPinPurpose.Settings -> R.string.profile_guard_pin_settings_support
        AdminPinPurpose.ChangeLock -> R.string.profile_guard_pin_change_support
    }
)
