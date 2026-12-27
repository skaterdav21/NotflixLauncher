package com.nuvio.tv.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.AppOrder
import com.nuvio.tv.core.profile.ActiveProfile
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow

/**
 * Settings › Sidebar on a phone: whether this profile's menu and opening page are the launcher's ([PhoneOwnMenu]).
 * Switched off, the phone's own menu starts as what it shows now.
 */
@Composable
internal fun SameMenuRow(s: LiveTvSettings, sports: Boolean, discover: DiscoverLocation, pinned: List<String>) {
    val own by PhoneOwnMenu.state.collectAsStateWithLifecycle()
    val profile = ActiveProfile.id
    val same = profile !in own
    SettingsToggleRow(
        title = stringResource(R.string.phone_same_menu),
        subtitle = when {
            same -> stringResource(R.string.phone_same_menu_on)
            rememberIsMobileView() -> stringResource(R.string.phone_same_menu_off) + " " + stringResource(R.string.phone_own_menu_bar)
            else -> stringResource(R.string.phone_same_menu_off) // Held sideways it has the sidebar, no bar at the bottom
        },
        checked = same,
        onToggle = {
            if (same) PhoneOwnMenu.start(
                profile, OwnMenu(sports = sports, discover = discover.name, pinned = AppOrder.encode(pinned)).from(s),
            ) else PhoneOwnMenu.drop(profile)
        },
    )
}
