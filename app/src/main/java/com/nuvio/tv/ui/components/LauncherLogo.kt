package com.nuvio.tv.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.AppIconOption
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream

/** Width of the logo as a share of the start-up animation's width (for a box cropped like the animation). */
const val LAUNCHER_LOGO_WIDTH_FRACTION = 1096f / 1536f

/**
 * Notflix Launcher: the launcher's own logo is the Notflix wordmark everywhere, sized by its height or width.
 * [option] and [colouredLauncher] pick the launcher logo's colours upstream; the wordmark keeps its red.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun LauncherLogo(
    modifier: Modifier = Modifier,
    option: AppIconOption = AppIconOption.ORIGINAL,
    colouredLauncher: Boolean? = null
) {
    Image(
        painter = painterResource(R.drawable.notflix_wordmark),
        contentDescription = "Notflix",
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

/** [LauncherLogo] (the Notflix wordmark) as a PNG, for the pages a phone opens. Null if it can't be drawn; call off the main thread. */
fun launcherLogoPng(context: Context, widthPx: Int): ByteArray? = runCatching {
    val logo = ContextCompat.getDrawable(context.applicationContext, R.drawable.notflix_wordmark) ?: return null
    val ratio = logo.intrinsicHeight.toFloat() / logo.intrinsicWidth.coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(widthPx, (widthPx * ratio).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    logo.setBounds(0, 0, bitmap.width, bitmap.height)
    logo.draw(Canvas(bitmap))
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}.getOrNull()
