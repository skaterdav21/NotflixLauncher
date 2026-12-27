package com.nuvio.tv.cameras

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.openLinkLabel
import com.nuvio.tv.ui.components.openLink
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuHeading
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AddCamera { FIND, HOME_ASSISTANT, PHONE, LINK }

/** Quick settings → Cameras: the saved cameras (OK watches one, holding OK brings up its menu) and the ways to add one. */
@Composable
internal fun CamerasPanel(firstFocus: FocusRequester, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cameras by Cameras.saved.collectAsState()
    var adding by remember { mutableStateOf<AddCamera?>(null) }
    var menuFor by remember { mutableStateOf<Camera?>(null) }
    var renaming by remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(Unit) { Cameras.load(context) }
    fun watch(camera: Camera, fullScreen: Boolean) {
        CameraView.open(camera, fullScreen)
        onDismiss()
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(NuvioTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        Text(stringResource(R.string.cameras_title), style = MaterialTheme.typography.headlineSmall, color = NuvioTheme.colors.TextPrimary)
        Note(if (cameras.isEmpty()) R.string.cameras_empty else com.nuvio.tv.mobile.touchHint(R.string.cameras_hold_hint, R.string.iptv_calendar_hold_more_touch))
        cameras.forEachIndexed { index, camera ->
            NuvioMenuRow(
                camera.name,
                onClick = { watch(camera, fullScreen = true) },
                onLongClick = { menuFor = camera },
                modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier),
                focusedScale = PANEL_ROW_SCALE
            )
        }
        NuvioMenuHeading(stringResource(R.string.cameras_add))
        AddRow(R.string.cameras_find, R.string.cameras_find_sub, if (cameras.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier) { adding = AddCamera.FIND }
        AddRow(R.string.cameras_home_assistant, R.string.cameras_home_assistant_sub) { adding = AddCamera.HOME_ASSISTANT }
        if (com.nuvio.tv.mobile.keyHintsShown) AddRow(R.string.cameras_phone, R.string.cameras_phone_sub) { adding = AddCamera.PHONE }
        AddRow(R.string.cameras_link, R.string.cameras_link_sub) { adding = AddCamera.LINK }
    }

    val done = { adding = null }
    when (adding) {
        AddCamera.FIND -> FindCamerasDialog(done)
        AddCamera.HOME_ASSISTANT -> HomeAssistantDialog(done)
        AddCamera.PHONE -> PhoneDialog(done)
        AddCamera.LINK -> LinkDialog(done)
        null -> Unit
    }
    menuFor?.let { camera ->
        val close = { menuFor = null }
        NuvioMenuDialog(title = camera.name, onDismiss = close) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
            NuvioMenuRow(stringResource(R.string.camera_watch), onClick = { close(); watch(camera, fullScreen = true) }, modifier = Modifier.focusRequester(first))
            NuvioMenuRow(stringResource(R.string.camera_picture_in_picture), onClick = { close(); watch(camera, fullScreen = false) })
            NuvioMenuRow(stringResource(R.string.camera_rename), onClick = { close(); renaming = camera })
            NuvioMenuRow(stringResource(R.string.camera_remove), onClick = { close(); Cameras.remove(context, camera) })
        }
    }
    renaming?.let { camera ->
        FormDialog(R.string.camera_rename, onDismiss = { renaming = null }) { first ->
            var name by remember { mutableStateOf(camera.name) }
            val save = {
                if (name.isNotBlank()) Cameras.rename(context, camera, name.trim())
                renaming = null
            }
            LiveTextField(name, { name = it }, stringResource(R.string.camera_name), first, onDone = save)
            NuvioMenuRow(stringResource(R.string.action_save), onClick = save)
        }
    }
}

@Composable
private fun AddRow(label: Int, description: Int, modifier: Modifier = Modifier, onClick: () -> Unit) =
    NuvioMenuRow(stringResource(label), onClick = onClick, description = stringResource(description), modifier = modifier.fillMaxWidth(), focusedScale = PANEL_ROW_SCALE)

/** As much as the panel's own tiles grow: its sides cut off anything more. */
private const val PANEL_ROW_SCALE = 1.03f

@Composable
private fun Note(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)

/** A dialog with fields or rows; its content puts the FocusRequester it's given on what has the highlight first. */
@Composable
private fun FormDialog(title: Int, onDismiss: () -> Unit, subtitle: Int? = null, content: @Composable ColumnScope.(FocusRequester) -> Unit) {
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(title),
        subtitle = subtitle?.let { stringResource(it) },
        contentSpacing = NuvioTheme.spacing.md
    ) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
        content(first)
    }
}

@Composable
private fun LinkDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val add = {
        val camera = cameraFrom(name, link)
        if (camera == null) wrong = true else {
            Cameras.add(context, listOf(camera))
            onDone()
        }
    }
    FormDialog(R.string.cameras_link, onDone, R.string.cameras_link_sub) { first ->
        LiveTextField(link, { link = it; wrong = false }, stringResource(R.string.camera_link), first)
        LiveTextField(name, { name = it }, stringResource(R.string.camera_name), onDone = add)
        if (wrong) Note(R.string.camera_link_wrong)
        NuvioMenuRow(stringResource(R.string.camera_add), onClick = add)
    }
}

