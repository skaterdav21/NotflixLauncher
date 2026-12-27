@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.discover.ask

import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.theme.solidCardColor
import com.nuvio.tv.mobile.behindStatusBar
import com.nuvio.tv.ui.components.pageBackground
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.home.MODERN_LANDSCAPE_LOGO_GRADIENT
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.image.sizedHomeArtworkUrl
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.ui.components.GridContentCard
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.discover.DiscoverChip
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.textBoxKeys

internal val ASK_FOCUS_ROOM = 16.dp
/** A question's card on an upright phone, where the row scrolls. */
private val MOBILE_CARD = 220.dp

@Composable
fun AskScreen(
    onOpenTitle: (itemId: String, itemType: String) -> Unit,
    onBack: () -> Unit,
    viewModel: AskViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        viewModel.startPhonePage()
        onDispose { viewModel.stopPhonePage() }
    }
    BackHandler {
        when (state.stage) {
            AskStage.THINKING -> if (viewModel.leavesWithBack) onBack() else viewModel.cancelAsk()
            AskStage.RESULTS -> if (viewModel.leavesWithBack) onBack() else viewModel.backToAsk()
            AskStage.CHOOSE_AI -> if (state.keys.activeConfig != null) viewModel.backToAsk() else onBack()
            AskStage.ASK -> onBack()
        }
    }

    Box(Modifier.fillMaxSize().pageBackground()) {
        when (state.stage) {
            AskStage.CHOOSE_AI -> ChooseAiContent(state, viewModel)
            AskStage.ASK -> AskContent(state, viewModel)
            AskStage.THINKING -> ThinkingContent(state)
            AskStage.RESULTS -> ResultsContent(state, viewModel, onOpenTitle)
        }
    }
}

@Composable
internal fun pagePadding(): PaddingValues = PaddingValues(
    horizontal = (com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 20.dp) - ASK_FOCUS_ROOM).coerceAtLeast(0.dp),
    vertical = (com.nuvio.tv.mobile.discoverEdgeTall() - ASK_FOCUS_ROOM).coerceAtLeast(0.dp)
)

@Composable
internal fun Modifier.askGlass(shape: Shape): Modifier =
    background(solidCardColor.copy(alpha = .88f), shape)

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(NuvioTheme.radii.lg)
    Column(
        modifier = modifier.askGlass(shape).padding(NuvioTheme.spacing.lg),
        verticalArrangement = Arrangement.Center,
        content = content
    )
}

@Composable
internal fun AskButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true
) {
    DiscoverChip(label, onClick, modifier, primary = primary, enabled = enabled)
}

/** A focusable surface that keeps still when focused, so its neighbours never count as being below it. */
@Composable
internal fun AskCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(NuvioTheme.radii.md),
    fill: Color = Color.Transparent,
    focusedFill: Color = skinFocusFill(fill),
    onLongClick: (() -> Unit)? = null,
    onFocused: () -> Unit = {},
    content: @Composable () -> Unit
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .onFocusChanged { if (it.isFocused) onFocused() },
        shape = CardDefaults.shape(shape),
        scale = CardDefaults.scale(focusedScale = 1f),
        colors = CardDefaults.colors(
            containerColor = fill,
            focusedContainerColor = focusedFill,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContentColor = NuvioTheme.colors.TextPrimary
        ),
        border = CardDefaults.border(
            focusedBorder = Border(skinControlRing(NuvioTheme.spacing.xxs), shape = shape)
        )
    ) { content() }
}

