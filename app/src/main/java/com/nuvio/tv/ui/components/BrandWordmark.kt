package com.nuvio.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.launcher.AppIconSplash

/** [LauncherLogo] in the colours picked under App Icon & Banner. */
@Composable
fun BrandWordmark(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val option = remember(context) { AppIconSplash.selectedOption(context) }
    LauncherLogo(modifier = modifier, option = option)
}
