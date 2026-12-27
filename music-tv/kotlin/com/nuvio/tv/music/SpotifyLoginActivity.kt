package com.nuvio.tv.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import com.nuvio.tv.R
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.nuvio.tv.mobile.MobileMode
import com.nuvio.tv.music.spotifyweb.SPOTIFY_USER_AGENT
import com.nuvio.tv.music.spotifyweb.SPOTIFY_WEB
import com.nuvio.tv.music.spotifyweb.SpotifyToken

/**
 * Spotify's own sign-in page. Once you are signed in, the session cookie is kept ([MusicSpotifyWebSession]);
 * Nuvio never sees the password.
 *
 * A remote can't click a web page, so a cursor sits over it: the arrows move it, OK clicks. While the keyboard is open the
 * remote works that instead. On a phone you touch the page itself.
 */
class SpotifyLoginActivity : Activity() {
    companion object {
        private const val LOGIN_URL =
            "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
        /** Spotify's page is as tall as its window and hides the rest; let it scroll (BitChord Desktop Revived's fix). */
        private const val LAYOUT_FIX = """
            (function () {
              if (document.getElementById('nuvio-layout-fix')) return;
              var style = document.createElement('style');
              style.id = 'nuvio-layout-fix';
              style.textContent = 'html, body { height: auto !important; min-height: 100% !important; overflow: visible !important; }' +
                'body > div { height: auto !important; min-height: 100% !important; }' +
                'main { position: static !important; height: auto !important; min-height: 100dvh !important; max-height: none !important; overflow: visible !important; }';
              (document.head || document.documentElement).appendChild(style);
            })();
        """
        private const val PANEL = "panel"
        private const val INK = "ink"
        private const val BUTTON = "button"
        private const val FOCUS = "focus"
        private const val FOCUS_INK = "focusInk"

        /** Opens the page in the theme's colours ([colors]: panel, text, button, highlighted button and its text). */
        fun intent(context: Context, colors: List<Int>): Intent = Intent(context, SpotifyLoginActivity::class.java).apply {
            listOf(PANEL, INK, BUTTON, FOCUS, FOCUS_INK).forEachIndexed { i, name -> putExtra(name, colors[i]) }
        }

        private const val POLL_MS = 1_500L
        private const val TIMEOUT_MS = 5 * 60 * 1000L
    }

    private val phone by lazy { MobileMode.isPhoneDevice(this) }
    private fun colour(name: String, otherwise: Int) = intent.getIntExtra(name, otherwise)
    private val panel by lazy { colour(PANEL, Color.BLACK) }
    private val ink by lazy { colour(INK, Color.WHITE) }

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var cursor: CursorView
    private lateinit var cursorButton: Button
    private val handler = Handler(Looper.getMainLooper())
    private var finished = false
    private var cursorOn = true
    private var cursorX = 0f
    private var cursorY = 0f
    private var cursorStep = 24f

    private val poll = object : Runnable {
        override fun run() {
            if (finished) return
            checkCookie()
            handler.postDelayed(this, POLL_MS)
        }
    }

