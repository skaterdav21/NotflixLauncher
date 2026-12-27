package com.nuvio.tv.ui.components

import com.nuvio.tv.mobile.mobileDialogMargin
import com.nuvio.tv.mobile.mobileDialogScroll
import com.nuvio.tv.ui.theme.AppColors
import com.nuvio.tv.mobile.KeepStatusBar
import com.nuvio.tv.mobile.mobileSemanticTapFork
import com.nuvio.tv.mobile.rememberStatusBarShown
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.ambient.AmbientDialogEffect
import com.nuvio.tv.ui.util.spokenHeading

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NuvioDialog(
    onDismiss: () -> Unit,
    title: String,
    subtitle: String? = null,
    width: Dp = 520.dp,
    titleTextAlign: TextAlign = TextAlign.Start,
    suppressFirstKeyUp: Boolean = true,
    usePlatformDefaultWidth: Boolean = true,
    containerBrush: Brush? = null,
    containerBorderColor: Color? = null,
    containerBorderWidth: Dp = NuvioTheme.spacing.hairline,
    containerCornerRadius: Dp = NuvioTheme.skin.parts.dialogCorner,
    contentPadding: Dp = NuvioTheme.skin.parts.panelRoom,
    contentSpacing: Dp = NuvioTheme.spacing.lg,
    backgroundContent: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) = AppColors {
    var isReady by remember { mutableStateOf(!suppressFirstKeyUp) }
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp.dp - NuvioTheme.spacing.xxxl).coerceAtLeast(320.dp)
    val containerShape = RoundedCornerShape(containerCornerRadius)
    val barShown = rememberStatusBarShown()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = usePlatformDefaultWidth)
    ) {
        KeepStatusBar(barShown)
        AmbientDialogEffect(onDismiss)
        Box(
            modifier = Modifier
                .mobileSemanticTapFork()
                .mobileDialogMargin()
                // Unspecified: as wide as the content (a menu's longest row), within reason.
                .then(
                    if (width != Dp.Unspecified) Modifier.width(width)
                    else Modifier.widthIn(min = 280.dp, max = 460.dp).width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                )
                .heightIn(max = maxDialogHeight)
                .then(
                    if (containerBrush == null && containerBorderColor == null) {
                        Modifier.skinPanel(containerShape, fill = NuvioTheme.colors.BackgroundElevated, borderWidth = containerBorderWidth)
                    } else {
                        Modifier
                            .clip(containerShape)
                            .background(containerBrush ?: SolidColor(NuvioTheme.colors.BackgroundElevated), containerShape)
                            .border(containerBorderWidth, containerBorderColor ?: NuvioTheme.colors.Border, containerShape)
                    }
                )
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (isSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                        if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                            isReady = true
                        }
                        if (!isReady) {
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
        ) {
            backgroundContent()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .mobileDialogScroll()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(contentSpacing)
            ) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            textDirection = title.contentTextDirection()
                        ),
                        color = NuvioTheme.colors.TextPrimary,
                        modifier = Modifier.spokenHeading().fillMaxWidth(),
                        textAlign = titleTextAlign,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }

                content()
            }
        }
    }
}

private fun isSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}
