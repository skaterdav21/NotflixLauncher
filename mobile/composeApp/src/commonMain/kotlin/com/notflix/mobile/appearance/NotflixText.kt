package com.notflix.mobile.appearance

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** A NuvioMobile text on a screen that Notflix words its own way: [notflix] with the Notflix appearance, [nuvio] otherwise. */
@Composable
fun notflixText(nuvio: StringResource, notflix: StringResource): String =
    stringResource(if (isNotflixAppearance) notflix else nuvio)
