package com.notflix.mobile.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_tv_address_label
import nuvio.composeapp.generated.resources.extras_tv_back
import nuvio.composeapp.generated.resources.extras_tv_code_label
import nuvio.composeapp.generated.resources.extras_tv_connect
import nuvio.composeapp.generated.resources.extras_tv_connected
import nuvio.composeapp.generated.resources.extras_tv_disconnect
import nuvio.composeapp.generated.resources.extras_tv_failed
import nuvio.composeapp.generated.resources.extras_tv_home
import nuvio.composeapp.generated.resources.extras_tv_pair_hint
import nuvio.composeapp.generated.resources.extras_tv_remote_title
import nuvio.composeapp.generated.resources.extras_tv_search_placeholder
import nuvio.composeapp.generated.resources.extras_tv_send
import nuvio.composeapp.generated.resources.extras_tv_sent
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NotflixTvRemoteScreen(
    pendingCastItem: Triple<String, String, String>? = null,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { NotflixTvCompanionClient.ensureLoaded() }
    val paired by NotflixTvCompanionClient.paired.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var hostInput by remember(paired) { mutableStateOf(paired?.hostPort.orEmpty()) }
    var codeInput by remember(paired) { mutableStateOf(paired?.code.orEmpty()) }
    var searchInput by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }

    val connectedLabel = stringResource(Res.string.extras_tv_connected)
    val sentLabel = stringResource(Res.string.extras_tv_sent)
    val failedLabel = stringResource(Res.string.extras_tv_failed)

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = NotflixColors.Text,
        unfocusedTextColor = NotflixColors.Text,
        focusedBorderColor = NotflixColors.Accent,
        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
        focusedLabelColor = NotflixColors.Text,
        unfocusedLabelColor = NotflixColors.Secondary,
        cursorColor = NotflixColors.Accent,
    )

    NotflixFullScreen(title = stringResource(Res.string.extras_tv_remote_title), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (paired == null) {
                Text(
                    stringResource(Res.string.extras_tv_pair_hint),
                    color = NotflixColors.Secondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { input ->
                        val parsed = NotflixTvCompanionClient.parsePairingDeepLink(input)
                        if (parsed != null) {
                            hostInput = parsed.hostPort
                            codeInput = parsed.code
                        } else {
                            hostInput = input
                        }
                    },
                    label = { Text(stringResource(Res.string.extras_tv_address_label)) },
                    enabled = !connecting,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { input ->
                        val parsed = NotflixTvCompanionClient.parsePairingDeepLink(input)
                        if (parsed != null) {
                            hostInput = parsed.hostPort
                            codeInput = parsed.code
                        } else {
                            codeInput = input.uppercase()
                        }
                    },
                    label = { Text(stringResource(Res.string.extras_tv_code_label)) },
                    enabled = !connecting,
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                RemoteActionButton(
                    label = stringResource(Res.string.extras_tv_connect),
                    accent = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (connecting) return@RemoteActionButton
                    val cleanHost = hostInput.trim()
                    val cleanCode = codeInput.trim().uppercase()
                    if (cleanHost.isBlank() || cleanCode.isBlank()) {
                        statusError = true
                        statusText = failedLabel
                        return@RemoteActionButton
                    }
                    val candidate = PairedTvEndpoint(cleanHost, cleanCode)
                    connecting = true
                    statusError = false
                    statusText = null
                    scope.launch {
                        try {
                            val ok = NotflixTvCompanionClient.ping(candidate)
                            if (ok) {
                                val ep = NotflixTvCompanionClient.savePairing(cleanHost, cleanCode)
                                statusError = false
                                statusText = connectedLabel
                                if (ep != null && pendingCastItem != null) {
                                    val castOk = NotflixTvCompanionClient.cast(
                                        itemId = pendingCastItem.first,
                                        itemType = pendingCastItem.second,
                                        title = pendingCastItem.third,
                                        autoPlay = false,
                                        endpoint = ep,
                                    )
                                    statusError = !castOk
                                    statusText = if (castOk) sentLabel else failedLabel
                                }
                            } else {
                                statusError = true
                                statusText = failedLabel
                            }
                        } finally {
                            connecting = false
                        }
                    }
                }
            } else {
                Text(
                    text = "$connectedLabel · ${paired!!.hostPort}",
                    color = Color(0xFF4ADE80),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchInput,
                        onValueChange = { searchInput = it },
                        placeholder = { Text(stringResource(Res.string.extras_tv_search_placeholder), color = NotflixColors.Secondary) },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.weight(1f),
                    )
                    RemoteActionButton(label = stringResource(Res.string.extras_tv_send), accent = true) {
                        val q = searchInput.trim()
                        if (q.isNotEmpty()) {
                            scope.launch {
                                val ok = NotflixTvCompanionClient.sendSearch(q)
                                statusText = if (ok) sentLabel else failedLabel
                                if (ok) searchInput = ""
                            }
                        }
                    }
                }

                // D-pad & Playback Remote
                val sendKey: (String) -> Unit = { action ->
                    scope.launch {
                        val ok = NotflixTvCompanionClient.sendRemoteKey(action)
                        statusText = if (ok) sentLabel else failedLabel
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Spacer(Modifier.weight(1f))
                        RemoteActionButton("▲", modifier = Modifier.weight(1f)) { sendKey("up") }
                        Spacer(Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RemoteActionButton("◀", modifier = Modifier.weight(1f)) { sendKey("left") }
                        RemoteActionButton("OK", accent = true, modifier = Modifier.weight(1f)) { sendKey("ok") }
                        RemoteActionButton("▶", modifier = Modifier.weight(1f)) { sendKey("right") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RemoteActionButton(stringResource(Res.string.extras_tv_back), modifier = Modifier.weight(1f)) { sendKey("back") }
                        RemoteActionButton("▼", modifier = Modifier.weight(1f)) { sendKey("down") }
                        RemoteActionButton(stringResource(Res.string.extras_tv_home), modifier = Modifier.weight(1f)) { sendKey("home") }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RemoteActionButton("-10s", modifier = Modifier.weight(1f)) { sendKey("seek_back") }
                        RemoteActionButton("⏯", accent = true, modifier = Modifier.weight(1f)) { sendKey("play_pause") }
                        RemoteActionButton("+10s", modifier = Modifier.weight(1f)) { sendKey("seek_fwd") }
                    }
                }

                Spacer(Modifier.height(8.dp))
                RemoteActionButton(
                    label = stringResource(Res.string.extras_tv_disconnect),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    NotflixTvCompanionClient.clearPairing()
                    statusText = null
                }
            }
            statusText?.let { msg ->
                Text(msg, color = if (statusError) Color(0xFFFF6B6B) else NotflixColors.Secondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun RemoteActionButton(
    label: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (accent) NotflixColors.Accent else NotflixColors.Card)
            .border(1.dp, Color.White.copy(alpha = if (accent) 0f else 0.14f), RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = NotflixColors.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
