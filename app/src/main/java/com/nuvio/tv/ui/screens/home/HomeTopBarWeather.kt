package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Launcher: the temperature under the clock, as beacon shows it. Android has no weather for apps to read, so this
 * asks two free services with no account or key, using only Android's own networking and JSON: the TV's rough
 * location from its IP address once (ipapi.co, ipwho.is as a fallback; kept), then the current temperature every
 * 30 minutes (Open-Meteo). °C or °F follows the country that lookup finds (TVs are often left on English (US) anywhere). Nothing shows until it has an answer, and nothing at
 * all without the internet.
 */
internal object HomeWeather {
    data class Now(val degrees: Int, val icon: ImageVector)

    private const val PREFS = "launcher_weather"
    private const val REFRESH_MS = 30 * 60_000L

    private val _now = MutableStateFlow<Now?>(null)
    val now: StateFlow<Now?> = _now.asStateFlow()
    @Volatile private var fetchedAt = 0L

    /** Fetches when the last answer is older than 30 minutes. Off the main thread; failures leave it as it was. */
    suspend fun refresh(context: Context) {
        if (System.currentTimeMillis() - fetchedAt < REFRESH_MS && _now.value != null) return
        withContext(Dispatchers.IO) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                var lat = prefs.getString("lat", null)?.toDoubleOrNull()
                var lon = prefs.getString("lon", null)?.toDoubleOrNull()
                var country = prefs.getString("country", null)
                if (lat == null || lon == null || country == null) {
                    val loc = runCatching { JSONObject(get("https://ipapi.co/json/")) }.getOrElse { JSONObject(get("https://ipwho.is/")) }
                    lat = loc.getDouble("latitude")
                    lon = loc.getDouble("longitude")
                    country = loc.optString("country_code")
                    prefs.edit().putString("lat", lat.toString()).putString("lon", lon.toString()).putString("country", country).apply()
                }
                // Where the TV actually is decides °C/°F: TVs are often left on English (US) everywhere.
                val unit = if ((country ?: "").ifBlank { Locale.getDefault().country }.uppercase() in FAHRENHEIT_COUNTRIES) "fahrenheit" else "celsius"
                val current = JSONObject(
                    get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code,is_day&temperature_unit=$unit")
                ).getJSONObject("current")
                val code = current.optInt("weather_code")
                val day = current.optInt("is_day", 1) == 1
                _now.value = Now(
                    degrees = Math.round(current.getDouble("temperature_2m")).toInt(),
                    icon = when {
                        code >= 51 -> Icons.Default.Grain
                        code >= 2 -> Icons.Default.Cloud
                        day -> Icons.Default.WbSunny
                        else -> Icons.Default.NightsStay
                    }
                )
                fetchedAt = System.currentTimeMillis()
            }
        }
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH")
}

/** The weather beside the clock: an icon and the temperature in medium weight, a touch greyer than the clock so the two read apart, shadowed like the clock so it reads on bright art. */
@Composable
internal fun HomeTopBarWeather() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            com.nuvio.tv.core.launcher.LauncherInFront.await()
            HomeWeather.refresh(context)
            delay(5 * 60_000L)
        }
    }
    val now by HomeWeather.now.collectAsState()
    val weather = now ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            // A soft dark copy just behind the icon, the icon's version of the text shadow.
            Icon(weather.icon, contentDescription = null, tint = Color.Black.copy(alpha = 0.85f), modifier = Modifier.size(16.dp).offset(0.dp, 1.dp))
            Icon(weather.icon, contentDescription = null, tint = WeatherGrey, modifier = Modifier.size(16.dp))
        }
        Text(
            text = "${weather.degrees}°",
            style = topBarTextStyle().copy(fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = WeatherGrey,
            maxLines = 1
        )
    }
}

// A solid grey, clearly a step down from the white clock (a see-through white still read as white).
private val WeatherGrey = Color(0xFF9A9DA3)

/** The same reading in the gear panel, beside the date and in its style. Shows nothing until Home has fetched it. */
@Composable
internal fun HomeWeatherInline() {
    val weather = HomeWeather.now.collectAsState().value ?: return
    val color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary // white like the time, apart from the grey date
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(weather.icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text("${weather.degrees}°", style = androidx.tv.material3.MaterialTheme.typography.titleMedium, color = color, maxLines = 1)
    }
}