@Composable
private fun PhoneDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    // The page is up only while this shows.
    val page by produceState<Pair<String?, Int?>>(null to null) {
        val ip = DeviceIpAddress.get(context)
        if (ip == null) { value = null to R.string.error_network_required; return@produceState }
        val server = withContext(Dispatchers.IO) { CameraPhoneServer.start(context) }
        if (server == null) { value = null to R.string.error_server_ports_unavailable; return@produceState }
        try {
            value = server.address(ip) to null
            awaitCancellation()
        } finally {
            server.stop()
        }
    }
    val link = page.first
    val code by produceState<Bitmap?>(null, link) { value = link?.let { withContext(Dispatchers.Default) { QrCodeGenerator.generate(it, 512) } } }
    FormDialog(R.string.camera_phone_title, onDone, R.string.camera_phone_sub) { first ->
        code?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(220.dp).align(Alignment.CenterHorizontally)) }
        if (link != null) NuvioMenuRow(openLinkLabel(link), onClick = { context.openLink(link) })
        page.second?.let { Note(it) }
        NuvioMenuRow(stringResource(R.string.cameras_done), onClick = onDone, modifier = Modifier.focusRequester(first))
    }
}

/** A camera in a list to pick from: OK adds it, or takes it off again. */
@Composable
private fun PickRow(camera: Camera, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val saved by Cameras.saved.collectAsState()
    val added = saved.any { it.link == camera.link }
    NuvioMenuRow(
        camera.name,
        onClick = { if (added) Cameras.remove(context, camera) else Cameras.add(context, listOf(camera)) },
        value = if (added) stringResource(R.string.camera_added) else null,
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun HomeAssistantDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var login by remember { mutableStateOf(Cameras.homeAssistant(context)) }
    var editing by remember { mutableStateOf(login == null) }
    var found by remember { mutableStateOf<List<Camera>?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(login, editing) {
        val with = login
        if (with == null || editing) return@LaunchedEffect
        found = null
        problem = checkHomeAssistant(context, with)
        if (problem == null) found = runCatching { HomeAssistantCameras.list(with) }.getOrNull().orEmpty()
    }
    if (editing) {
        FormDialog(R.string.home_assistant_title, onDone, R.string.home_assistant_sub) { first ->
            var address by remember { mutableStateOf(login?.address.orEmpty()) }
            var token by remember { mutableStateOf("") }
            val connect = {
                val whole = HomeAssistantCameras.address(address)
                if (whole == null) problem = R.string.home_assistant_no_answer
                else if (!checking && token.isNotBlank()) scope.launch {
                    checking = true
                    problem = null
                    val with = HomeAssistantLogin(whole, token.trim())
                    problem = checkHomeAssistant(context, with)
                    checking = false
                    if (problem == null) { login = with; editing = false }
                }
                Unit
            }
            LiveTextField(address, { address = it }, stringResource(R.string.home_assistant_address), first)
            LiveTextField(token, { token = it }, stringResource(R.string.home_assistant_token), password = true, onDone = connect)
            if (checking) Note(R.string.camera_checking) else problem?.let { Note(it) }
            NuvioMenuRow(stringResource(R.string.home_assistant_connect), onClick = connect)
        }
        return
    }
    FormDialog(R.string.home_assistant_title, onDone) { first ->
        val cameras = found
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            when {
                problem != null -> problem?.let { Note(it) }
                cameras == null -> Note(R.string.camera_checking)
                cameras.isEmpty() -> Note(R.string.home_assistant_no_cameras)
                else -> cameras.forEach { PickRow(it) }
            }
            NuvioMenuRow(stringResource(R.string.cameras_done), onClick = onDone, modifier = Modifier.fillMaxWidth().focusRequester(first))
            NuvioMenuRow(stringResource(R.string.home_assistant_change), onClick = { problem = null; editing = true }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FindCamerasDialog(onDone: () -> Unit) {
    var search by remember { mutableStateOf(0) }
    var found by remember { mutableStateOf<List<OnvifCameras.Found>?>(null) }
    var chosen by remember { mutableStateOf<OnvifCameras.Found?>(null) }
    LaunchedEffect(search) {
        found = null
        found = OnvifCameras.find()
    }
    chosen?.let { camera ->
        CameraLoginDialog(camera, onBack = { chosen = null }, onAdded = onDone)
        return
    }
    FormDialog(R.string.cameras_find, onDone) { first ->
        val cameras = found
        LaunchedEffect(cameras) { if (cameras != null) first.requestFocusAfterFrames() }
        when {
            cameras == null -> Note(R.string.cameras_searching)
            cameras.isEmpty() -> Note(R.string.cameras_none_found)
            else -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                cameras.forEachIndexed { index, camera ->
                    NuvioMenuRow(
                        camera.name,
                        onClick = { chosen = camera },
                        value = camera.address,
                        modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                    )
                }
            }
        }
        if (cameras != null) NuvioMenuRow(
            stringResource(R.string.cameras_search_again),
            onClick = { search++ },
            modifier = if (cameras.isEmpty()) Modifier.focusRequester(first) else Modifier
        )
    }
}

@Composable
private fun CameraLoginDialog(found: OnvifCameras.Found, onBack: () -> Unit, onAdded: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("admin") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    val add = {
        if (message != R.string.camera_checking) scope.launch {
            message = R.string.camera_checking
            message = try {
                Cameras.add(context, OnvifCameras.cameras(found, user.trim(), password))
                onAdded()
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: OnvifCameras.WrongLogin) {
                R.string.camera_wrong_login
            } catch (_: Exception) {
                R.string.camera_no_stream
            }
        }
        Unit
    }
    NuvioDialog(onDismiss = onBack, title = found.name, subtitle = stringResource(R.string.camera_login_sub), contentSpacing = NuvioTheme.spacing.md) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
        LiveTextField(user, { user = it }, stringResource(R.string.camera_user))
        LiveTextField(password, { password = it }, stringResource(R.string.camera_password), first, password = true, onDone = add)
        message?.let { Note(it) }
        NuvioMenuRow(stringResource(R.string.camera_add), onClick = add)
    }
}
