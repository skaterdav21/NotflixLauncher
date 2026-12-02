package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_night_mode_label
import nuvio.composeapp.generated.resources.extras_night_mode_subtitle
import nuvio.composeapp.generated.resources.extras_sleep_timer_end_episode
import nuvio.composeapp.generated.resources.extras_sleep_timer_label
import nuvio.composeapp.generated.resources.extras_sleep_timer_minutes
import nuvio.composeapp.generated.resources.extras_sleep_timer_off
import nuvio.composeapp.generated.resources.extras_sleep_timer_remaining
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NightModeAndSleepSection(
    nightModeEnabled: Boolean,
    onToggleNightMode: () -> Unit,
    sleepTimerMinutes: Int?,
    sleepTimerEndOfEpisode: Boolean,
    sleepTimerRemainingSec: Int?,
    isSeries: Boolean,
    onSetSleepTimer: (minutes: Int?, endOfEpisode: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(Res.string.extras_night_mode_label),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.extras_night_mode_subtitle),
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = nightModeEnabled,
                onCheckedChange = { onToggleNightMode() },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val timerStatus = when {
                sleepTimerEndOfEpisode -> stringResource(Res.string.extras_sleep_timer_end_episode)
                sleepTimerRemainingSec != null -> stringResource(
                    Res.string.extras_sleep_timer_remaining,
                    ((sleepTimerRemainingSec + 59) / 60).coerceAtLeast(1),
                )
                else -> stringResource(Res.string.extras_sleep_timer_off)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = stringResource(Res.string.extras_sleep_timer_label),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = timerStatus,
                    color = if (sleepTimerMinutes != null || sleepTimerEndOfEpisode) com.notflix.mobile.appearance.NotflixColors.Accent else Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SleepPill(
                    label = stringResource(Res.string.extras_sleep_timer_off),
                    selected = sleepTimerMinutes == null && !sleepTimerEndOfEpisode,
                    onClick = { onSetSleepTimer(null, false) },
                )
                listOf(15, 30, 45, 60).forEach { mins ->
                    SleepPill(
                        label = stringResource(Res.string.extras_sleep_timer_minutes, mins),
                        selected = sleepTimerMinutes == mins && !sleepTimerEndOfEpisode,
                        onClick = { onSetSleepTimer(mins, false) },
                    )
                }
                if (isSeries) {
                    SleepPill(
                        label = stringResource(Res.string.extras_sleep_timer_end_episode),
                        selected = sleepTimerEndOfEpisode,
                        onClick = { onSetSleepTimer(null, true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SleepPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) com.notflix.mobile.appearance.NotflixColors.Accent else Color.White.copy(alpha = 0.12f))
            .border(
                1.dp,
                if (selected) com.notflix.mobile.appearance.NotflixColors.Accent else Color.White.copy(alpha = 0.22f),
                RoundedCornerShape(14.dp),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
