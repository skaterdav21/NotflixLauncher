package com.nuvio.tv.livetv.data

import com.nuvio.tv.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor

/**
 * NuvioPlusIPTV's livetv-cloud service, for the sports files only (Setup Sync uses the person's own Google Drive).
 * Its /v2/ door asks for the app key ([BuildConfig.LIVETV_APP_KEY], from a GitHub secret). A build without the key
 * reads the public files.
 */
internal object ForkService {
    const val URL = "https://livetv-cloud.nuvioplusiptv.workers.dev"
    const val HEADER = "X-App-Key"

    private const val PUBLIC_DATA = "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/"
    private val DATA_FOLDERS = listOf("sportsdb/", "espn/", "football/", "genres/")

    val appKey: String = BuildConfig.LIVETV_APP_KEY.trim()
    val hasKey: Boolean get() = appKey.isNotEmpty()

    /**
     * Sends requests for the public nuvio-data files (sports, and On Demand's genre file) to the service's /v2/data/ instead,
     * with the key. Everything else (and every request in a build without the key) goes out as is.
     */
    val dataInterceptor = Interceptor { chain ->
        val req = chain.request()
        val url = req.url.toString()
        val rest = url.takeIf { hasKey && it.startsWith(PUBLIC_DATA) }?.removePrefix(PUBLIC_DATA)
        if (rest == null || DATA_FOLDERS.none { rest.startsWith(it) }) return@Interceptor chain.proceed(req)
        chain.proceed(
            req.newBuilder()
                .url("$URL/v2/data/$rest".toHttpUrl())
                .header(HEADER, appKey)
                .build()
        )
    }
}
