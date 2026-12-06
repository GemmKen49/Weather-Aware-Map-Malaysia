package com.personal.rainroute.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.personal.rainroute.core.DayWeather
import com.personal.rainroute.core.HourForecast
import com.personal.rainroute.core.HourRain
import com.personal.rainroute.core.Heat
import com.personal.rainroute.core.Moon
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.RainLevel
import com.personal.rainroute.core.WarningKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import com.personal.rainroute.core.AirQuality
import com.personal.rainroute.core.Geo
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.Overview
import com.personal.rainroute.core.Warning
import com.personal.rainroute.core.WeatherText

@Composable
private fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            content()
        }
    }
}

@Composable
private fun Hero(o: Overview) {
    val c = o.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(WeatherText.icon(c.code, c.isDay), fontSize = 64.sp, lineHeight = 76.sp)
        Text("${c.temperature}°", fontSize = 80.sp, lineHeight = 92.sp)
        Text(WeatherText.label(c.code), style = MaterialTheme.typography.titleLarge)
        o.days.firstOrNull()?.let { Text("High ${it.max}° · Low ${it.min}°") }
        Text(
            WeatherText.rainSoon(o, System.currentTimeMillis() / 1000),
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
        Text("Hourly forecast, not a minute-by-minute nowcast.", style = MaterialTheme.typography.labelSmall)
    }
    val heat = Heat.index(c.temperature.toDouble(), c.humidity)?.takeIf { it >= 27 }
    if (heat != null && heat >= 41) {
        Text("Heat index ${heat.toInt()}° (${Heat.label(heat)}). Drink water and rest in the shade.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
    }
    val today = o.days.firstOrNull()
    Section("Details") {
        Stats(
            buildList {
                add("Feels like" to "${c.feelsLike}°")
                add("Humidity" to "${c.humidity}%")
                heat?.let { add("Heat index" to "%.0f° · %s".format(it, Heat.label(it))) }
                add("Wind" to "${c.windKmh} km/h" + (c.windFrom?.let { " from ${Geo.cardinal(it.toDouble())}" } ?: ""))
                c.gustKmh?.let { add("Gusts" to "$it km/h") }
                c.windFrom?.let { add("Wind direction" to "$it°") }
                c.pressureHpa?.let { add("Pressure" to "$it hPa") }
                c.cloudPercent?.let { add("Cloud cover" to "$it%") }
                c.visibilityKm?.let { add("Visibility" to if (it >= 10) "${it.toInt()} km" else "%.1f km".format(it)) }
                c.uvIndex?.let { add("UV now" to "%.0f · %s".format(it, WeatherText.uvLabel(it))) }
                today?.uvMax?.let { add("UV today (max)" to "%.0f · %s".format(it, WeatherText.uvLabel(it))) }
                add("Rain now" to "${c.rainMm} mm")
                today?.rainMm?.let { add("Rain today" to "%.1f mm".format(it)) }
            },
        )
    }
    o.air?.let { AirCard(it) }
    SunAndMoon(today)
}

@Composable
private fun SunAndMoon(today: DayWeather?) {
    val moon = Moon.at(System.currentTimeMillis() / 1000)
    Section("Sun and moon") {
        Stats(
            buildList {
                today?.sunrise?.let { add("Sunrise" to WeatherText.hour(it)) }
                today?.sunset?.let { add("Sunset" to WeatherText.hour(it)) }
                add("Moon" to "${moon.name} · ${(moon.illumination * 100).toInt()}%")
            },
        )
        val rise = today?.sunrise
        val set = today?.sunset
        if (rise != null && set != null) {
            Text(
                "Golden hour ${WeatherText.hour(rise)}–${WeatherText.hour(rise + 3600)} and ${WeatherText.hour(set - 3600)}–${WeatherText.hour(set)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun RainHistory(history: List<HourRain>) {
    if (history.isEmpty()) return
    val total = history.sumOf { it.millimeters }
    val bar = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outline
    Section("Rain, last 24 hours") {
        Text(
            if (total < 0.05) "No rain recorded" else "%.1f mm in total, heaviest hour %.1f mm".format(total, history.maxOf { it.millimeters }),
            style = MaterialTheme.typography.titleSmall,
        )
        val top = maxOf(history.maxOf { it.millimeters }, 2.0).toFloat()
        Canvas(Modifier.fillMaxWidth().height(70.dp)) {
            val slot = size.width / history.size
            history.forEachIndexed { i, h ->
                val height = size.height * (h.millimeters.toFloat() / top)
                if (height > 0.5f) {
                    drawRect(bar, Offset(i * slot + slot * 0.15f, size.height - height), Size(slot * 0.7f, height))
                }
            }
            drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("24 h ago", style = MaterialTheme.typography.labelSmall)
            Text("now", style = MaterialTheme.typography.labelSmall)
        }
        Text("Model estimate for this spot, not a rain gauge.", style = MaterialTheme.typography.labelSmall)
    }
}

private fun rainColour(level: RainLevel): Color? = when (level) {
    RainLevel.DRY -> null
    RainLevel.LIGHT -> Color(0xFFFFC107)
    RainLevel.MODERATE -> Color(0xFFFF9800)
    RainLevel.HEAVY -> Color(0xFFE53935)
}

@Composable
private fun Stats(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (name, value) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        Text(name, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private fun aqiColour(level: Int) = listOf(0xFF2E9E4F, 0xFFC9A400, 0xFFF57C00, 0xFFD32F2F, 0xFF8E24AA, 0xFF7B1F2E)[level].let { Color(it) }

@Composable
private fun AirCard(air: AirQuality) {
    Section("Air quality") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${air.aqi}", fontSize = 44.sp, color = aqiColour(air.level))
            Column {
                Text(air.label, style = MaterialTheme.typography.titleMedium, color = aqiColour(air.level))
                Text(air.advice, style = MaterialTheme.typography.bodySmall)
            }
        }
        Stats(
            listOf(
                "PM2.5" to "%.0f µg/m³".format(air.pm25),
                "PM10" to "%.0f µg/m³".format(air.pm10),
                "Ozone" to "%.0f µg/m³".format(air.ozone),
                "NO₂" to "%.0f µg/m³".format(air.no2),
                "SO₂" to "%.0f µg/m³".format(air.so2),
                "CO" to "%.0f µg/m³".format(air.co),
            ),
        )
        Text(
            "US AQI scale, from a satellite-based model (CAMS via Open-Meteo), not a ground station. Malaysia's official API reading can differ.",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun Forecasts(o: Overview) {
    val now = System.currentTimeMillis() / 1000
    Section("Next 24 hours") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(o.hours) { h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(WeatherText.hour(h.time), style = MaterialTheme.typography.labelMedium)
                    Text(WeatherText.icon(h.code), fontSize = 24.sp)
                    Text("${h.temperature}°", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.DROP, size = 11.dp)
                        Text("${h.rainChance}%", style = MaterialTheme.typography.labelSmall)
                    }
                    h.windKmh?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlyphIcon(Glyph.WIND, size = 11.dp)
                            Text("$it", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    // Same colours as the route: yellow light, orange moderate, red heavy.
                    val level = Rain.forecastLevel(HourForecast(h.time, h.rainMm ?: 0.0, h.rainChance, h.code))
                    Box(
                        Modifier.width(26.dp).height(4.dp)
                            .background(rainColour(level) ?: MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
    Section("7 days") {
        o.days.forEach { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(WeatherText.day(d.time, now), Modifier.weight(1f))
                Row(Modifier.width(110.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.DROP, size = 12.dp)
                    Text(
                        "${d.rainChance}%" + (d.rainMm?.takeIf { it >= 0.1 }?.let { " · %.0f mm".format(it) } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Text(WeatherText.icon(d.code), Modifier.width(44.dp), fontSize = 22.sp)
                Text("${d.max}° / ${d.min}°", Modifier.width(84.dp), textAlign = TextAlign.End)
            }
        }
    }
}

private fun kindColour(kind: WarningKind) = when (kind) {
    WarningKind.FLOOD -> Color(0xFF1565C0)
    WarningKind.HEAT -> Color(0xFFD84315)
    WarningKind.RAIN -> Color(0xFF5E35B1)
    WarningKind.SEA -> Color(0xFF00796B)
    WarningKind.OTHER -> Color(0xFF616161)
}

@Composable
private fun WarningCard(warning: Warning) {
    var open by remember(warning) { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clickable { open = !open },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlyphIcon(Glyph.WARNING, size = 18.dp)
                Surface(color = kindColour(warning.kind), shape = RoundedCornerShape(50)) {
                    Text(warning.kind.label, Modifier.padding(horizontal = 10.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
            Text(warning.title, style = MaterialTheme.typography.titleSmall)
            Text(warning.states.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            if (open) Text(warning.text, style = MaterialTheme.typography.bodyMedium)
            val until = warning.validTo?.let { "Until ${clock(it)} · " }.orEmpty()
            Text(until + if (open) "tap to hide" else "tap for details", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun WeatherLocationDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val parsed = (LinkParser.parse(text) as? ParseResult.Found)?.location?.point
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weather location") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.quick = Pick.WEATHER; onDismiss() }) { Text("Quick set: saved places") }
                OutlinedButton(onClick = { vm.startPick(Pick.WEATHER); onDismiss() }) { Text("Set on the map") }
                OutlinedTextField(text, { text = it }, label = { Text("Coordinates, e.g. 3.139, 101.687") }, maxLines = 2)
                Button(
                    enabled = parsed != null,
                    onClick = { parsed?.let { vm.setWeatherSpot(it, null, null) }; onDismiss() },
                ) { Text("Use these coordinates") }
                if (vm.weatherSpot != null) {
                    TextButton(onClick = { vm.setWeatherSpot(null, null, null); onDismiss() }) { Text("Use my location (GPS)") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun WeatherScreen(vm: AppViewModel) {
    // Reload once when the first GPS fix arrives. Fresh saved data is reused.
    LaunchedEffect(vm.position != null) { vm.loadWeather() }
    val mine = vm.settings.states
    var choosing by remember { mutableStateOf(false) }
    var showState by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val local = vm.local
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(local?.value?.area ?: "Weather", style = MaterialTheme.typography.headlineSmall)
                local?.let {
                    Text("Updated ${clock(it.fetchedAt)}" + if (it.stale) " · saved copy" else "", style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = { vm.loadWeather(force = true) }) { Text("Refresh") }
        }
        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Weather location", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        vm.weatherSpot?.let { "${it.name ?: "Map pin"} · %.4f, %.4f".format(it.point.lat, it.point.lon) } ?: "My location (GPS)",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TextButton(onClick = { locating = true }) { Text("Change") }
            }
        }
        vm.weatherError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        vm.warnings?.let { cached ->
            val relevant = cached.value.filter { w -> w.states.any { it in mine } }
            if (relevant.isEmpty()) {
                IconLabel(Glyph.CHECK, "No MET warnings for your states" + if (cached.stale) " (saved copy)" else "")
            } else {
                relevant.forEach { WarningCard(it) }
            }
        }

        if (local == null) Text("No weather saved yet.") else {
            Hero(local.value.overview)
            RainHistory(local.value.overview.history)
            Forecasts(local.value.overview)
        }

        Section {
            Text(
                (if (showState) "▾ " else "▸ ") + "MET Malaysia state forecast",
                Modifier.fillMaxWidth().clickable { showState = !showState },
                style = MaterialTheme.typography.titleSmall,
            )
            if (showState) {
                val days = vm.forecast?.value.orEmpty()
                    .filter { day -> mine.any { day.place.contains(it, true) || it.contains(day.place, true) } }
                if (days.isEmpty()) Text("No forecast for your states yet")
                days.groupBy { it.place }.forEach { (place, list) ->
                    Text(place, style = MaterialTheme.typography.titleMedium)
                    list.take(3).forEach { d ->
                        Column {
                            Text("${d.date} · ${d.minTemp}–${d.maxTemp}°C", style = MaterialTheme.typography.labelLarge)
                            Text("Morning: ${d.morning}\nAfternoon: ${d.afternoon}\nNight: ${d.night}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        TextButton(onClick = { choosing = true }) { Text("Warning states: ${mine.joinToString(", ").ifEmpty { "none" }} · Change") }
        Text(
            "Local weather is a model estimate from Open-Meteo. Warnings and state forecast: MET Malaysia via data.gov.my. Area names: Photon.",
            style = MaterialTheme.typography.labelSmall,
        )
    }

    if (locating) WeatherLocationDialog(vm) { locating = false }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("My states") },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    MetMalaysia.PENINSULA_STATES.forEach { state ->
                        val toggle = { vm.update(vm.settings.copy(states = if (state in mine) mine - state else mine + state)) }
                        Row(Modifier.fillMaxWidth().clickable { toggle() }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(state in mine, onCheckedChange = { toggle() })
                            Text(state)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Done") } },
        )
    }
}
