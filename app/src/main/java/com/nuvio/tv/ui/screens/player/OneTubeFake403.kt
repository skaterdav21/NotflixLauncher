package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Debug builds only: makes YouTube's stream links fail the way some users see, to test the
 * OneTube refresh without being in an affected country.
 *
 * `adb shell setprop debug.nuvio.onetube403 60` refuses each set of links with HTTP 403 once
 * it has been in use for 60 seconds. New links (a new lookup) get their own 60 seconds.
 * `adb shell setprop debug.nuvio.onetube403 0` turns it off.
 */
internal object OneTubeFake403 : Interceptor {
    private const val PROPERTY = "debug.nuvio.onetube403"
    private val firstUse = ConcurrentHashMap<String, Long>()

    fun install(builder: OkHttpClient.Builder) {
        if (BuildConfig.DEBUG) builder.addInterceptor(this)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val seconds = refuseAfterSeconds()
        if (seconds <= 0 || !url.host.endsWith("googlevideo.com")) return chain.proceed(request)
        // Every link from one lookup shares its event id.
        val lookup = url.queryParameter("ei") ?: url.queryParameter("expire") ?: return chain.proceed(request)
        val now = SystemClock.elapsedRealtime()
        if (now - firstUse.getOrPut(lookup) { now } < seconds * 1000L) return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .body("".toResponseBody())
            .build()
    }

    private fun refuseAfterSeconds(): Int = runCatching {
        Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java)
            .invoke(null, PROPERTY) as String
    }.getOrNull()?.trim()?.toIntOrNull() ?: 0
}
