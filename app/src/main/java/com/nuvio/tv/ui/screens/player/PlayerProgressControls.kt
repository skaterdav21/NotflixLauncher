package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.components.skinNavContent
import com.nuvio.tv.ui.components.skinNavFill
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import com.nuvio.tv.ui.appearance.LocalNotflixControlColors
import com.nuvio.tv.ui.appearance.NotflixVisualSpec
import com.nuvio.tv.mobile.mobileSeek
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioMotion
import kotlinx.coroutines.delay
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.accentBrush
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.rememberSpokenPosition
import com.nuvio.tv.ui.util.spokenMore
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch

@Composable
internal fun PlayerControlsProgressBarHost(
    viewModel: PlayerViewModel,
    chapters: List<PlayerChapter>,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onUpKey: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    /** YouTube live: show the live bar even when the player doesn't report the stream as live. */
    forceLive: Boolean = false
) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()
    Box(modifier = Modifier.fillMaxWidth()) {
        Column {
            PlayerControlsProgressContent(playbackTimeline, chapters, focusRequester, upFocusRequester, downFocusRequester,
                onUpKey, onFocused, onClick,
                onSeekPreview = { delta -> viewModel.onEvent(PlayerEvent.OnPreviewSeekBy(delta)) },
                onSeekCommit = { viewModel.onEvent(PlayerEvent.OnCommitPreviewSeek) },
                isLive = playbackTimeline.isLive || forceLive)
        }
        SeekThumbOverBar(viewModel, playbackTimeline.currentPosition, playbackTimeline.duration)
    }
}

/**
 * True while a seek is under way and for a moment after the button is let go,
 * so a single tap still shows the picture (as the seek bar does).
 */
@Composable
private fun rememberSeekThumbShown(viewModel: PlayerViewModel): Boolean {
    val pending by remember(viewModel) {
        viewModel.uiState.map { it.pendingPreviewSeekPosition != null }.distinctUntilChanged()
    }.collectAsState(initial = false)
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(pending) {
        if (pending) {
            lingering = true
        } else if (lingering) {
            delay(SEEK_THUMB_LINGER_MS)
            lingering = false
        }
    }
    return pending || lingering
}

private const val SEEK_THUMB_LINGER_MS = 1_500L

/** The seek thumbnail above the bar while a seek is under way. */
@Composable
private fun BoxScope.SeekThumbOverBar(viewModel: PlayerViewModel, positionMs: Long, durationMs: Long) {
    val pending = rememberSeekThumbShown(viewModel)
    com.nuvio.tv.livetv.thumbs.SeekThumbAbove(
        owner = com.nuvio.tv.livetv.thumbs.SeekThumbs.Owner.MAIN,
        positionMs = positionMs,
        fraction = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
        timeLabel = com.nuvio.tv.livetv.thumbs.seekThumbTime(positionMs),
        visible = pending && durationMs > 0,
        modifier = Modifier.align(Alignment.TopStart)
    )
}

@Composable
internal fun PlayerControlsProgressContent(
    playbackTimeline: PlaybackTimelineState, chapters: List<PlayerChapter>, focusRequester: FocusRequester,
    upFocusRequester: FocusRequester? = null, downFocusRequester: FocusRequester? = null,
    onUpKey: (() -> Unit)? = null, onFocused: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
    onSeekPreview: (Long) -> Unit, onSeekCommit: () -> Unit,
    isLive: Boolean = playbackTimeline.isLive
) {
    ChapterTitle(chapters = chapters, positionMs = playbackTimeline.currentPosition)
    ProgressBar(
        chapters = chapters,
        currentPosition = playbackTimeline.currentPosition,
        duration = playbackTimeline.duration,
        onSeekPreview = onSeekPreview,
        onSeekCommit = onSeekCommit,
        focusRequester = focusRequester,
        upFocusRequester = upFocusRequester,
        downFocusRequester = downFocusRequester,
        onUpKey = onUpKey,
        onFocused = onFocused,
        onClick = onClick,
        bufferedPosition = playbackTimeline.bufferedPosition
    )
}