@Composable
internal fun AskBackdrop(url: String?, heavyScrim: Boolean = false) {
    val background = NuvioTheme.colors.Background
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    Box(Modifier.fillMaxSize().behindStatusBar()) {
        Crossfade(targetState = url, animationSpec = tween(450)) { shown ->
            if (shown != null) {
                AsyncImage(
                    model = sizedHomeArtworkUrl(shown, 1280),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        val side = arrayOf(
            0f to background.copy(alpha = .96f),
            .42f to background.copy(alpha = .74f),
            .8f to background.copy(alpha = .12f)
        )
        Box(
            Modifier.fillMaxSize().background(
                if (ltr) Brush.horizontalGradient(*side)
                else Brush.horizontalGradient(*side.map { (at, color) -> (1f - at) to color }.sortedBy { it.first }.toTypedArray())
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    (if (heavyScrim) .22f else .28f) to Color.Transparent,
                    (if (heavyScrim) .5f else .56f) to background.copy(alpha = .78f),
                    (if (heavyScrim) .68f else .74f) to background
                )
            )
        )
    }
}

/** Slowly moving posters behind a page. Only the layer moves, so nothing is redrawn while it does. */
@Composable
internal fun PosterWall(posters: List<String>, drift: Boolean, scrim: Brush) {
    BoxWithConstraints(Modifier.fillMaxSize().behindStatusBar().clipToBounds()) {
        if (posters.isNotEmpty()) {
            val tile = maxWidth / 6.6f
            val gap = tile * .09f
            val shift = if (drift) {
                rememberInfiniteTransition().animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(46_000, easing = LinearEasing), RepeatMode.Reverse)
                )
            } else null
            val travel = with(LocalDensity.current) { tile.toPx() * .45f }
            Row(
                modifier = Modifier
                    .requiredWidth(maxWidth * 1.3f)
                    .requiredHeight(maxHeight * 1.5f)
                    .align(Alignment.Center)
                    .graphicsLayer {
                        rotationZ = -7f
                        translationY = -travel * (shift?.value ?: 0f)
                    },
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                repeat(WALL_COLUMNS) { column ->
                    Column(
                        modifier = Modifier.offset(y = if (column % 2 == 0) 0.dp else -tile * .55f),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        repeat(WALL_ROWS) { row ->
                            AsyncImage(
                                model = sizedHomeArtworkUrl(posters[(column * 5 + row * 3) % posters.size], 342),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(tile)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(NuvioTheme.radii.md))
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

private const val WALL_COLUMNS = 8
private const val WALL_ROWS = 5

@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = NuvioTheme.colors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
internal fun PhoneCard(state: AskUiState) {
    val shape = RoundedCornerShape(NuvioTheme.radii.lg)
    Row(
        modifier = Modifier.width(300.dp).askGlass(shape).padding(NuvioTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        state.phoneQr?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = stringResource(R.string.cd_qr_code),
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(NuvioTheme.radii.sm))
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)) {
            Text(stringResource(R.string.discover_question_phone_title), style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextPrimary)
            Text(state.phoneError ?: stringResource(R.string.discover_question_phone_hint), style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary)
        }
    }
}

@Composable
private fun AskContent(state: AskUiState, viewModel: AskViewModel) {
    var backdropAt by rememberSaveable { mutableIntStateOf(0) }
    var askToClear by remember { mutableStateOf(false) }
    var askToRemove by remember { mutableStateOf<AskAsked?>(null) }
    var removedAt by remember { mutableStateOf<Int?>(null) }
    val input = rememberAskInput()
    val requesters = remember { HashMap<AskSpot, FocusRequester>() }
    fun requester(spot: AskSpot): FocusRequester = when (spot) {
        AskSpot.Mic -> input.slots.mic
        AskSpot.Field -> input.slots.field
        else -> requesters.getOrPut(spot) { FocusRequester() }
    }
    val hasMic = input.hasMic
    val asked = state.asked
    val home = if (hasMic) AskSpot.Mic else AskSpot.Field

    fun Modifier.at(spot: AskSpot): Modifier = focusRequester(requester(spot)).focusProperties {
        fun target(move: AskMove): FocusRequester = when {
            input.voice.listening -> FocusRequester.Cancel
            input.slots.heard != null && move == AskMove.UP && spot is AskSpot.Starter -> input.slots.firstChoice
            else -> askFocusNext(spot, move, hasMic, asked.size)?.let { requester(it) } ?: FocusRequester.Cancel
        }
        up = target(AskMove.UP)
        down = target(AskMove.DOWN)
        start = target(AskMove.START)
        end = target(AskMove.END)
    }

    LaunchedEffect(asked) {
        val index = removedAt ?: return@LaunchedEffect
        removedAt = null
        askSpotAfterRemoval(index, asked.size, home)?.let { requester(it).requestFocusAfterFrames() }
    }

    AskBackdrop(state.starters.getOrNull(backdropAt)?.meta?.background)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(pagePadding())
            .verticalScroll(rememberScrollState())
            .padding(ASK_FOCUS_ROOM)
    ) {
        AskInputBar(
            input = input,
            onAsk = viewModel::ask,
            next = { spot, move -> askFocusNext(spot, move, hasMic, asked.size)?.let { requester(it) } },
            choicesDown = requester(AskSpot.Starter(0)),
            header = {
                Eyebrow(stringResource(R.string.discover_question_search_line))
                Spacer(Modifier.height(NuvioTheme.spacing.xs))
                Text(
                    stringResource(R.string.discover_mood_question),
                    style = if (com.nuvio.tv.mobile.rememberIsCompact()) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                Spacer(Modifier.height(NuvioTheme.spacing.md))
            },
            trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                val shape = RoundedCornerShape(NuvioTheme.radii.md)
                AskCard(onClick = viewModel::openChooseAi, modifier = Modifier.askGlass(shape).at(AskSpot.ChangeAi), shape = shape) {
                    Row(
                        modifier = Modifier.padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
                    ) {
                        state.keys.active?.let { ProviderMark(it, 20.dp) }
                        Text(state.providerName, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.discover_question_change_ai), Modifier.size(22.dp))
                    }
                }
                if (com.nuvio.tv.mobile.keyHintsShown) PhoneCard(state) // A phone types here itself
            }
            },
            idleLine = { voiceProblem ->
                val problem = voiceProblem ?: state.failure
                Text(
                    problem ?: stringResource(R.string.discover_question_sent_to, state.providerName),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (problem != null) NuvioTheme.colors.Error else NuvioTheme.colors.TextSecondary
                )
            }
        )
        Spacer(Modifier.height(NuvioTheme.spacing.lg))
        SectionHeading(stringResource(R.string.discover_question_try_these))
        val upright = com.nuvio.tv.mobile.rememberIsMobileView()
        Row(Modifier.fillMaxWidth().mobileScrollX(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            state.starters.forEachIndexed { index, starter ->
                StarterCard(
                    starter = starter,
                    onClick = { viewModel.ask(starter.text) },
                    onFocused = { backdropAt = index },
                    modifier = (if (upright) Modifier.width(MOBILE_CARD) else Modifier.weight(1f)).at(AskSpot.Starter(index))
                )
            }
        }
        if (asked.isNotEmpty()) {
            Spacer(Modifier.height(NuvioTheme.spacing.lg))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                SectionHeading(stringResource(R.string.discover_question_you_asked), bottom = 0.dp)
                AskButton(stringResource(R.string.discover_question_clear), { askToClear = true }, Modifier.at(AskSpot.Clear))
            }
            Spacer(Modifier.height(NuvioTheme.spacing.sm))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = if (upright) MOBILE_CARD else (maxWidth - NuvioTheme.spacing.md * (ASK_STARTERS - 1)) / ASK_STARTERS
                Row(
                    // clip-check: ok: its cards keep their size when highlighted
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = ASK_FOCUS_ROOM / 2),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    asked.forEachIndexed { index, item ->
                        AskedCard(
                            item = item,
                            onClick = { viewModel.ask(item.question) },
                            onLongClick = { askToRemove = item },
                            modifier = Modifier.width(width).at(AskSpot.Asked(index))
                        )
                    }
                }
            }
        }
    }

    if (askToClear) {
        NuvioDialog(
            onDismiss = { askToClear = false },
            title = stringResource(R.string.discover_question_clear_title),
            subtitle = stringResource(R.string.discover_question_clear_body)
        ) {
            val cancel = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { cancel.requestFocus() } }
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                AskButton(stringResource(R.string.action_cancel), { askToClear = false }, Modifier.focusRequester(cancel))
                AskButton(stringResource(R.string.discover_question_clear), {
                    askToClear = false
                    removedAt = 0
                    viewModel.clearAsked()
                })
            }
        }
    }
    askToRemove?.let { item ->
        NuvioDialog(onDismiss = { askToRemove = null }, title = item.question) {
            val confirm = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { confirm.requestFocus() } }
            Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                AskButton(stringResource(R.string.discover_question_remove_one), {
                    askToRemove = null
                    removedAt = asked.indexOf(item).coerceAtLeast(0)
                    viewModel.forgetAsked(item.question)
                }, Modifier.focusRequester(confirm), primary = true)
                item.rowId?.let { row ->
                    AskButton(stringResource(R.string.discover_question_remove_row), {
                        askToRemove = null
                        removedAt = asked.indexOf(item).coerceAtLeast(0)
                        viewModel.removeRow(row)
                    })
                }
                AskButton(stringResource(R.string.action_cancel), { askToRemove = null })
            }
        }
    }
}

