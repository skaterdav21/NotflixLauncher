package com.notflix.mobile.player

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * A full-screen dialog also covers the camera cutout, so the screen behind does not show beside the
 * video in landscape (seen with the full-screen trailer).
 */
@Composable
internal fun NotflixCoverCutout(underlyingView: View, content: @Composable () -> Unit) {
    DisposableEffect(underlyingView) {
        // A video SurfaceView can punch through the dialog. Cover the activity underneath
        // independently so that the video surface and its controls stay above the black layer.
        val backdrop = ColorDrawable(android.graphics.Color.BLACK)
        backdrop.setBounds(0, 0, underlyingView.width, underlyingView.height)
        val onLayout = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            backdrop.setBounds(0, 0, view.width, view.height)
            view.invalidate()
        }
        underlyingView.overlay.add(backdrop)
        underlyingView.addOnLayoutChangeListener(onLayout)
        onDispose {
            underlyingView.removeOnLayoutChangeListener(onLayout)
            underlyingView.overlay.remove(backdrop)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) { content() }
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(window) {
        // The window itself draws behind the video and the system insets in landscape.
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
        val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode
        } else {
            null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attributes = window.attributes
            attributes.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            window.attributes = attributes
        }
        onDispose {
            window.setBackgroundDrawableResource(android.R.color.transparent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && previousCutoutMode != null) {
                window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = previousCutoutMode }
            }
        }
    }
}
