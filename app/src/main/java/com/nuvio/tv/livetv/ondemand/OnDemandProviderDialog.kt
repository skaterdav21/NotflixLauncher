package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.Composable

/** For titles none of your addons know: the provider's own details, and Play. */
@Composable
internal fun ProviderDetailDialog(
    item: VodItem,
    viewModel: OnDemandViewModel,
    onDismiss: () -> Unit,
    /** [adult]: an adult title, played without saving its place (never in Continue watching). */
    onPlay: (url: String, title: String, poster: String?, season: Int?, episode: Int?, episodeName: String?, adult: Boolean) -> Unit,
    /** "Fix Match": pick the right title when it found the wrong one (or none). */
    onFixMatch: (() -> Unit)? = null,
    /** Opened from a Home card: "Remove from Home" / "Remove from Continue Watching" ([removeLabel]). */
    onRemoveFromHome: (() -> Unit)? = null,
    removeLabel: String = ""
) {
    MuiProviderTitle(item, viewModel, onDismiss, onPlay, onFixMatch, onRemoveFromHome, removeLabel)
}