@Composable
internal fun SectionHeading(text: String, bottom: Dp = NuvioTheme.spacing.md) =
    NuvioSectionHeading(text, Modifier.padding(bottom = bottom))

@Composable
private fun StarterCard(starter: AskStarter, onClick: () -> Unit, onFocused: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    AskCard(
        onClick = onClick,
        onFocused = onFocused,
        modifier = modifier.aspectRatio(16f / 9f),
        shape = shape,
        fill = NuvioTheme.colors.BackgroundCard,
        focusedFill = skinFocusFill(NuvioTheme.colors.BackgroundCard)
    ) {
        Box(Modifier.fillMaxSize().clip(shape)) {
            starter.meta?.background?.let {
                AsyncImage(
                    model = sizedHomeArtworkUrl(it, 780),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                Modifier.fillMaxSize().background(MODERN_LANDSCAPE_LOGO_GRADIENT)
            )
            Text(
                starter.text,
                style = MaterialTheme.typography.labelLarge,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(NuvioTheme.spacing.md)
            )
        }
    }
}

@Composable
private fun AskedCard(item: AskAsked, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    AskCard(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.aspectRatio(16f / 9f),
        shape = shape,
        fill = NuvioTheme.colors.BackgroundCard,
        focusedFill = skinFocusFill(NuvioTheme.colors.BackgroundCard)
    ) {
        Box(Modifier.fillMaxSize().clip(shape)) {
            Row(Modifier.fillMaxSize()) {
                item.posters.take(3).forEach { poster ->
                    AsyncImage(
                        model = sizedHomeArtworkUrl(poster, 342),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
            val veil = NuvioTheme.colors.Background
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.4f to Color.Transparent, .74f to veil.copy(alpha = .86f), 1f to veil.copy(alpha = .96f))))
            Column(
                modifier = Modifier.align(Alignment.BottomStart).padding(NuvioTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                if (item.rowId != null) {
                    Text(stringResource(R.string.discover_question_row_saved), style = MaterialTheme.typography.labelSmall, color = NuvioTheme.colors.TextPrimary)
                }
                Text(
                    item.question,
                    style = MaterialTheme.typography.labelLarge,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun MicButton(listening: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onFocused: () -> Unit = {}) {
    val secondary = NuvioTheme.colors.Secondary
    AskCard(
        onClick = onClick,
        onFocused = onFocused,
        modifier = modifier,
        shape = CircleShape,
        fill = if (listening) secondary else NuvioTheme.colors.BackgroundCard,
        focusedFill = secondary
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.fillMaxSize(.52f))
        }
    }
}

@Composable
internal fun QuestionField(value: String, onValueChange: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier = Modifier, placeholder: String? = null) {
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.take(com.nuvio.tv.core.discover.ask.ASK_MAX_QUESTION)) },
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.keyCode == KeyEvent.KEYCODE_ENTER || native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        onSubmit()
                        keyboard?.hide()
                    }
                    true
                } else false
            }
            .textBoxKeys(),
        keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = {
            onSubmit()
            keyboard?.hide()
        }),
        singleLine = true,
        shape = shape,
        placeholder = { Text(placeholder ?: stringResource(R.string.discover_question_type_prompt), color = NuvioTheme.colors.TextTertiary) },
        textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content, color = NuvioTheme.colors.TextPrimary),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = NuvioTheme.colors.FocusRing,
            unfocusedIndicatorColor = NuvioTheme.colors.Border,
            cursorColor = NuvioTheme.colors.FocusRing
        )
    )
}

