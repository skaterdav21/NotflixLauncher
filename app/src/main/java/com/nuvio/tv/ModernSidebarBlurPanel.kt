package com.nuvio.tv

import com.nuvio.tv.mobile.mobileTap

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import com.nuvio.tv.livetv.ui.shrinkToFit
import com.nuvio.tv.livetv.ui.sideMenuArrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioRadii
import com.nuvio.tv.ui.theme.NuvioStrokes
import com.nuvio.tv.ui.components.listEdgeFade
import com.nuvio.tv.ui.components.skinNavContent
import com.nuvio.tv.ui.components.skinNavFill
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.accentBrush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithCache
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.hazeEffect

private val SidebarLeadingVisualSize = NuvioComponents.tokens.sidebar.leadingVisual
private val SidebarContentGap = NuvioComponents.tokens.sidebar.contentGap

@Composable
internal fun ModernSidebarBlurPanel(
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    keepSidebarFocusDuringCollapse: Boolean,
    sidebarLabelAlpha: Float,
    sidebarIconScale: Float,
    sidebarExpandProgressState: State<Float>,
    blurEnabled: Boolean,
    sidebarHazeState: HazeState,
    panelShape: RoundedCornerShape,
    drawerItemFocusRequesters: Map<String, FocusRequester>,
    onDrawerItemFocused: (Int) -> Unit,
    onDrawerItemClick: (String) -> Unit
) {
    val showPanelBlur by remember(blurEnabled, sidebarExpandProgressState) {
        derivedStateOf { blurEnabled && sidebarExpandProgressState.value > 0.34f }
    }
    val blurPanelRadius = NuvioTheme.effects.blurPanel
    val expandedPanelBlurModifier = if (showPanelBlur) {
        Modifier.hazeEffect(state = sidebarHazeState) {
            val delayedBlurProgress =
                ((sidebarExpandProgressState.value - 0.34f) / 0.66f).coerceIn(0f, 1f)
            blurRadius = blurPanelRadius * delayedBlurProgress
            noiseFactor = 0.04f * delayedBlurProgress
            inputScale = HazeInputScale.Fixed(0.66f)
        }
    } else {
        Modifier
    }
    val colors = NuvioTheme.colors
    val bgElevated = colors.BackgroundElevated
    val bgCard = colors.BackgroundCard
    val borderBase = colors.Border
    val isAmoledBlack = bgElevated == Color.Black
    val panelBackgroundBrush = remember(blurEnabled, isAmoledBlack, bgElevated, bgCard) {
        val baseColor = if (isAmoledBlack) Color.Black else Color(0xFF161618)
        val alpha = when {
            blurEnabled -> 0.65f
            isAmoledBlack -> 1f
            else -> 0.97f
        }
        Brush.verticalGradient(listOf(
            baseColor.copy(alpha = alpha),
            baseColor.copy(alpha = alpha)
        ))
    }
    val panelBorderColor = remember(isAmoledBlack, blurEnabled, borderBase) {
        if (!blurEnabled && isAmoledBlack) borderBase.copy(alpha = 0.9f) else Color.Transparent
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .graphicsLayer {
                val p = sidebarExpandProgressState.value
                alpha = p
                val s = 0.97f + (0.03f * p)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .then(
                if (NuvioTheme.skin.panel != null) Modifier.skinPanel(panelShape)
                else Modifier
                    .clip(panelShape)
                    .then(expandedPanelBlurModifier)
                    .background(brush = panelBackgroundBrush, shape = panelShape)
                    .then(
                        if (panelBorderColor != Color.Transparent) {
                            Modifier.border(width = NuvioStrokes.tokens.hairline, color = panelBorderColor, shape = panelShape)
                        } else {
                            Modifier
                        }
                    )
            )
            .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs)
    ) {
        // Every page in one menu. Slimmer items, a thin line between Nuvio's pages
        // and the Live TV pages, Settings kept at the bottom, and the list in the middle of the
        // menu (scrolling if it ever doesn't fit).
        val renderItem: @Composable (Int, DrawerItem) -> Unit = { index, item ->
            key(item.route) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (item.sectionStart) {
                        Box(
                            Modifier
                                .fillMaxWidth(0.8f)
                                .padding(vertical = 5.dp)
                                .height(1.dp)
                                .graphicsLayer { alpha = sidebarLabelAlpha }
                                .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.14f))
                        )
                    }
                    SidebarNavigationItem(
                        label = item.label,
                        iconRes = item.iconRes,
                        icon = item.icon,
                        appIcon = item.appIcon,
                        appIconGlyph = item.appIconGlyph,
                        isApp = item.appPackage != null,
                        nowPlaying = item.nowPlaying,
                        selected = selectedDrawerRoute == item.route,
                        focusEnabled = keepSidebarFocusDuringCollapse,
                        labelAlpha = sidebarLabelAlpha,
                        iconScale = sidebarIconScale,
                        onFocusChanged = {
                            if (it) {
                                onDrawerItemFocused(index)
                            }
                        },
                        onClick = { onDrawerItemClick(item.route) },
                        // Hold OK on an app for its menu (unpin, rename, icon).
                        onLongClick = com.nuvio.tv.launcher.SidebarPageMenuRequest.longClickFor(item), // apps and pages
                        // Recording dot.
                        badge = item.badge,
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .focusRequester(drawerItemFocusRequesters.getValue(item.route))
                            .then(com.nuvio.tv.ui.components.sidebarAppFade(item.appLeaving)) // A playing app fades
                            .then(com.nuvio.tv.launcher.sidebarCarried(item)) // Move (hold OK on it)
                            .mobileTap(onClick = { onDrawerItemClick(item.route) }) // A finger tap on a phone held sideways
                    )
                }
            }
        }
        if (com.nuvio.tv.launcher.rememberMenuLogoShown().value) Box(
            Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm),
            contentAlignment = Alignment.Center
        ) { com.nuvio.tv.launcher.MenuLogo(alpha = sidebarLabelAlpha) }
        // Shrinks a little to fit when the pages don't (Settings → Sidebar).
        val fitMenu = com.nuvio.tv.livetv.ui.LocalSideMenuFit.current
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val room = maxHeight - 8.dp
            ModernSidebarOpenScroll { // Fork: opens at the highlighted page, no glide down to it
            val pagesScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .listEdgeFade(pagesScroll)
                    .verticalScroll(pagesScroll)
                    // Room for the highlighted item, which grows a little.
                    .padding(vertical = 4.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shrinkToFit(fitMenu, room, 0.5f)
                        .heightIn(min = room),
                    verticalArrangement = sideMenuArrangement(drawerItems.count { it.pinnedBottom }),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    drawerItems.forEachIndexed { index, item -> if (!item.pinnedBottom) renderItem(index, item) }
                }
            }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            drawerItems.forEachIndexed { index, item -> if (item.pinnedBottom) renderItem(index, item) }
        }
    }
}