@Composable
internal fun PlayerControlsTimeTextHost(viewModel: PlayerViewModel, forceLive: Boolean = false) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()
    PlayerControlsTimeTextContent(playbackTimeline, forceLive)
}

@Composable
internal fun PlayerControlsTimeTextContent(playbackTimeline: PlaybackTimelineState, forceLive: Boolean = false) {
    val chrome = LocalNotflixPlayerChrome.current
    val timeText = if (playbackTimeline.isLive || forceLive) {
        // Live has no end time, just the marker, the way YouTube shows it.
        "LIVE"
    } else if (chrome) {
        if (playbackTimeline.duration <= 0) "—" else stringResource(R.string.notflix_player_remaining,
            formatTime((playbackTimeline.duration - playbackTimeline.currentPosition.coerceAtLeast(0)).coerceAtLeast(0)))
    } else {
        "${formatTime(playbackTimeline.currentPosition)} / ${formatTime(playbackTimeline.duration)}"
    }

    Text(
        text = timeText,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.9f)
    )
}

@Composable
internal fun ReportControlButton(
    reportId: String?,
    showReportId: Boolean,
    onClick: () -> Unit,
    enabled: Boolean,
    upFocusRequester: FocusRequester,
    onDownKey: () -> Unit,
    onFocused: () -> Unit
) {
    Box(contentAlignment = Alignment.Center) {
        ControlButton(
            icon = Icons.Default.BugReport,
            contentDescription = stringResource(R.string.player_report_issue),
            onClick = onClick,
            enabled = enabled,
            upFocusRequester = upFocusRequester,
            onDownKey = onDownKey,
            onFocused = onFocused
        )
        AnimatedVisibility(
            visible = showReportId && !reportId.isNullOrBlank(),
            enter = fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            exit = fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-30).dp)
        ) {
            Text(
                text = reportId.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

/** True for a row above the seek bar: its buttons name themselves above the icon, not below it. */
internal val LocalControlLabelAbove = androidx.compose.runtime.compositionLocalOf { false }

/** An icon's share of its button's size: 28 of 48 dp. */
private const val CONTROL_ICON = 28f / 48f

@Composable
internal fun ControlButton(
    icon: ImageVector,
    iconPainter: Painter? = null,
    contentDescription: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    /** Where Left and Right go from this button, for wrapping around the control row. */
    leftFocusRequester: FocusRequester? = null,
    rightFocusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    onDownKey: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    contentColor: Color = Color.White,
    /** What it stands on at rest (Music's Play on a phone); nothing for the others. */
    containerColor: Color = Color.Transparent,
    size: Dp = NuvioTheme.spacing.xxxl,
    /** A picture to show in place of the icon, drawn as a circle and not tinted. */
    avatarUrl: String? = null,
    buttonSize: androidx.compose.ui.unit.Dp? = null,
    iconSize: androidx.compose.ui.unit.Dp? = null
) {
    val chrome = LocalNotflixPlayerChrome.current
    val effectiveSize = buttonSize ?: if (chrome) 28.dp else size
    var isFocused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var longPressJob by remember { mutableStateOf<Job?>(null) }
    var longPressFired by remember { mutableStateOf(false) }

    // The highlighted button says what it does in a small label underneath, which takes no room in the row.
    Box(contentAlignment = Alignment.BottomCenter) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(effectiveSize)
            .then(if (chrome) Modifier.graphicsLayer { scaleX = if (isFocused) 1.08f else 1f; scaleY = scaleX }
                .drawWithContent {
                drawContent()
                if (isFocused) drawLine(Color.White, Offset(this.size.width * .25f, this.size.height - 1.dp.toPx()),
                    Offset(this.size.width * .75f, this.size.height - 1.dp.toPx()), 2.dp.toPx())
            } else Modifier)            .mobileTap(onClick = { if (enabled) onClick() }, onLongPress = onLongClick) // Fork: a finger tap in the mobile view
            .spokenMore(onLongClick)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .then(
                if (upFocusRequester != null) {
                    Modifier.focusProperties { up = upFocusRequester }
                } else {
                    Modifier
                }
            )
            .then(if (downFocusRequester != null) Modifier.focusProperties { down = downFocusRequester } else Modifier)
            .then(
                if (leftFocusRequester != null || rightFocusRequester != null) {
                    Modifier.focusProperties {
                        if (leftFocusRequester != null) left = leftFocusRequester
                        if (rightFocusRequester != null) right = rightFocusRequester
                    }
                } else {
                    Modifier
                }
            )
            .onPreviewKeyEvent { keyEvent ->
                if (enabled && onLongClick != null) {
                    val confirm = keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.Spacebar
                    if (confirm) {
                        when (keyEvent.type) {
                            KeyEventType.KeyDown -> {
                                if (keyEvent.nativeKeyEvent.flags and KeyEvent.FLAG_LONG_PRESS != 0) {
                                    longPressFired = true
                                    onLongClick.invoke()
                                    return@onPreviewKeyEvent true
                                }
                                if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                    longPressFired = false
                                    longPressJob?.cancel()
                                    longPressJob = scope.launch {
                                        delay(550)
                                        longPressFired = true
                                        onLongClick.invoke()
                                    }
                                }
                                return@onPreviewKeyEvent false
                            }
                            KeyEventType.KeyUp -> {
                                longPressJob?.cancel()
                                longPressJob = null
                                if (longPressFired) {
                                    longPressFired = false
                                    return@onPreviewKeyEvent true
                                }
                                return@onPreviewKeyEvent false
                            }
                            else -> {}
                        }
                    }
                }
                if (
                    upFocusRequester != null &&
                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP
                ) {
                    try {
                        upFocusRequester.requestFocus()
                    } catch (_: Exception) {}
                    true
                } else if (
                    (downFocusRequester != null || onDownKey != null) &&
                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                ) {
                    if (downFocusRequester != null) {
                        try { downFocusRequester.requestFocus() } catch (_: Exception) {}
                    } else onDownKey?.invoke()
                    true
                } else {
                    false
                }
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            },
        colors = IconButtonDefaults.colors(
            containerColor = containerColor,
            // Focus reads as a lighter glass pill with a white icon, not a solid white disc.
            focusedContainerColor = if (chrome) Color.Transparent else if (LocalNotflixControlColors.current) NuvioTheme.colors.Secondary else skinNavFill(true, Color(0x40FFFFFF)),
            contentColor = contentColor,
            focusedContentColor = if (chrome) Color.White else if (LocalNotflixControlColors.current) NuvioTheme.colors.OnSecondary else skinNavContent(true, Color.White)
        ),
        // Phone: no growing under the highlight; the row scrolls there, and cut the bigger button off at its edge.
        scale = if (com.nuvio.tv.mobile.rememberIsPhoneDevice()) IconButtonDefaults.scale(focusedScale = 1f) else IconButtonDefaults.scale(),
        shape = IconButtonDefaults.shape(shape = CircleShape)
    ) {
        if (avatarUrl != null) {
            coil3.compose.AsyncImage(
                model = avatarUrl,
                contentDescription = contentDescription,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(32.dp).clip(CircleShape)
            )
        } else if (iconPainter != null) {
            Icon(
                painter = iconPainter,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize ?: if (chrome) 18.dp else NuvioTheme.spacing.xl)
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize ?: if (chrome) 18.dp else size * CONTROL_ICON)
            )
        }
    }
    if (isFocused && contentDescription.isNotBlank() && !com.nuvio.tv.youtube.LocalNuTubeUpright.current) { // No room in the small upright video
        val labelGap = NuvioTheme.spacing.xs
        val buttonHeight = effectiveSize
        val labelAbove = LocalControlLabelAbove.current
        Text(
            contentDescription,
            style = MaterialTheme.typography.labelSmall,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1,
            modifier = Modifier
                .clearAndSetSemantics {} // The button itself says it
                .layout { measurable, _ ->
                    val label = measurable.measure(androidx.compose.ui.unit.Constraints())
                    // Below the button, or above it for the row that sits above the seek bar.
                    val y = if (labelAbove) -(buttonHeight.roundToPx() + labelGap.roundToPx() + label.height) else labelGap.roundToPx()
                    layout(0, 0) { label.place(-label.width / 2, y) }
                }
                .clip(CircleShape)
                .background(NuvioTheme.colors.Background.copy(alpha = 0.7f))
                .padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.xxs)
        )
    }
    }
}