@Composable
private fun ThinkingContent(state: AskUiState) {
    val background = NuvioTheme.colors.Background
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val stops = arrayOf(0f to background.copy(alpha = .97f), .55f to background.copy(alpha = .84f), 1f to background.copy(alpha = .38f))
    PosterWall(
        posters = state.wall,
        drift = true,
        scrim = if (ltr) Brush.horizontalGradient(*stops) else Brush.horizontalGradient(*stops.map { (at, c) -> (1f - at) to c }.sortedBy { it.first }.toTypedArray())
    )
    Column(
        modifier = Modifier.fillMaxSize().padding(pagePadding()).padding(ASK_FOCUS_ROOM),
        verticalArrangement = Arrangement.Center
    ) {
        Eyebrow(stringResource(R.string.discover_question_thinking, state.providerName))
        Spacer(Modifier.height(NuvioTheme.spacing.sm))
        Text(
            state.question,
            style = MaterialTheme.typography.displaySmall.copy(textDirection = TextDirection.Content),
            fontWeight = FontWeight.Bold,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.72f))
        )
        Spacer(Modifier.height(NuvioTheme.spacing.xl))
        MovingLine()
        Spacer(Modifier.height(NuvioTheme.spacing.sm))
        if (com.nuvio.tv.mobile.keyHintsShown) Text(stringResource(R.string.discover_question_cancel_hint), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
    }
}

