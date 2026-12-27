package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.core.server.ThemeUploadServer
import com.nuvio.tv.core.util.readAppLogoBytes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.ui.theme.MyTheme
import com.nuvio.tv.ui.theme.ThemeColorPalette
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.theme.UserTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** The code to scan, or why there is none, and the theme sent last. */
data class ThemeUpload(val code: Bitmap? = null, val address: String? = null, val problem: String? = null, val added: MyTheme? = null)

/** Your Themes: the profile's added themes, and the page they are sent from. */
@HiltViewModel
class MyThemesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ThemeDataStore
) : ViewModel() {
    val themes: StateFlow<List<MyTheme>?> = store.myThemes.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val shown = MutableStateFlow<ThemeUpload?>(null)
    /** Null: the page isn't open. */
    val upload: StateFlow<ThemeUpload?> = shown.asStateFlow()

    private var server: ThemeUploadServer? = null
    private val logo by lazy { context.readAppLogoBytes() }

    fun remove(theme: MyTheme) {
        viewModelScope.launch { store.removeTheme(theme) }
    }

    fun open() {
        close()
        val words = context.withAppLocale()
        val ip = DeviceIpAddress.get(context) ?: return show(ThemeUpload(problem = words.getString(R.string.error_network_required)))
        val started = ThemeUploadServer.start(context, ::added, { logo }, ::palette)
            ?: return show(ThemeUpload(problem = words.getString(R.string.error_server_ports_unavailable)))
        server = started
        val address = "http://$ip:${started.listeningPort}"
        show(ThemeUpload(QrCodeGenerator.generate(address, 512), address))
    }

    fun close() {
        server?.stop()
        server = null
        shown.value = null
    }

    private fun show(state: ThemeUpload) {
        shown.value = state
    }

    /** On the server's own thread, as [added] is. */
    private fun palette(): ThemeColorPalette = runBlocking { store.themeSelection.first() }.let { ThemeColors.getColorPalette(it.theme ?: AppTheme.WHITE, it.customColors) }

    /** Added and put on. The page stays open, so whoever is making a theme sees each change on the TV. The server waits for the answer. */
    private fun added(theme: UserTheme): Boolean {
        val mine = runBlocking { store.addTheme(theme)?.also { store.setLauncherSkin(it) } } ?: return false
        shown.update { it?.copy(added = mine) }
        return true
    }

    override fun onCleared() = close()
}