@Composable
private fun ProgressBar(
    currentPosition: Long,
    duration: Long,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onUpKey: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    /** Position (ms) up to which content is buffered. Pass 0 to skip the overlay. */
    bufferedPosition: Long = 0L,
    /** Each chapter after the first gets a mark where it starts. */
    chapters: List<PlayerChapter> = emptyList()
) {
    val seekBarLabel = stringResource(R.string.cd_seek_bar)
    val chrome = LocalNotflixPlayerChrome.current
    val spokenPosition = stringResource(R.string.a11y_seek_position, formatTime(rememberSpokenPosition(currentPosition)), formatTime(duration))
    val accentBrush = if (chrome) Brush.linearGradient(listOf(NotflixVisualSpec.Accent, NotflixVisualSpec.Accent)) else NuvioTheme.palette.accentBrush()
    val progress = if (duration > 0) {
        (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val bufferedProgress = if (duration > 0 && bufferedPosition > currentPosition) {
        (bufferedPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(100),
        label = "progress"
    )
    val animatedBufferedProgress by animateFloatAsState(
        targetValue = bufferedProgress,
        animationSpec = tween(200),
        label = "bufferedProgress"
    )
    var isFocused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth().testTag("player_controls_progress")
            .height(if (chrome) 20.dp else if (com.nuvio.tv.mobile.rememberIsPhoneDevice()) 36.dp else NuvioTheme.spacing.md) // Fork: taller touch area in the mobile view
            .mobileSeek(currentPosition, duration, onSeekPreview, onSeekCommit) // Fork: tap or drag to seek in the mobile view
            .then(if (chrome) Modifier.drawWithContent {
                drawContent()
                if (isFocused) drawCircle(NotflixVisualSpec.Accent, 5.dp.toPx(),
                    Offset((size.width * animatedProgress).coerceIn(5.dp.toPx(), (size.width - 5.dp.toPx()).coerceAtLeast(5.dp.toPx())), size.height / 2))
            } else Modifier)
            .then(
                if (focusRequester != null) Modifier.focusRequester(focusRequester)
                else Modifier
            )
            .then(
                if (upFocusRequester != null || downFocusRequester != null) {
                    Modifier.focusProperties {
                        upFocusRequester?.let { up = it }
                        downFocusRequester?.let { down = it }
                    }
                } else {
                    Modifier
                }
            )
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused?.invoke()
            }
            .focusable()
            .semantics {
                contentDescription = seekBarLabel
                // TalkBack moves it ten seconds at a time.
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f, (duration / 10_000L - 1).coerceIn(0, 10_000).toInt())
                if (duration > 0) {
                    stateDescription = spokenPosition
                    setProgress { target ->
                        onSeekPreview((target.coerceIn(0f, 1f) * duration).toLong() - currentPosition)
                        onSeekCommit()
                        true
                    }
                }
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onSeekCommit()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (onClick != null) return@onPreviewKeyEvent true
                        }
                    }
                    return@onPreviewKeyEvent false
                }

                // testing additional key handling for DPAD_LEFT and DPAD_RIGHT to allow seek in focus (check)
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (onClick != null) {
                                // Ignore key-repeat so holding OK doesn't toggle repeatedly.
                                if (keyEvent.nativeKeyEvent.repeatCount == 0) onClick()
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (downFocusRequester != null) {
                                try {
                                    downFocusRequester.requestFocus()
                                } catch (_: Exception) {
                                }
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (upFocusRequester != null) {
                                try {
                                    upFocusRequester.requestFocus()
                                } catch (_: Exception) {
                                }
                                true
                            } else if (onUpKey != null) {
                                onUpKey.invoke()
                                true
                            } else {
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onSeekPreview(
                                PlayerScrubRates.deltaMsForKeyRepeat(
                                    repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                    forward = false
                                )
                            )
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onSeekPreview(
                                PlayerScrubRates.deltaMsForKeyRepeat(
                                    repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                    forward = true
                                )
                            )
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (chrome) { if (isFocused) 4.dp else 2.dp } else if (isFocused) NuvioTheme.spacing.md else NuvioTheme.spacing.sm)
                .clip(RoundedCornerShape(3.dp))
                .background(
                    if (isFocused) Color.White.copy(alpha = 0.45f)
                    else Color.White.copy(alpha = 0.3f)
                )
                .playerProgressFill(
                    progress = { animatedProgress },
                    bufferedProgress = { animatedBufferedProgress },
                    bufferedColor = if (chrome) Color.White.copy(alpha = .5f) else NuvioTheme.colors.Secondary,
                    playedBrush = accentBrush
                )
                // Chapter marks, drawn over the fill.
                .drawBehind {
                    if (chapters.isNotEmpty() && duration > 0) {
                        val markWidth = 2.dp.toPx()
                        chapters.forEach { chapter ->
                            val fraction = chapter.startMs.toFloat() / duration.toFloat()
                            if (fraction <= 0f || fraction >= 1f) return@forEach
                            drawRect(
                                color = Color.Black.copy(alpha = 0.6f),
                                topLeft = Offset(size.width * fraction - markWidth / 2f, 0f),
                                size = Size(markWidth, size.height)
                            )
                        }
                    }
                }
        )
    }
}

