package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.components.NuvioSwitch
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.airbnb.lottie.LottieAnimationView
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.AppIconOption
import com.nuvio.tv.launcher.AppIconSplash
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.components.NuvioRowCard
import com.nuvio.tv.ui.components.skinFocusFill

/** Plays an icon colour's start-up animation once, in the picker's banner spot. */
@Composable
internal fun AppIconSplashPreview(option: AppIconOption, colouredLauncher: Boolean, modifier: Modifier = Modifier) {
    val background = colorResource(R.color.splash_background)
    AndroidView(
        modifier = modifier.background(background),
        factory = { context ->
            LottieAnimationView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                repeatCount = 0
            }
        },
        update = { view ->
            val key = option to colouredLauncher
            if (view.tag != key) {
                view.tag = key
                view.cancelAnimation()
                view.setAnimation(R.raw.splash)
                AppIconSplash.apply(view.context, view, option, colouredLauncher)
                view.progress = 0f
                view.playAnimation()
            }
        },
        onRelease = { it.cancelAnimation() }
    )
}

/** The switch at the top of the App icon picker: the word LAUNCHER white (off) or in the icon's colours (on). */
@Composable
internal fun LauncherColourToggle(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    NuvioRowCard(
        onClick = { onToggle(!enabled) },
        modifier = Modifier.fillMaxWidth().semantics {
            role = Role.Switch
            toggleableState = ToggleableState(enabled)
        },
        focusFill = skinFocusFill(NuvioTheme.colors.BackgroundCard) // theme-check: ok: Classic gains the ring only
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.appearance_app_icon_launcher_colour), color = NuvioTheme.colors.TextPrimary)
                Text(
                    stringResource(
                        if (enabled) R.string.appearance_app_icon_launcher_colour_on
                        else R.string.appearance_app_icon_launcher_colour_off
                    ),
                    color = NuvioTheme.colors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            NuvioSwitch(enabled)
        }
    }
}
