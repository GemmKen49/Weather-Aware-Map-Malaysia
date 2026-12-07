package com.personal.rainroute.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.personal.rainroute.core.DayTab
import com.personal.rainroute.core.DayWeather
import com.personal.rainroute.core.Days
import com.personal.rainroute.core.HourAqi
import com.personal.rainroute.core.HourWeather
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.Overview
import com.personal.rainroute.core.Warning
import com.personal.rainroute.core.WeatherText

/** The hours the day picker is showing: one day, midnight to midnight, plus the tabs to move between days. */
/** [hours] and [air] are the day itself; [plot] and [airPlot] also carry the next day's midnight, so graphs can run to 24:00. */
internal class DayView(
    val tabs: List<DayTab>, val tab: DayTab,
    val hours: List<HourWeather>, val plot: List<HourWeather>,
    val air: List<HourAqi>, val airPlot: List<HourAqi>,
)

/** Only days that have data appear as tabs. The air quality page uses the days its own data covers. */
internal fun dayView(o: Overview, offset: Int, airTabs: Boolean = false): DayView {
    val now = System.currentTimeMillis() / 1000
    val all = o.allHours.ifEmpty { o.hours }
    val airAll = o.air?.let { it.all.ifEmpty { it.hourly } }.orEmpty()
    val tabs = if (airTabs) Days.tabsFor(airAll.map { it.time }, now) else Days.tabs(all, now)
    val tab = tabs.firstOrNull { it.offset == offset } ?: tabs.firstOrNull { it.offset == 0 } ?: tabs.firstOrNull() ?: DayTab(0, "Today", Days.startOf(now))
    return DayView(
        tabs, tab, Days.hoursOn(all, tab.start), Days.hoursWithEnd(all, tab.start),
        Days.airOn(airAll, tab.start), Days.airWithEnd(airAll, tab.start),
    )
}

@Composable
internal fun DayTabs(tabs: List<DayTab>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tabs.forEach { t -> FilterChip(selected = t.offset == selected, onClick = { onSelect(t.offset) }, label = { Text(t.label) }) }
    }
}

/** How solid cards are, 0 to 1. The weather page sets it from Settings; everywhere else cards stay solid. */
internal val LocalCardOpacity = compositionLocalOf { 1f }

@Composable
internal fun cardColours(base: Color = MaterialTheme.colorScheme.surfaceContainerHighest) =
    CardDefaults.cardColors(containerColor = base.copy(alpha = LocalCardOpacity.current))

@Composable
internal fun cardElevation() = CardDefaults.cardElevation(if (LocalCardOpacity.current < 1f) 0.dp else 1.dp)

@Composable
internal fun Section(
    title: String? = null,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = cardColours(), elevation = cardElevation()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            title?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    glyph?.let { g -> GlyphIcon(g, size = 18.dp, tint = MaterialTheme.colorScheme.primary) }
                    Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            content()
        }
    }
}