/** The name of the chapter at [positionMs], or "Chapter N" when the file gives it none. */
@Composable
private fun ChapterTitle(chapters: List<PlayerChapter>, positionMs: Long) {
    val index = PlayerChapters.indexAt(chapters, positionMs)
    if (index < 0) return
    Text(
        text = chapters[index].title ?: stringResource(R.string.player_chapter_number, index + 1),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.White.copy(alpha = 0.9f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(bottom = NuvioTheme.spacing.xs)
    )
}

@Composable
private fun SeekOverlay(
    currentPosition: Long,
    duration: Long,
    bufferedPosition: Long = 0L,
    chapters: List<PlayerChapter> = emptyList(),
    thumbVisible: Boolean = false,
    showChapterTitle: Boolean = true
) {
    val chrome = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    CompositionLocalProvider(LocalNotflixPlayerChrome provides chrome) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (chrome) 8.dp else NuvioTheme.spacing.xxl, vertical = if (chrome) 18.dp else NuvioTheme.spacing.xl)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            if (showChapterTitle) {
                ChapterTitle(chapters = chapters, positionMs = currentPosition)
            }
            Box {
                ProgressBar(
                    currentPosition = currentPosition,
                    duration = duration,
                    onSeekPreview = {},
                    onSeekCommit = {},
                    bufferedPosition = bufferedPosition,
                    chapters = chapters
                )
                // This overlay only shows while seeking.
                com.nuvio.tv.livetv.thumbs.SeekThumbAbove(
                    owner = com.nuvio.tv.livetv.thumbs.SeekThumbs.Owner.MAIN,
                    positionMs = currentPosition,
                    fraction = if (duration > 0) currentPosition.toFloat() / duration else 0f,
                    timeLabel = com.nuvio.tv.livetv.thumbs.seekThumbTime(currentPosition),
                    visible = thumbVisible && duration > 0,
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatTime(currentPosition)} / ${formatTime(duration)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f)
                )
            }
        }
    }
}
}

@Composable
internal fun SeekOverlayHost(
    viewModel: PlayerViewModel,
    chapters: List<PlayerChapter>,
    showChapterTitle: Boolean
) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()

    val pending = rememberSeekThumbShown(viewModel)
    SeekOverlay(
        currentPosition = playbackTimeline.currentPosition,
        duration = playbackTimeline.duration,
        bufferedPosition = playbackTimeline.bufferedPosition,
        chapters = chapters,
        thumbVisible = pending,
        showChapterTitle = showChapterTitle
    )
}
