package com.personal.rainroute.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.rainroute.core.AirQuality
import com.personal.rainroute.core.DaySummary
import com.personal.rainroute.core.Days
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.Heat
import com.personal.rainroute.core.HourForecast
import com.personal.rainroute.core.Moon
import com.personal.rainroute.core.Overview
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.Sun
import com.personal.rainroute.core.WeatherText
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The weather details that open a full page when tapped. */
enum class DetailKind(val title: String, val glyph: Glyph) {
    TEMPERATURE("Temperature", Glyph.THERMO),
    HUMIDITY("Humidity", Glyph.DROP),
    HEAT("Heat index", Glyph.THERMO),
    WIND("Wind", Glyph.WIND),
    PRESSURE("Pressure", Glyph.GAUGE),
    CLOUD("Cloud cover", Glyph.CLOUD),
    VISIBILITY("Visibility", Glyph.EYE),
    UV("UV index", Glyph.SUN),
    RAIN("Rain", Glyph.RAIN),
    AIR("Air quality", Glyph.AIR),
    SUN("Sun", Glyph.SUNRISE),
    MOON("Moon", Glyph.MOON),
}

private val rainBlue = Color(0xFF1E88E5)
private val uvBands = listOf(
    2.0 to Color(0xFF2E9E4F), 5.0 to Color(0xFFC9A400), 7.0 to Color(0xFFF57C00), 10.0 to Color(0xFFD32F2F), 12.0 to Color(0xFF8E24AA),
)
private val aqiBands = listOf(
    50.0 to Color(0xFF2E9E4F), 100.0 to Color(0xFFC9A400), 150.0 to Color(0xFFF57C00), 200.0 to Color(0xFFD32F2F), 300.0 to Color(0xFF8E24AA),
)

private fun dateText(epoch: Long): String =
    DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).format(Instant.ofEpochSecond(epoch).atOffset(ZoneOffset.ofHours(8)))

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

@Composable
private fun Big(value: String, label: String? = null, color: Color = Color.Unspecified) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(value, fontSize = 48.sp, lineHeight = 54.sp, color = color)
        label?.let { Text(it, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium, color = color) }
    }
}

/** What the numbers mean when a day other than today is picked. */
private fun dayNote(kind: DetailKind) = when (kind) {
    DetailKind.TEMPERATURE -> "average temperature"
    DetailKind.HUMIDITY -> "average humidity"
    DetailKind.HEAT -> "average heat index"
    DetailKind.WIND -> "average wind speed and gusts"
    DetailKind.PRESSURE -> "average pressure"
    DetailKind.CLOUD -> "average cloud cover"
    DetailKind.VISIBILITY -> "average visibility"
    DetailKind.UV -> "average UV index"
    DetailKind.RAIN -> "total rain"
    DetailKind.AIR -> "average air quality"
    DetailKind.SUN, DetailKind.MOON -> ""
}

