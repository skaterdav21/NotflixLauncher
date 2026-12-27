package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.util.tryRequestFocus

/** HDMI/CEC-style inputs only; tuner and app-provided inputs can't be switched to this way. */
internal fun loadPassthroughInputs(context: Context): List<TvInputInfo> = runCatching {
    val manager = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
    manager?.tvInputList.orEmpty().filter { it.isPassthroughInput }
}.getOrDefault(emptyList())

private fun openInput(context: Context, input: TvInputInfo) {
    runCatching {
        val uri = TvContract.buildChannelUriForPassthroughInput(input.id)
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Toast.makeText(context, R.string.profile_tv_inputs_unavailable, Toast.LENGTH_SHORT).show() }
}

/**
 * What the TV Inputs button in the top bar and its tile in Quick Settings do: go to the only one of [inputs], or ask
 * which. [onOpened] runs once an input was chosen.
 */
@Composable
internal fun rememberTvInputsOpener(inputs: List<TvInputInfo>, onOpened: () -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    if (choosing) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { first.tryRequestFocus() }
        NuvioMenuDialog(
            title = stringResource(R.string.profile_tv_inputs_label),
            onDismiss = { choosing = false },
            suppressFirstKeyUp = false
        ) {
            inputs.forEachIndexed { index, input ->
                NuvioMenuRow(
                    label = input.loadLabel(context)?.toString().orEmpty().ifBlank { input.id },
                    onClick = { choosing = false; openInput(context, input); onOpened() },
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
    return { inputs.singleOrNull()?.let { openInput(context, it); onOpened() } ?: run { choosing = true } }
}
