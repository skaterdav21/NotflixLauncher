package com.nuvio.tv.mobile

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What the page in the app asks of Android: a file to add, or a place to save one. */
private class ThemeFiles {
    var choosing: ValueCallback<Array<Uri>>? = null
    var saving: String? = null

    fun chosen(file: Uri?) {
        choosing?.onReceiveValue(file?.let { arrayOf(it) })
        choosing = null
    }
}

/** The page's `NuvioApp.save(name, theme)`: a page inside an app has no downloads of its own. Called on the browser's thread. */
private class ThemeSaver(private val onSave: (String, String) -> Unit) {
    @JavascriptInterface
    fun save(name: String, theme: String) = onSave(name, theme)
}

/**
 * The page a theme is made on, inside the app: Android stops an app that is behind the browser, so a theme made there would only
 * arrive once Nuvio is back in front. Only [address], the app's own page, opens in it.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MobileThemeMaker(address: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = remember { ThemeFiles() }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { files.chosen(it) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { place ->
        val theme = files.saving
        files.saving = null
        if (place != null && theme != null) scope.launch(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(place, "wt")?.use { it.write(theme.toByteArray()) } }
        }
    }
    MobileTouchDialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(NuvioTheme.colors.Background).systemBarsPadding().imePadding()) {
            MobileBackButton()
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                onRelease = { files.chosen(null); it.destroy() },
                factory = {
                    WebView(it).apply {
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        addJavascriptInterface(ThemeSaver { name, theme -> post { files.saving = theme; runCatching { save.launch(name) } } }, "NuvioApp")
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                !request.url.toString().startsWith("$address/")
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onShowFileChooser(view: WebView, answer: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                files.chosen(null)
                                files.choosing = answer
                                return runCatching { choose.launch("*/*") }.onFailure { files.choosing = null }.isSuccess
                            }
                        }
                        loadUrl("$address/")
                    }
                }
            )
        }
    }
}
