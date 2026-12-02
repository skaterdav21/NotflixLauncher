package com.notflix.mobile.age

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.isNotflixAppearance
import com.notflix.mobile.filter.NotflixTitleFilter
import com.notflix.mobile.hidden.rememberHiddenTitles
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.ui.DialogOption
import com.notflix.mobile.shell.NotflixFullScreen
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nuvio.app.features.profiles.PinEntryDialog
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsNavigationRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_age_blocked
import nuvio.composeapp.generated.resources.notflix_detail_back
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_12
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_16
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_18
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_7
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_label
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_none
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_subtitle
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_title
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_tp
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_warning
import nuvio.composeapp.generated.resources.notflix_tv_profile_age_limit_x
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val AgeLevel.labelRes: StringResource
    get() = when (this) {
        AgeLevel.TP -> Res.string.notflix_tv_profile_age_limit_tp
        AgeLevel.A7 -> Res.string.notflix_tv_profile_age_limit_7
        AgeLevel.A12 -> Res.string.notflix_tv_profile_age_limit_12
        AgeLevel.A16 -> Res.string.notflix_tv_profile_age_limit_16
        AgeLevel.A18 -> Res.string.notflix_tv_profile_age_limit_18
        AgeLevel.X -> Res.string.notflix_tv_profile_age_limit_x
    }

/**
 * What the active profile may see: hidden titles and the age limit, re-read on every change. Open
 * (lets everything through) with the Nuvio appearance, so NuvioMobile's screens stay as they are.
 */
@Composable
fun rememberTitleFilter(): NotflixTitleFilter {
    val notflix = isNotflixAppearance
    val hidden = rememberHiddenTitles()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val limitRevision by NotflixAgeLimit.revision.collectAsStateWithLifecycle()
    val ratings by NotflixAgeRatings.ratings.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val limit = remember(notflix, profileId, limitRevision) { if (notflix) NotflixAgeLimit.limit(profileId) else null }
    return remember(hidden, limit, ratings) { NotflixTitleFilter(hidden, AgeGateSnapshot(limit, ratings)) }
}

/** The primary profile (index 1) is the one whose PIN protects the limits. */
@Composable
private fun primaryProfile() = ProfileRepository.state.collectAsStateWithLifecycle().value.profiles.firstOrNull { it.profileIndex == 1 }

/** Settings row «Age limit» that opens the picker. */
@Composable
internal fun NotflixAgeLimitRow(isTablet: Boolean, onClick: () -> Unit) {
    val revision by NotflixAgeLimit.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val current = remember(revision, profileId) { NotflixAgeLimit.limit(profileId) }
    SettingsNavigationRow(
        title = stringResource(Res.string.notflix_tv_profile_age_limit_label),
        description = stringResource(current?.labelRes ?: Res.string.notflix_tv_profile_age_limit_none),
        isTablet = isTablet,
        onClick = onClick,
    )
}

/**
 * Picker of the limit. Changing it asks for the PIN of the primary profile when that profile has
 * one (the TV's rule); without a PIN the limit could be removed by anyone, and it says so.
 */
@Composable
internal fun NotflixAgeLimitDialog(onDismiss: () -> Unit) {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    val revision by NotflixAgeLimit.revision.collectAsStateWithLifecycle()
    val current = remember(revision, profileId) { NotflixAgeLimit.limit(profileId) }
    val primary = primaryProfile()
    val primaryHasPin = primary?.pinEnabled == true
    val authorize = rememberPrimaryPinAuthorization()

    NotflixFullScreen(title = stringResource(Res.string.notflix_tv_profile_age_limit_title), onBack = onDismiss) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(Res.string.notflix_tv_profile_age_limit_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NotflixAgeLevelOptions(current) { level ->
                if (level != current) {
                    authorize(requiresPrimaryPin(primaryHasPin, changingAgeLimit = true, leavingLimitedProfile = false)) {
                        NotflixAgeLimit.set(level, profileId)
                    }
                }
            }
            if (!primaryHasPin) {
                Text(
                    stringResource(Res.string.notflix_tv_profile_age_limit_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun NotflixAgeLevelOptions(current: AgeLevel?, onSelected: (AgeLevel?) -> Unit) {
    (listOf<AgeLevel?>(null) + AgeLevel.entries).forEach { level ->
        DialogOption(
            text = stringResource(level?.labelRes ?: Res.string.notflix_tv_profile_age_limit_none),
            selected = level == current,
            onClick = { onSelected(level) },
        )
    }
}

/** Runs [action] right away, or after the primary profile's PIN when [needsPin] (the TV's rule). */
@Composable
private fun rememberPrimaryPinGuard(needsPin: Boolean, action: () -> Unit): () -> Unit {
    val authorize = rememberPrimaryPinAuthorization()
    return { authorize(needsPin, action) }
}

@Composable
internal fun rememberPrimaryPinAuthorization(): (Boolean, () -> Unit) -> Unit {
    val primary = primaryProfile()
    val origin by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = origin.activeProfile?.profileIndex
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    var pending by remember(account, profileId, primary?.pinEnabled) { mutableStateOf<(() -> Unit)?>(null) }
    val action = pending
    if (action != null && primary != null) {
        PinEntryDialog(
            profileName = primary.name,
            onVerify = { ProfileRepository.verifyPin(primary.profileIndex, it) },
            onDismiss = { pending = null },
            onVerified = {
                pending = null
                if (AuthRepository.state.value == account &&
                    ProfileRepository.state.value.activeProfile?.profileIndex == profileId
                ) action()
            },
        )
    }
    return { needsPin, next ->
        if (needsPin && primary?.pinEnabled == true) pending = next else next()
    }
}

@Composable
private fun activeProfileIsLimited(): Boolean {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val revision by NotflixAgeLimit.revision.collectAsStateWithLifecycle()
    val profileId = profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId
    return remember(revision, profileId) { NotflixAgeLimit.limit(profileId) != null }
}

/** Guard the selection and management actions that could bypass the active profile's limit. */
@Composable
internal fun rememberGuardedProfileActions(): (Boolean, () -> Unit) -> Unit {
    val isLimited = activeProfileIsLimited()
    val hasPin = primaryProfile()?.pinEnabled == true
    val authorize = rememberPrimaryPinAuthorization()
    return { primaryAlreadyVerified, action ->
        authorize(requiresPrimaryPin(hasPin, changingAgeLimit = false, leavingLimitedProfile = isLimited) &&
            !primaryAlreadyVerified, action)
    }
}

/**
 * The age limit only applies with the Notflix appearance, so leaving it for Nuvio while the profile
 * has a limit is treated as changing the limit: it asks for the primary profile's PIN.
 */
@Composable
fun rememberGuardedAppearanceChange(onChange: () -> Unit): () -> Unit {
    val limited = activeProfileIsLimited()
    val hasPin = primaryProfile()?.pinEnabled == true
    return rememberPrimaryPinGuard(requiresPrimaryPin(hasPin, changingAgeLimit = limited, leavingLimitedProfile = false), onChange)
}

/** Shown instead of the detail of a title above the profile's age limit. */
@Composable
fun NotflixAgeBlocked(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.notflix_age_blocked),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onBack) { Text(stringResource(Res.string.notflix_detail_back)) }
    }
}
