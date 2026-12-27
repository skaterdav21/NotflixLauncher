package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.LauncherSetupCommands
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * A TV-route step the remote couldn't do: how to connect a computer to this TV with ADB, then the one [command] that
 * does the step (built with [LauncherSetupCommands.adb]).
 */
@Composable
internal fun SetupComputerStepsDialog(command: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // The reference's "Connect ADB to this TV" section, with this TV's address filled in.
    val connect = remember {
        LauncherSetupCommands.sections(component = "", tvIp = DeviceIpAddress.get(context)).first()
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.setup_computer_title),
        width = 640.dp,
        usePlatformDefaultWidth = false
    ) {
        Text(stringResource(R.string.setup_computer_intro), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary)
        Text(stringResource(R.string.setup_adb_connect_intro), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
        // The reference page itself is English; this dialog shows the same two steps in the app's language.
        connect.commands.forEachIndexed { i, c ->
            Column {
                Text(stringResource(if (i == 0) R.string.setup_adb_wireless else R.string.setup_adb_network), style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextSecondary)
                CommandBox(c.command)
            }
        }
        CommandBox(command)
    }
}

@Composable
private fun CommandBox(command: String) {
    Text(
        command,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = NuvioTheme.colors.TextPrimary,
        modifier = Modifier
            .fillMaxWidth()
            .background(NuvioTheme.colors.SurfaceVariant, RoundedCornerShape(NuvioTheme.radii.md))
            .padding(NuvioTheme.spacing.md)
    )
}
