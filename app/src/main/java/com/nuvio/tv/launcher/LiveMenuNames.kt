package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/** Live TV's own pages, and Radio, as the side menu names them. */
internal data class LiveMenuNames(val liveTv: String, val recordings: String, val sports: String, val onDemand: String, val radio: String)

@Composable
internal fun liveMenuNames() = LiveMenuNames(
    liveTv = stringResource(R.string.iptv_settings_live_tv),
    recordings = stringResource(R.string.iptv_recordings_recordings),
    sports = stringResource(R.string.iptv_settings_sports),
    onDemand = stringResource(R.string.iptv_settings_on_demand),
    radio = stringResource(R.string.radio_nav_label)
)