@Composable
private fun SidebarNavigationItem(
    label: String,
    iconRes: Int?,
    icon: ImageVector?,
    appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
    appIconGlyph: Boolean = false,
    isApp: Boolean = false,
    nowPlaying: Boolean = false,
    selected: Boolean,
    focusEnabled: Boolean,
    labelAlpha: Float,
    iconScale: Float,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
    trailingIcon: ImageVector? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(NuvioRadii.tokens.full)
    val palette = NuvioTheme.palette
    val accentColor = palette.secondary
    val backgroundColorTarget = skinNavFill(isFocused, when {
        isFocused && selected -> accentColor.copy(alpha = 0.28f)
        isFocused -> Color.White.copy(alpha = 0.12f)
        selected -> accentColor.copy(alpha = 0.15f)
        else -> Color.Transparent
    })
    val animatedBackgroundColor by animateColorAsState(
        targetValue = backgroundColorTarget,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast),
        label = "sidebarItemBackground"
    )
    val backgroundColor = if (selected && !isFocused) backgroundColorTarget else animatedBackgroundColor

    val contentColorTarget = skinNavContent(isFocused, when {
        selected -> accentColor
        isFocused -> colors.TextPrimary
        else -> colors.text.onOverlay
    })
    val animatedContentColor by animateColorAsState(
        targetValue = contentColorTarget,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast),
        label = "sidebarItemContent"
    )
    val contentColor = if (selected && !isFocused) contentColorTarget else animatedContentColor

    val iconBrush = if (selected && !(isFocused && NuvioTheme.skin.navFocus != null)) palette.accentBrush() else null
    val iconTintTarget = skinNavContent(isFocused, when {
        selected -> Color.White
        isFocused -> colors.TextPrimary
        else -> colors.text.onOverlay
    })
    val animatedIconTint by animateColorAsState(
        targetValue = iconTintTarget,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast),
        label = "sidebarItemIconTint"
    )
    val iconTint = if (selected && !isFocused) iconTintTarget else animatedIconTint
    val itemScale by animateFloatAsState(
        targetValue = if (isFocused) 1.1f else 1f,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
        label = "sidebarItemScale"
    )

    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
                transformOrigin = TransformOrigin.Center
            }
            .onFocusChanged {
                isFocused = it.hasFocus
                onFocusChanged(it.hasFocus)
            }
            .focusProperties { canFocus = focusEnabled },
        colors = CardDefaults.colors(
            containerColor = backgroundColor,
            focusedContainerColor = backgroundColor,
        ),
        border = CardDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(
                border = androidx.compose.foundation.BorderStroke(NuvioStrokes.tokens.thin, Color.Transparent),
                shape = shape
            )
        ),
        shape = CardDefaults.shape(shape = shape),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Row(
            modifier = Modifier
                .semantics {
                    contentDescription = label
                    role = Role.Tab
                    this.selected = selected
                }
                .fillMaxWidth()
                .padding(horizontal = NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs, vertical = 7.dp), // Slimmer items, so every page fits in the one menu
            verticalAlignment = Alignment.CenterVertically
        ) {
        Box(
            modifier = Modifier
                .size(SidebarLeadingVisualSize)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            contentAlignment = Alignment.Center
        ) {
            val iconModifier = if (iconBrush != null) {
                Modifier
                    .size(NuvioComponents.tokens.sidebar.iconSize)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            drawRect(brush = iconBrush, blendMode = BlendMode.SrcIn)
                        }
                    }
            } else {
                Modifier.size(NuvioComponents.tokens.sidebar.iconSize)
            }
            when {
                // An app shortcut (pinned, or playing music).
                isApp -> com.nuvio.tv.ui.components.SidebarAppIcon(
                    bitmap = appIcon,
                    glyph = appIconGlyph,
                    tint = iconTint,
                    modifier = Modifier.size(NuvioComponents.tokens.sidebar.iconSize)
                )
                icon != null -> Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = iconModifier
                )
                iconRes != null -> Icon(
                    painter = rememberRawSvgPainter(iconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = iconModifier
                )
            }
            // Something is recording: a small red dot on the icon, like a badge.
            if (badge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(9.dp)
                        .background(NuvioTheme.colors.Error, CircleShape)
                )
            }
            // This app is playing (the dot fades in and out).
            com.nuvio.tv.ui.components.SidebarPlayingDot(visible = !badge && nowPlaying, color = accentColor, modifier = Modifier.align(Alignment.TopEnd))
        }
        Spacer(modifier = Modifier.width(SidebarContentGap))

        // Every label the same size, small enough for all of them to fit (see
        // SidebarLabel).
        SidebarLabel(
            text = label,
            color = contentColor,
            key = label + if (trailingIcon != null) "|arrow" else "",
            sharesSize = !isApp, // App names don't shrink the menu
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = labelAlpha }
        )
        if (trailingIcon != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = trailingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer { alpha = labelAlpha }
            )
        }
        }
    }
}