@Composable
fun DetailPage(kind: DetailKind, o: Overview, day: Int, onDay: (Int) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val now = System.currentTimeMillis() / 1000
    val view = dayView(o, day, airTabs = kind == DetailKind.AIR)
    val dayHours = view.hours // the day itself, for averages and totals
    val hours = view.plot // the day plus the next midnight, for the graphs
    val isToday = view.tab.offset == 0
    // Another day shows that day's averages, so the numbers above the graph match the graph.
    val c = if (isToday) o.current else DaySummary.of(dayHours, o.current)
    fun hourLabel(time: Long) = if (time >= view.tab.start + Days.DAY) "24:00" else WeatherText.hour(time)
    val labels = hours.map { hourLabel(it.time) }
    // Today's graphs open on the hour closest to now.
    val nowAt = if (isToday) closestIndex(hours.map { it.time }, now) else null
    val line = MaterialTheme.colorScheme.primary
    val sunPage = kind == DetailKind.SUN || kind == DetailKind.MOON
    val today = if (sunPage) o.days.firstOrNull() else o.days.firstOrNull { Days.startOf(it.time) == view.tab.start }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.BACK) }
            GlyphIcon(kind.glyph, size = 26.dp)
            Text(kind.title, style = MaterialTheme.typography.headlineSmall)
        }
        if (!sunPage && view.tabs.size > 1) DayTabs(view.tabs, view.tab.offset, onDay)
        if (!sunPage && !isToday) Note("Showing ${view.tab.label}: ${dayNote(kind)}")

        when (kind) {
            DetailKind.TEMPERATURE -> {
                Section {
                    Big("${c.temperature}°", WeatherText.label(c.code))
                    Text("Feels like ${c.feelsLike}°", style = MaterialTheme.typography.titleMedium)
                    val high = today?.max ?: dayHours.maxOfOrNull { it.temperature }
                    val low = today?.min ?: dayHours.minOfOrNull { it.temperature }
                    if (high != null && low != null) Text("${view.tab.label}: high $high°, low $low°")
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.temperature.toDouble() }, labels, line, "°", second = hours.map { it.feelsLike?.toDouble() }, secondName = "feels like", initial = nowAt)
                    Note("Solid line: temperature. Lighter line: how it feels.")
                }
                Section("This week") {
                    RangeChart(o.days.map { it.min }, o.days.map { it.max }, o.days.map { WeatherText.day(it.time, now) }, line)
                }
            }
            DetailKind.HUMIDITY -> {
                Section {
                    Big("${c.humidity}%", WeatherText.humidityLabel(c.humidity))
                    ScaleBand(
                        c.humidity.toDouble(),
                        listOf(30.0 to Color(0xFFF57C00), 60.0 to Color(0xFF2E9E4F), 80.0 to Color(0xFFC9A400), 100.0 to Color(0xFFF57C00)),
                        100.0,
                    )
                    Note("Dry below 30%, comfortable 30 to 60%, humid above 60%.")
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.humidity?.toDouble() }, labels, line, "%", fixedMin = 0.0, fixedMax = 100.0, initial = nowAt)
                    Note("High humidity makes heat feel worse, because sweat dries slowly.")
                }
            }
            DetailKind.HEAT -> {
                val heat = Heat.index(c.temperature.toDouble(), c.humidity)
                Section {
                    if (heat == null) {
                        Big("${c.feelsLike}°", "Feels like")
                        Note("The heat index only applies once it is about 27 °C or hotter. Right now it is cooler than that.")
                    } else {
                        Big("%.0f°".format(heat), Heat.label(heat))
                        ScaleBand(
                            heat,
                            listOf(
                                27.0 to Color(0xFF2E9E4F), 32.0 to Color(0xFFC9A400), 41.0 to Color(0xFFF57C00),
                                54.0 to Color(0xFFD32F2F), 60.0 to Color(0xFF7B1F2E),
                            ),
                            60.0, min = 24.0,
                        )
                        Note("Caution from 27°, extreme caution from 32°, danger from 41°, extreme danger from 54°.")
                    }
                }
                Section(view.tab.label) {
                    LineChart(
                        hours.map { Heat.index(it.temperature.toDouble(), it.humidity ?: c.humidity) ?: it.temperature.toDouble() },
                        labels, Color(0xFFD84315), "°", initial = nowAt,
                    )
                    Note("Combines temperature and humidity. Where it is cooler than 27 °C the plain temperature is shown.")
                }
            }
            DetailKind.WIND -> {
                Section {
                    Big("${c.windKmh} km/h", WeatherText.beaufort(c.windKmh.toDouble()))
                    c.windFrom?.let { Text("From ${Geo.cardinal(it.toDouble())} ($it°)", style = MaterialTheme.typography.titleMedium) }
                    c.gustKmh?.let { Text("Gusts up to $it km/h") }
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.windKmh?.toDouble() }, labels, line, " km/h", second = hours.map { it.gustKmh?.toDouble() }, secondName = "gusts", fixedMin = 0.0, initial = nowAt)
                    Note("Solid line: wind speed. Lighter line: gusts.")
                    val picks = hours.filterIndexed { i, _ -> i % 4 == 0 }
                    if (picks.any { it.windFrom != null }) {
                        DirectionRow(picks.map { it.windFrom }, picks.map { WeatherText.hour(it.time) }, line)
                        Note("Arrows point the way the wind is blowing to.")
                    }
                }
            }
            DetailKind.PRESSURE -> {
                Section {
                    Big(c.pressureHpa?.let { "$it hPa" } ?: "–", WeatherText.pressureTrend(o.hours))
                    Note("Trend over the next six hours. Average sea level pressure is about 1013 hPa.")
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.pressureHpa?.toDouble() }, labels, line, " hPa", initial = nowAt)
                    Note("Falling pressure often means rain or storms are on the way. Rising pressure means it is clearing.")
                }
            }
            DetailKind.CLOUD -> {
                Section {
                    Big(c.cloudPercent?.let { "$it%" } ?: "–", c.cloudPercent?.let { if (it < 20) "Clear" else if (it < 60) "Partly cloudy" else if (it < 90) "Mostly cloudy" else "Overcast" })
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.cloudPercent?.toDouble() }, labels, line, "%", fixedMin = 0.0, fixedMax = 100.0, initial = nowAt)
                }
            }
            DetailKind.VISIBILITY -> {
                Section {
                    Big(c.visibilityKm?.let { if (it >= 10) "${it.toInt()} km" else "%.1f km".format(it) } ?: "–", c.visibilityKm?.let { WeatherText.visibilityLabel(it) })
                    Note("Under 4 km usually means haze or smoke. Under 1 km is fog.")
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.visibilityKm }, labels, line, " km", fixedMin = 0.0, decimals = 1, initial = nowAt)
                }
            }
            DetailKind.UV -> {
                val uv = c.uvIndex
                Section {
                    Big(uv?.let { "%.0f".format(it) } ?: "–", uv?.let { WeatherText.uvLabel(it) })
                    uv?.let { ScaleBand(it, uvBands, 12.0) }
                    (today?.uvMax ?: dayHours.mapNotNull { it.uvIndex }.maxOrNull())?.let { Text("Highest on ${view.tab.label.lowercase()}: %.0f (%s)".format(it, WeatherText.uvLabel(it))) }
                    Note(
                        when {
                            (today?.uvMax ?: uv ?: 0.0) >= 8 -> "Very strong sun. Avoid midday sun, cover up and use sunscreen."
                            (today?.uvMax ?: uv ?: 0.0) >= 6 -> "Strong sun. Limit time outside around midday and use sunscreen."
                            (today?.uvMax ?: uv ?: 0.0) >= 3 -> "Sunscreen and a hat are a good idea if you are out for long."
                            else -> "Little sun protection needed."
                        },
                    )
                }
                Section(view.tab.label) {
                    LineChart(hours.map { it.uvIndex }, labels, Color(0xFFF57C00), "", fixedMin = 0.0, decimals = 0, initial = nowAt)
                }
                Section("Highest each day") {
                    BarChart(
                        o.days.map { it.uvMax ?: 0.0 }, o.days.map { WeatherText.day(it.time, now) }, decimals = 0,
                        color = { _, v -> uvBands.firstOrNull { v <= it.first }?.second ?: uvBands.last().second },
                        minTop = 11.0, initial = 0,
                    )
                }
            }
            DetailKind.RAIN -> {
                Section {
                    if (isToday) {
                        Text(WeatherText.rainSoon(o, now), style = MaterialTheme.typography.titleMedium)
                        Text("Now: ${c.rainMm} mm" + (today?.rainMm?.let { " · today so far and to come: %.1f mm".format(it) } ?: ""))
                    } else {
                        val peak = dayHours.maxByOrNull { it.rainChance }
                        Text("${view.tab.label}: %.1f mm in total".format(c.rainMm), style = MaterialTheme.typography.titleMedium)
                        peak?.let { Text("Highest chance ${it.rainChance}% around ${WeatherText.hour(it.time)}") }
                    }
                    Note("Hourly forecast, not a minute-by-minute nowcast.")
                }
                Section(view.tab.label) {
                    BarChart(
                        hours.map { it.rainMm ?: 0.0 }, labels,
                        color = { i, _ ->
                            val h = hours[i]
                            rainColour(Rain.forecastLevel(HourForecast(h.time, h.rainMm ?: 0.0, h.rainChance, h.code))) ?: rainBlue.copy(alpha = 0.4f)
                        },
                        minTop = 2.0, unit = " mm", decimals = 1, initial = nowAt,
                    )
                    Note("Bars are millimetres per hour, coloured like the route: yellow light, orange moderate, red heavy.")
                    Text("Chance of rain", style = MaterialTheme.typography.labelLarge)
                    LineChart(hours.map { it.rainChance.toDouble() }, labels, rainBlue, "%", fixedMin = 0.0, fixedMax = 100.0, height = 100.dp, initial = nowAt)
                }
                Section("This week") {
                    BarChart(o.days.map { it.rainMm ?: 0.0 }, o.days.map { WeatherText.day(it.time, now) }, { _, _ -> rainBlue }, minTop = 5.0, unit = " mm", decimals = 1, initial = 0)
                    Note("Total millimetres per day.")
                }
            }
            DetailKind.AIR -> {
                val air = if (isToday) o.air else AirQuality.forDay(view.air)
                if (air == null) Section { Text("No air quality data yet. It loads with the weather when you are online.") } else {
                    Section {
                        Big("${air.aqi}", air.label, aqiColour(air.level))
                        ScaleBand(air.aqi.toDouble(), aqiBands, 300.0)
                        Note(air.advice)
                    }
                    if (view.airPlot.size > 1) Section(view.tab.label) {
                        LineChart(view.airPlot.map { it.aqi.toDouble() }, view.airPlot.map { hourLabel(it.time) }, aqiColour(air.level), "", fixedMin = 0.0, initial = if (isToday) closestIndex(view.airPlot.map { it.time }, now) else null)
                    }
                    if (air.hasPollutants) Section(if (isToday) "Pollutants against the WHO 24 hour guideline" else "${view.tab.label}: average pollutants against the WHO 24 hour guideline") {
                        listOf(
                            Triple("PM2.5", air.pm25, 15.0), Triple("PM10", air.pm10, 45.0), Triple("Ozone (8 h)", air.ozone, 100.0),
                            Triple("Nitrogen dioxide", air.no2, 25.0), Triple("Sulphur dioxide", air.so2, 40.0), Triple("Carbon monoxide", air.co, 4000.0),
                        ).forEach { (name, value, guide) -> PollutantRow(name, value, guide) }
                        Note("The marker is the guideline. Bars past it mean higher than the WHO recommends.")
                    } else Note("Pollutant levels for this day load with the next weather refresh while you are online.")
                    Note("US AQI scale, from a satellite-based model (CAMS via Open-Meteo), not a ground station. Malaysia's official API reading can differ.")
                }
            }
            DetailKind.SUN -> {
                val rise = today?.sunrise
                val set = today?.sunset
                Section {
                    if (rise == null || set == null) Text("No sunrise data yet.") else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            DetailStat("Sunrise", WeatherText.hour(rise), Glyph.SUNRISE)
                            DetailStat("Sunset", WeatherText.hour(set), Glyph.SUNSET)
                            DetailStat("Daylight", WeatherText.duration(set - rise), Glyph.SUN)
                        }
                        SunArc(Sun.progress(rise, set, now), Color(0xFFF9A825))
                        Text(
                            "Golden hour ${WeatherText.hour(rise)}–${WeatherText.hour(rise + 3600)} and ${WeatherText.hour(set - 3600)}–${WeatherText.hour(set)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Section("This week") {
                    o.days.forEach { d ->
                        val r = d.sunrise
                        val s = d.sunset
                        if (r != null && s != null) {
                            Row(Modifier.fillMaxWidth()) {
                                Text(WeatherText.day(d.time, now), Modifier.weight(1f))
                                Text("${WeatherText.hour(r)} – ${WeatherText.hour(s)}", Modifier.width(120.dp))
                                Text(WeatherText.duration(s - r), Modifier.width(84.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            DetailKind.MOON -> {
                val moon = Moon.at(now)
                Section {
                    Big("${(moon.illumination * 100).toInt()}%", moon.name)
                    Text("%.1f days into the cycle".format(moon.ageDays))
                    Moon.next(now, true)?.let { Text("Next full moon: ${dateText(it)}") }
                    Moon.next(now, false)?.let { Text("Next new moon: ${dateText(it)}") }
                }
                Section("Next 30 days") {
                    val days = (0..30).map { Moon.at(now + it * 86400L).illumination * 100 }
                    LineChart(days, days.indices.map { if (it == 0) "Today" else "+${it}d" }, line, "%", fixedMin = 0.0, fixedMax = 100.0, initial = 0)
                    Note("How much of the moon is lit, day by day. Peaks are full moons, dips are new moons.")
                }
            }
        }
    }
}

@Composable
private fun PollutantRow(name: String, value: Double, guideline: Double) {
    val ratio = value / guideline
    val colour = if (ratio < 1) Color(0xFF2E9E4F) else if (ratio < 2) Color(0xFFF57C00) else Color(0xFFD32F2F)
    val track = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text("%.0f µg/m³ · %.1f×".format(value, ratio), style = MaterialTheme.typography.bodySmall)
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            drawRect(track, Offset.Zero, Size(size.width, size.height))
            drawRect(colour, Offset.Zero, Size(size.width * (ratio / 3).coerceIn(0.0, 1.0).toFloat(), size.height))
            drawRect(Color(0xFF424242), Offset(size.width / 3, 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

@Composable
private fun DetailStat(name: String, value: String, glyph: Glyph) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        GlyphIcon(glyph, size = 22.dp)
        Text(value, style = MaterialTheme.typography.titleSmall)
        Text(name, style = MaterialTheme.typography.labelSmall)
    }
}