    private val timeout = Runnable {
        if (finished) return@Runnable
        status.text = getString(R.string.music_spotify_timeout)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android closed the app and brought only this page back: Music isn't open.
        if (MusicRuntime.current == null) return finish()
        if (!phone) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        MusicSpotifyWebSession.init(this)
        cursorStep = 26f * resources.displayMetrics.density

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = SPOTIFY_USER_AGENT
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mediaPlaybackRequiresUserGesture = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    showHint()
                    if (url?.contains("spotify.com/") == true) view?.evaluateJavascript(LAYOUT_FIX, null)
                    checkCookie()
                }
            }
            webChromeClient = WebChromeClient()
        }
        root.addView(webView)

        cursor = CursorView(this).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(cursor, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(panel)
            setPadding(20.px, 12.px, 20.px, 12.px)
        }
        val title = TextView(this).apply {
            text = getString(R.string.music_spotify_sign_in)
            setTextColor(ink)
            textSize = 20f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        cursorButton = pill(getString(R.string.music_spotify_cursor_on)) { setCursorOn(true) }.apply {
            isFocusable = false
            visibility = if (phone) View.GONE else View.VISIBLE
        }
        val cancel = pill(getString(R.string.music_p2_cancel), ::cancelAndFinish)
        top.addView(title)
        top.addView(cursorButton)
        top.addView(cancel)
        root.addView(top, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        ))

        status = TextView(this).apply {
            text = getString(R.string.music_spotify_loading)
            setTextColor(ink)
            textSize = 13f
            setBackgroundColor(panel)
            setPadding(20.px, 12.px, 20.px, 12.px)
        }
        root.addView(status, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))

        // The page sits between the two bars, not under them, and the cursor lies exactly over it: it clicks where it shows.
        listOf(webView, cursor).forEach { (it.layoutParams as FrameLayout.LayoutParams).apply { topMargin = 68.px; bottomMargin = 44.px } }

        setContentView(root)
        if (phone) {
            cursorOn = false
            cursor.visibility = View.GONE
        }
        // Start signed out: what an earlier try left can make Spotify's form fail after the email step.
        SpotifyToken.clearCookies()
        webView.loadUrl(LOGIN_URL)
        handler.postDelayed(poll, POLL_MS)
        handler.postDelayed(timeout, TIMEOUT_MS)

        webView.post {
            cursorX = webView.width / 2f
            cursorY = webView.height / 2f
            cursor.moveTo(cursorX, cursorY)
        }

        // While the on-screen keyboard is open, let the remote control the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val ime = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (!phone) setCursorOn(!ime)
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            root.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private val Int.px get() = (this * resources.displayMetrics.density).toInt()

    /** A button drawn like Nuvio's: a pill, filled when highlighted. */
    private fun pill(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        stateListAnimator = null
        val focus = intArrayOf(android.R.attr.state_focused)
        fun shape(fill: Int) = GradientDrawable().apply { cornerRadius = 40.px.toFloat(); setColor(fill) }
        background = StateListDrawable().apply {
            addState(focus, shape(colour(FOCUS, Color.WHITE)))
            addState(intArrayOf(), shape(colour(BUTTON, Color.DKGRAY)))
        }
        setTextColor(ColorStateList(arrayOf(focus, intArrayOf()), intArrayOf(colour(FOCUS_INK, Color.BLACK), ink)))
        setPadding(20.px, 0, 20.px, 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 44.px).apply { marginStart = 12.px }
        setOnClickListener { onClick() }
    }

    private fun showHint() {
        status.setText(if (phone) R.string.music_spotify_waiting else R.string.music_spotify_dpad_hint)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!cursorOn) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    moveCursor(0f, -cursorStep)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    moveCursor(0f, cursorStep)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    moveCursor(-cursorStep, 0f)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    moveCursor(cursorStep, 0f)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    clickAtCursor()
                    return true
                }
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                    setCursorOn(false)
                    return true
                }
                else -> return super.dispatchKeyEvent(event)
            }
        }
        return true
    }

    private fun moveCursor(dx: Float, dy: Float) {
        cursorX = (cursorX + dx).coerceIn(0f, webView.width.toFloat())
        cursorY = (cursorY + dy).coerceIn(0f, webView.height.toFloat())
        cursor.moveTo(cursorX, cursorY)
    }

    private fun clickAtCursor() {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0)
        val up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, cursorX, cursorY, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun setCursorOn(on: Boolean) {
        cursorOn = on
        cursor.visibility = if (on) View.VISIBLE else View.GONE
        cursorButton.text = if (on) getString(R.string.music_spotify_cursor_on) else getString(R.string.music_spotify_cursor_off)
        cursorButton.isFocusable = !on
        if (on) {
            showHint()
        } else {
            status.text = getString(R.string.music_spotify_cursor_off_hint)
        }
    }

    private fun checkCookie() {
        if (finished) return
        val cookie = CookieManager.getInstance().getCookie(SPOTIFY_WEB).orEmpty().split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("sp_dc=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
            ?: return
        finished = true
        handler.removeCallbacksAndMessages(null)
        webView.stopLoading()
        if (MusicRuntime.current != null) MusicSpotify.signedIn(applicationContext, cookie)
        setResult(RESULT_OK)
        finish()
    }

    private fun cancelAndFinish() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        setResult(RESULT_CANCELED)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (cursorOn) {
            setCursorOn(false)
            return
        }
        if (webView.canGoBack()) webView.goBack() else cancelAndFinish()
    }

    override fun onDestroy() {
        finished = true
        handler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) runCatching { webView.stopLoading(); webView.destroy() }
        super.onDestroy()
    }

    private class CursorView(context: android.content.Context) : View(context) {
        private var x = 0f
        private var y = 0f
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 0, 0, 0)
            style = Paint.Style.FILL
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * context.resources.displayMetrics.density
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        fun moveTo(newX: Float, newY: Float) {
            x = newX
            y = newY
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val r = 12f * resources.displayMetrics.density
            canvas.drawCircle(x, y, r, fill)
            canvas.drawCircle(x, y, r, ring)
            canvas.drawCircle(x, y, 2.5f * resources.displayMetrics.density, dot)
        }
    }
}
