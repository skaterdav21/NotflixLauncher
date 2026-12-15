package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.home.HomeWeather
import com.nuvio.tv.ui.screens.home.LauncherClockFormat
import kotlinx.coroutines.launch

/** Settings → Launcher → Clock & Weather: 12/24-hour, °C/°F and where the weather is for. */
@Composable
internal fun LauncherClockWeatherSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clockMode by LauncherClockFormat.mode.collectAsState()
    var units by remember { mutableStateOf(HomeWeather.units(context)) }
    var city by remember { mutableStateOf(HomeWeather.city(context)) }
    var typingCity by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var notFound by remember { mutableStateOf(false) }

    SettingsSectionLabel(stringResource(R.string.launcher_settings_section_clock_weather))
    PageChoice(
        label = stringResource(R.string.launcher_settings_clock_format),
        icon = Icons.Default.Schedule,
        description = stringResource(R.string.launcher_settings_clock_format_desc),
        options = LauncherClockFormat.Mode.entries,
        selected = clockMode ?: LauncherClockFormat.get(context),
        optionLabel = {
            stringResource(
                when (it) {
                    LauncherClockFormat.Mode.AUTO -> R.string.launcher_settings_clock_auto
                    LauncherClockFormat.Mode.H12 -> R.string.launcher_settings_clock_12
                    LauncherClockFormat.Mode.H24 -> R.string.launcher_settings_clock_24
                }
            )
        },
        onSelect = { LauncherClockFormat.set(context, it) }
    )
    PageChoice(
        label = stringResource(R.string.launcher_settings_weather_units),
        icon = Icons.Default.Cloud,
        description = stringResource(R.string.launcher_settings_weather_units_desc),
        options = listOf("auto", "c", "f"),
        selected = units,
        optionLabel = {
            stringResource(
                when (it) {
                    "c" -> R.string.launcher_settings_weather_celsius
                    "f" -> R.string.launcher_settings_weather_fahrenheit
                    else -> R.string.launcher_settings_clock_auto
                }
            )
        },
        onSelect = {
            units = it
            HomeWeather.setUnits(context, it)
            scope.launch { HomeWeather.refresh(context) }
        }
    )
    if (!typingCity) {
        PageRow(
            label = stringResource(R.string.launcher_settings_weather_location),
            icon = Icons.Default.LocationOn,
            description = if (notFound) stringResource(R.string.launcher_settings_weather_city_not_found)
            else stringResource(R.string.launcher_settings_weather_location_desc),
            value = city ?: stringResource(R.string.launcher_settings_clock_auto),
            onClick = {
                typed = city.orEmpty()
                typingCity = true
            }
        )
    } else {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
        // Back puts the box away without changing anything.
        BackHandler { typingCity = false }
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            singleLine = true,
            label = { Text(stringResource(R.string.launcher_settings_weather_city_hint)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                keyboard?.hide()
                typingCity = false
                scope.launch {
                    notFound = !HomeWeather.setCity(context, typed)
                    city = HomeWeather.city(context)
                }
            }),
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = Color.White,
                focusedBorderColor = Color.White,
                unfocusedBorderColor = Color.Gray,
                focusedLabelColor = Color.White,
                unfocusedLabelColor = Color.Gray
            ),
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
    }
}
