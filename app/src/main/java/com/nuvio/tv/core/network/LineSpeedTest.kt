package com.nuvio.tv.core.network

import android.content.Context
import com.nuvio.tv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** This TV's line speed, measured the same way as Network settings' Run Speed Test (fast.com's CDN). */
object LineSpeedTest {
    private const val TEST_DURATION_MS = 10_000L

    /** Downloads in parallel for about 10 seconds and returns Mbps. 0.0 when nothing arrived. */
    suspend fun measureDownloadMbps(context: Context): Double = withContext(Dispatchers.IO) {
        val urls = fetchFastComUrls(context)
        val deadline = System.currentTimeMillis() + TEST_DURATION_MS
        val startTime = System.currentTimeMillis()

        // 4 connections per URL
        val streams = urls.flatMap { url -> List(4) { url } }
        val (totalBytes, elapsed) = coroutineScope {
            val jobs = streams.map { url ->
                async {
                    var bytes = 0L
                    val buf = ByteArray(65536)
                    try {
                        val conn = URL(url).openConnection() as HttpURLConnection
                        conn.connectTimeout = 5_000
                        conn.readTimeout = 15_000
                        conn.connect()
                        conn.inputStream.use { stream ->
                            var read: Int = 0
                            while (System.currentTimeMillis() < deadline &&
                                stream.read(buf).also { read = it } != -1
                            ) {
                                bytes += read
                            }
                        }
                        conn.disconnect()
                    } catch (_: Exception) {}
                    bytes
                }
            }
            val total = jobs.awaitAll().sum()
            Pair(total, System.currentTimeMillis() - startTime)
        }
        if (elapsed > 0) (totalBytes * 8.0) / (elapsed * 1000.0) else 0.0
    }

    private suspend fun fetchFastComUrls(context: Context): List<String> = withContext(Dispatchers.IO) {
        // 1. Load fast.com page to find the app JS bundle URL
        val html = (URL("https://fast.com").openConnection() as HttpURLConnection).run {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
            inputStream.bufferedReader().use { it.readText() }.also { disconnect() }
        }
        val scriptPath = Regex("""<script src="(/app[^"]+\.js)"""").find(html)?.groupValues?.get(1)
            ?: throw Exception(context.getString(R.string.network_fast_error_script_path_missing))

        // 2. Extract the API token from the JS bundle
        val js = (URL("https://fast.com$scriptPath").openConnection() as HttpURLConnection).run {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
            inputStream.bufferedReader().use { it.readText() }.also { disconnect() }
        }
        val token = Regex("""token:"([^"]+)"""").find(js)?.groupValues?.get(1)
            ?: throw Exception(context.getString(R.string.network_fast_error_token_missing))

        // 3. Fetch CDN URLs from the speed-test API
        val apiJson = (URL("https://api.fast.com/netflix/speedtest/v2?https=true&token=$token&urlCount=5") // Launcher: 5 × 4 = 20 downloads at once, not 60, on TV boxes
            .openConnection() as HttpURLConnection).run {
            connectTimeout = 5_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
            inputStream.bufferedReader().use { it.readText() }.also { disconnect() }
        }
        val targets = JSONObject(apiJson).getJSONArray("targets")
        (0 until targets.length()).map { targets.getJSONObject(it).getString("url") }
    }
}