@Composable
private fun MovingLine() {
    val ring = NuvioTheme.colors.FocusRing
    val track = NuvioTheme.colors.TextPrimary.copy(alpha = .14f)
    val moving = rememberInfiniteTransition()
    val at by moving.animateFloat(
        initialValue = -.34f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_700, easing = LinearEasing))
    )
    Canvas(Modifier.width(280.dp).height(4.dp).clip(RoundedCornerShape(NuvioTheme.radii.xxs))) {
        drawRect(track)
        drawRect(ring, topLeft = Offset(size.width * at, 0f), size = Size(size.width * .34f, size.height))
    }
}

private fun formatRuntime(minutes: String?): String? {
    val total = minutes?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    return if (total >= 60) "${total / 60}h ${total % 60}m" else "${total}m"
}

@Composable
private fun ResultsContent(state: AskUiState, viewModel: AskViewModel, onOpenTitle: (String, String) -> Unit) {
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    val items = state.items
    val focusedIndex = items.indexOfFirst { it.meta.id == focusedId }.coerceAtLeast(0)
    val focusedItem = items.getOrNull(focusedIndex)
    val gridState = rememberLazyGridState()
    val first = remember { FocusRequester() }
    val firstChip = remember { FocusRequester() }
    val againButton = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        gridState.scrollToItem(focusedIndex)
        // The card at that index is laid out a frame or two after the scroll.
        first.requestFocusAfterFrames()
    }

    var seenPressed by remember { mutableStateOf(false) }
    LaunchedEffect(state.showSeen) {
        if (!seenPressed) return@LaunchedEffect
        seenPressed = false
        val target = if (state.showSeen) items.indexOfFirst { it.seen }.coerceAtLeast(0) else 0
        gridState.animateScrollToItem(target)
    }

    AskBackdrop(focusedItem?.meta?.background, heavyScrim = true)
    Column(Modifier.fillMaxSize().padding(pagePadding()).padding(horizontal = ASK_FOCUS_ROOM).padding(top = ASK_FOCUS_ROOM)) {
        Row(Modifier.mobileScrollX(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            Eyebrow(state.question, if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.width(120.dp) else Modifier.weight(1f))
            AskButton(
                stringResource(R.string.discover_question_ask_again),
                viewModel::backToAsk,
                Modifier.focusRequester(againButton).focusProperties { down = firstChip }
            )
            AskButton(
                stringResource(if (state.rowSaved) R.string.discover_question_row_saved else R.string.discover_question_save_row),
                viewModel::saveRow,
                Modifier.focusProperties { down = firstChip },
                primary = true,
                enabled = !state.rowSaved
            )
        }
        Spacer(Modifier.height(NuvioTheme.spacing.sm))
        Box(Modifier.height(72.dp), contentAlignment = Alignment.CenterStart) {
            val logo = focusedItem?.meta?.logo
            if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = focusedItem.meta.name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxHeight().width(320.dp)
                )
            } else {
                Text(
                    focusedItem?.meta?.name.orEmpty(),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(NuvioTheme.spacing.xs))
        val meta = focusedItem?.meta
        val typeWord = stringResource(if (meta?.type == ContentType.SERIES) R.string.type_series else R.string.type_movie)
        Text(
            listOfNotNull(
                typeWord.takeIf { meta != null },
                meta?.releaseInfo,
                formatRuntime(meta?.runtime),
                meta?.genres?.take(3)?.joinToString(", ")?.takeIf(String::isNotBlank)
            ).joinToString("  •  "),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(NuvioTheme.spacing.xs))
        Text(
            state.rowMessage ?: focusedItem?.reason?.ifBlank { meta?.description }.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.62f)).heightIn(min = 52.dp)
        )
        Spacer(Modifier.height(NuvioTheme.spacing.sm))
        val intoGrid = if (items.isNotEmpty()) first else FocusRequester.Cancel
        Row(Modifier.fillMaxWidth().mobileScrollX(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            listOf(
                R.string.discover_picks_refine_violent, R.string.discover_picks_refine_older,
                R.string.discover_picks_refine_newer, R.string.discover_picks_refine_lighter
            ).forEachIndexed { index, chip ->
                val word = stringResource(chip)
                AskButton(
                    word,
                    { viewModel.ask(state.question + ". " + word) },
                    Modifier
                        .then(if (index == 0) Modifier.focusRequester(firstChip) else Modifier)
                        .focusProperties {
                            up = againButton
                            down = intoGrid
                        }
                )
            }
            if (state.seenCount > 0) {
                Spacer(Modifier.weight(1f))
                DiscoverChip(
                    stringResource(R.string.discover_question_show_watched, state.seenCount),
                    {
                        seenPressed = true
                        viewModel.toggleSeen()
                    },
                    Modifier.focusProperties {
                        up = againButton
                        down = intoGrid
                    },
                    on = state.showSeen
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(com.nuvio.tv.mobile.mobileDp(150.dp, 100.dp)),
            state = gridState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = NuvioTheme.spacing.md, horizontal = NuvioTheme.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            itemsIndexed(items, key = { _, item -> item.meta.id }) { index, item ->
                GridContentCard(
                    item = item.meta,
                    isWatched = item.watched,
                    focusRequester = if (index == focusedIndex) first else null,
                    showReleaseInfo = true,
                    onFocused = { focusedId = item.meta.id },
                    onClick = { onOpenTitle(item.meta.id, item.meta.apiType) }
                )
            }
        }
    }
}