@Composable
private fun Hero(o: Overview, onOpen: (DetailKind) -> Unit) {
    val c = o.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(WeatherText.icon(c.code, c.isDay), fontSize = 64.sp, lineHeight = 76.sp)
        Text("${c.temperature}°", Modifier.clickable { onOpen(DetailKind.TEMPERATURE) }, fontSize = 80.sp, lineHeight = 92.sp)
        Text(WeatherText.label(c.code), style = MaterialTheme.typography.titleLarge)
        o.days.firstOrNull()?.let { Text("High ${it.max}° · Low ${it.min}°") }
        Text(
            WeatherText.rainSoon(o, System.currentTimeMillis() / 1000),
            Modifier.padding(top = 4.dp).clickable { onOpen(DetailKind.RAIN) }, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
        Text("Tap the temperature or rain line for graphs. Hourly forecast, not a nowcast.", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
    }
    val heat = Heat.index(c.temperature.toDouble(), c.humidity)?.takeIf { it >= 27 }
    if (heat != null && heat >= 41) {
        Text("Heat index ${heat.toInt()}° (${Heat.label(heat)}). Drink water and rest in the shade.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
    }
    val today = o.days.firstOrNull()
    o.air?.let { AirCard(it, onOpen) }
    SunAndMoon(today, onOpen)
}

@Composable
private fun DetailsCard(o: Overview, open: Boolean, onToggle: () -> Unit, onOpen: (DetailKind) -> Unit) {
    val c = o.current
    val today = o.days.firstOrNull()
    val heat = Heat.index(c.temperature.toDouble(), c.humidity)?.takeIf { it >= 27 }
    Section {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlyphIcon(Glyph.GAUGE, size = 18.dp, tint = MaterialTheme.colorScheme.primary)
            Text("Details", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(if (open) "▾" else "▸", color = MaterialTheme.colorScheme.primary)
        }
        if (open) {
            Stats(
                buildList {
                    add(
                        Stat(
                            if (heat != null) "Feels like and heat index" else "Feels like", "${c.feelsLike}°", Glyph.THERMO,
                            if (heat != null) DetailKind.HEAT else DetailKind.TEMPERATURE,
                            heat?.let { "Heat index %.0f° · %s".format(it, Heat.label(it)) },
                        ),
                    )
                    add(Stat("Humidity", "${c.humidity}%", Glyph.DROP, DetailKind.HUMIDITY))
                    add(
                        Stat(
                            if (c.gustKmh != null) "Wind and gusts" else "Wind",
                            "${c.windKmh} km/h" + (c.windFrom?.let { " ${Geo.cardinal(it.toDouble())}" } ?: ""),
                            Glyph.WIND, DetailKind.WIND,
                            c.gustKmh?.let { "Gusts $it km/h" },
                        ),
                    )
                    c.pressureHpa?.let { add(Stat("Pressure", "$it hPa", Glyph.GAUGE, DetailKind.PRESSURE)) }
                    c.cloudPercent?.let { add(Stat("Cloud cover", "$it%", Glyph.CLOUD, DetailKind.CLOUD)) }
                    c.visibilityKm?.let { add(Stat("Visibility", if (it >= 10) "${it.toInt()} km" else "%.1f km".format(it), Glyph.EYE, DetailKind.VISIBILITY)) }
                    val uvNow = c.uvIndex
                    val uvMax = today?.uvMax
                    if (uvNow != null || uvMax != null) {
                        add(
                            Stat(
                                "UV now and today", uvNow?.let { "%.0f · %s".format(it, WeatherText.uvLabel(it)) } ?: "max %.0f".format(uvMax),
                                Glyph.SUN, DetailKind.UV,
                                if (uvNow != null) uvMax?.let { "Today's max %.0f · %s".format(it, WeatherText.uvLabel(it)) } else null,
                            ),
                        )
                    }
                    add(
                        Stat(
                            "Rain now and today", "${c.rainMm} mm", Glyph.RAIN, DetailKind.RAIN,
                            today?.rainMm?.let { "Today %.1f mm".format(it) },
                        ),
                    )
                },
                onOpen,
                columns = 2,
            )
        }
    }
}

@Composable
private fun SunAndMoon(today: DayWeather?, onOpen: (DetailKind) -> Unit) {
    val moon = Moon.at(System.currentTimeMillis() / 1000)
    Section("Sun and moon", glyph = Glyph.SUN) {
        Stats(
            buildList {
                today?.sunrise?.let { add(Stat("Sunrise", WeatherText.hour(it), Glyph.SUNRISE, DetailKind.SUN)) }
                today?.sunset?.let { add(Stat("Sunset", WeatherText.hour(it), Glyph.SUNSET, DetailKind.SUN)) }
                add(Stat("Moon", "${moon.name} · ${(moon.illumination * 100).toInt()}%", Glyph.MOON, DetailKind.MOON))
            },
            onOpen,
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

internal fun rainColour(level: RainLevel): Color? = when (level) {
    RainLevel.DRY -> null
    RainLevel.LIGHT -> Color(0xFFFFC107)
    RainLevel.MODERATE -> Color(0xFFFF9800)
    RainLevel.HEAVY -> Color(0xFFE53935)
}

/** One figure in a grid. With [detail] set, tapping it opens that detail's full page. */
data class Stat(val name: String, val value: String, val glyph: Glyph? = null, val detail: DetailKind? = null, val extra: String? = null)

@Composable
internal fun Stats(items: List<Stat>, onOpen: ((DetailKind) -> Unit)? = null, columns: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { stat ->
                    val open = stat.detail?.let { d -> onOpen?.let { f -> { f(d) } } }
                    Column(
                        Modifier.weight(1f).then(if (open != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = open) else Modifier).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        stat.glyph?.let { GlyphIcon(it, size = 20.dp, tint = MaterialTheme.colorScheme.primary) }
                        Text(stat.value, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                        Text(stat.name, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                        stat.extra?.let { Text(it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center) }
                    }
                }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

internal fun aqiColour(level: Int) = listOf(0xFF2E9E4F, 0xFFC9A400, 0xFFF57C00, 0xFFD32F2F, 0xFF8E24AA, 0xFF7B1F2E)[level].let { Color(it) }

@Composable
private fun AirCard(air: AirQuality, onOpen: (DetailKind) -> Unit) {
    Section("Air quality", Modifier.clip(RoundedCornerShape(24.dp)).clickable { onOpen(DetailKind.AIR) }, Glyph.AIR) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("${air.aqi}", fontSize = 44.sp, color = aqiColour(air.level))
            Column {
                Text(air.label, style = MaterialTheme.typography.titleMedium, color = aqiColour(air.level))
                Text(air.advice, style = MaterialTheme.typography.bodySmall)
            }
        }
        Stats(
            listOf(
                Stat("PM2.5", "%.0f µg/m³".format(air.pm25)),
                Stat("PM10", "%.0f µg/m³".format(air.pm10)),
                Stat("Ozone", "%.0f µg/m³".format(air.ozone)),
            ),
        )
        Text("Tap for the forecast and pollutants. US AQI scale from a satellite model, not a ground station.", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun Forecasts(o: Overview, dayOffset: Int, onDay: (Int) -> Unit) {
    val now = System.currentTimeMillis() / 1000
    val view = dayView(o, dayOffset)
    val isToday = view.tab.offset == 0
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // The highlight's clock: ticks every minute on the minute, and waits while the strip is being scrolled.
    var clock by remember { mutableStateOf(now) }
    LaunchedEffect(isToday) {
        while (isToday) {
            clock = System.currentTimeMillis() / 1000
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            while (listState.isScrollInProgress) delay(250)
        }
    }
    val nowIndex = view.hours.indexOfLast { it.time <= clock }.coerceAtLeast(0)
    val fraction = view.hours.getOrNull(nowIndex)?.let { ((clock - it.time) / 3600f).coerceIn(0f, 1f) } ?: 0f
    // Today opens with the current hour near the left, one earlier hour showing; other days open at midnight.
    fun startIndex() = if (isToday) (view.hours.indexOfLast { it.time <= System.currentTimeMillis() / 1000 } - 1).coerceAtLeast(0) else 0
    LaunchedEffect(view.tab.offset) { listState.scrollToItem(startIndex()) }
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val spacing = with(density) { 18.dp.toPx() }
    Section(view.tab.label) {
        if (view.tabs.size > 1) DayTabs(view.tabs, view.tab.offset) { picked ->
            // Tapping Today while already on Today jumps back to the current time.
            if (picked == 0 && isToday) scope.launch { listState.animateScrollToItem(startIndex()) } else onDay(picked)
        }
        LazyRow(
            state = listState,
            modifier = Modifier.clipToBounds().drawBehind {
                if (!isToday) return@drawBehind
                // A soft band at the current time: on an hour's column at :00, halfway to the next at :30.
                val visible = listState.layoutInfo.visibleItemsInfo
                val here = visible.firstOrNull { it.index == nowIndex }
                val next = visible.firstOrNull { it.index == nowIndex + 1 }
                val width: Float
                val centre: Float
                if (here != null) {
                    width = here.size.toFloat()
                    val c = here.offset + here.size / 2f
                    centre = if (next != null) c + fraction * (next.offset + next.size / 2f - c) else c + fraction * (here.size + spacing)
                } else if (next != null) {
                    width = next.size.toFloat()
                    centre = next.offset + next.size / 2f - (1f - fraction) * (next.size + spacing)
                } else return@drawBehind
                val pad = 6.dp.toPx()
                drawRoundRect(tint, Offset(centre - width / 2f - pad, 0f), Size(width + 2 * pad, size.height), CornerRadius(14.dp.toPx()))
            },
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(view.plot) { h ->
                // The last column is the next day's midnight, closing the day at 24:00.
                val nextDay = h.time >= view.tab.start + Days.DAY
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(WeatherText.hour(h.time), style = MaterialTheme.typography.labelMedium)
                    Text(if (nextDay) "Next day" else " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun WarningCard(warning: Warning, open: Boolean, onToggle: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onToggle),
        shape = RoundedCornerShape(20.dp),
        colors = cardColours(MaterialTheme.colorScheme.errorContainer),
        elevation = cardElevation(),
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
    val overview = vm.local?.value?.overview
    Box(Modifier.fillMaxSize()) {
        if (vm.settings.weatherAnimation && overview != null) {
            WeatherBackground(WeatherText.sky(overview.current.code), overview.current.isDay, Modifier.matchParentSize())
        }
        val detail = vm.detail
        CompositionLocalProvider(LocalCardOpacity provides vm.settings.cardOpacity / 100f) {
            if (detail != null && overview != null) DetailPage(detail, overview, vm.dayOffset, { vm.dayOffset = it }) { vm.detail = null } else WeatherContent(vm)
        }
    }
}

@Composable
private fun WeatherContent(vm: AppViewModel) {
    // Reload once when the first GPS fix arrives. Fresh saved data is reused.
    LaunchedEffect(vm.position != null) { vm.loadWeather() }
    val mine = vm.settings.states
    val showState = vm.expanded["met"] == true
    var locating by remember { mutableStateOf(false) }

    val local = vm.local
    Column(Modifier.fillMaxSize()) {
        // The top bar stays put while the page scrolls under it.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = LocalCardOpacity.current), shadowElevation = if (LocalCardOpacity.current < 1f) 0.dp else 4.dp) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(local?.value?.area ?: "Weather", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    local?.let {
                        Text("Updated ${clock(it.fetchedAt)}" + if (it.stale) " · saved copy" else "", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { locating = true }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GlyphIcon(Glyph.PIN, size = 14.dp, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            vm.weatherSpot?.let { "${it.name ?: "Map pin"} · %.4f, %.4f".format(it.point.lat, it.point.lon) } ?: "My location (GPS)",
                            Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
                TextButton(onClick = { vm.loadWeather(force = true) }) { Text("Refresh") }
            }
        }
        Column(
            Modifier.weight(1f).clipToBounds().verticalScroll(vm.weatherScroll).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        vm.weatherError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        vm.warnings?.let { cached ->
            val relevant = cached.value.filter { w -> w.states.any { it in mine } }
            if (relevant.isEmpty()) {
                IconLabel(Glyph.CHECK, "No MET warnings for your states" + if (cached.stale) " (saved copy)" else "")
            } else {
                relevant.forEach { w -> WarningCard(w, vm.expanded["warn:${w.title}"] == true) { vm.expanded["warn:${w.title}"] = vm.expanded["warn:${w.title}"] != true } }
            }
        }

        if (local == null) Text("No weather saved yet.") else {
            Hero(local.value.overview) { vm.detail = it }
            Forecasts(local.value.overview, vm.dayOffset) { vm.dayOffset = it }
        }

        Section {
            Text(
                (if (showState) "▾ " else "▸ ") + "MET Malaysia state forecast",
                Modifier.fillMaxWidth().clickable { vm.expanded["met"] = !showState },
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
        local?.let { DetailsCard(it.value.overview, vm.expanded["details"] == true, { vm.expanded["details"] = vm.expanded["details"] != true }) { d -> vm.detail = d } }
        Text(
            "Local weather is a model estimate from Open-Meteo. Warnings and state forecast: MET Malaysia via data.gov.my. Area names: Photon.",
            style = MaterialTheme.typography.labelSmall,
        )
        }
    }

    if (locating) WeatherLocationDialog(vm) { locating = false }
}
