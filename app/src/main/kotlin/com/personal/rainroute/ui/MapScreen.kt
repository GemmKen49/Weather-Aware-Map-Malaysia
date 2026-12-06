package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.PlaceSearch
import com.personal.rainroute.core.Places
import com.personal.rainroute.data.OfflineKind
import com.personal.rainroute.data.RouteRain
import com.personal.rainroute.trip.Trip
import com.personal.rainroute.trip.TripService
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun clock(epochSeconds: Long): String =
    DateTimeFormatter.ofPattern("d MMM HH:mm").withZone(ZoneId.of("Asia/Kuala_Lumpur")).format(Instant.ofEpochSecond(epochSeconds))

@Composable
private fun RainReport(rain: RouteRain) {
    Text(rain.summary, style = MaterialTheme.typography.titleSmall)
    Text(
        (listOf("Checked ${clock(rain.checkedAt)}") + rain.problems).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
    )
    Text("Route colour: yellow light rain, orange moderate, red heavy", style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun SearchRow(name: String, detail: String, point: LatLon, me: LatLon?, onClick: () -> Unit) {
    val away = me?.let { TripService.distanceText(Geo.distance(it, point)) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(name)
        Text(listOfNotNull(away, detail.ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    }
}

/** Vertical distance ruler on the right edge, like Organic Maps but upright. Labels sit left of the bar. */
@Composable
private fun ScaleBar(zoom: Double, lat: Double) {
    val perDp = Geo.metersPerDp(lat, zoom)
    if (perDp.isNaN() || perDp <= 0.0) return
    val meters = Geo.scaleStep(180.0 * perDp)
    val bar = (meters / perDp).toFloat().dp
    val label = 16.dp
    Row(
        Modifier.background(Color.White.copy(alpha = 0.78f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Five labels, top to bottom: full, three quarters, half, a quarter, zero. Each is centred on its tick.
        Column(Modifier.height(bar + label), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.SpaceBetween) {
            listOf(1.0, 0.75, 0.5, 0.25, 0.0).forEach { f ->
                Box(Modifier.height(label), contentAlignment = Alignment.Center) {
                    Text(Geo.scaleLabel(meters * f), style = MaterialTheme.typography.labelSmall, color = Color.Black, textAlign = TextAlign.End)
                }
            }
        }
        Canvas(Modifier.padding(start = 3.dp).width(8.dp).height(bar + label)) {
            val stroke = 2.dp.toPx()
            val pad = label.toPx() / 2
            val x = size.width - stroke / 2
            drawLine(Color.Black, Offset(x, pad), Offset(x, size.height - pad), stroke)
            for (i in 0..4) {
                val y = pad + (size.height - 2 * pad) * i / 4f
                val len = if (i % 2 == 0) size.width else size.width * 0.55f
                drawLine(Color.Black, Offset(size.width - len, y), Offset(size.width, y), stroke)
            }
        }
    }
}

/** Shown while the route dialog is tucked away so the map can be used to choose a spot. */
@Composable
private fun PickBanner(vm: AppViewModel, slot: Pick, modifier: Modifier) {
    Card(modifier.fillMaxWidth().padding(8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Hold on the map to choose ${slot.label}", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.quick = slot }) { Text("Saved places") }
                TextButton(onClick = { vm.cancelPick() }) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun PinCard(vm: AppViewModel, target: Target, onSave: () -> Unit) {
    val isWeather = vm.isWeatherSpot(target)
    val tight = PaddingValues(horizontal = 8.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                target.name,
                Modifier.weight(1f).clickable { vm.infoMinimized = !vm.infoMinimized },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
            TextButton(onClick = { vm.infoMinimized = !vm.infoMinimized }, contentPadding = tight) {
                Text(if (vm.infoMinimized) "▴ Show" else "▾ Hide")
            }
            TextButton(onClick = { vm.select(null) }, contentPadding = tight) { Text("Close") }
        }
        if (!vm.infoMinimized) {
            Text("%.6f, %.6f".format(target.point.lat, target.point.lon), style = MaterialTheme.typography.bodySmall)
            if (target.approximate) {
                Text("Approximate position. Check the pin.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (isWeather) Text("Weather location", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (target.placeId != null) Text("Saved place · ${target.category.orEmpty()}", style = MaterialTheme.typography.bodySmall)
            if (target.note.isNotBlank()) Text(target.note, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { vm.openRoute(target) }) { Text("Route") }
                OutlinedButton(onClick = { vm.shareFor = target }) { Text("Share") }
                if (target.placeId == null) OutlinedButton(onClick = onSave) { Text("Save") }
                if (isWeather) {
                    OutlinedButton(onClick = { vm.setWeatherSpot(null, null, null) }) { Text("Remove weather pin") }
                } else {
                    OutlinedButton(onClick = { vm.weatherHere(target) }) { Text("Weather here") }
                }
            }
        }
    }
}

@Composable
fun MapScreen(vm: AppViewModel, onStartTrip: () -> Unit) {
    val trip by Trip.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf<Target?>(null) }
    val slot = vm.picking
    val routing = trip.active || vm.route != null
    val tight = PaddingValues(horizontal = 8.dp)

    Box(Modifier.fillMaxSize()) {
        OfflineMap(
            vm,
            route = if (trip.active) trip.route else vm.route,
            rain = if (trip.active) trip.rain else vm.routeRain,
            me = if (trip.active) trip.position ?: vm.position else vm.position,
            follow = trip.active,
            modifier = Modifier.fillMaxSize(),
        )

        if (slot != null) {
            PickBanner(vm, slot, Modifier.align(Alignment.TopCenter))
        } else if (!routing) {
            if (!vm.searchOpen) {
                Button(onClick = { vm.searchOpen = true }, Modifier.align(Alignment.TopStart).padding(8.dp)) { Text("🔍 Search") }
            } else {
                Card(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
                    Column(Modifier.padding(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { vm.searchOpen = false }, contentPadding = tight) { Text("▴ Minimize") }
                        }
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; vm.searchOffline(it) },
                            label = { Text("Search a place, or paste a link") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 3,
                        )
                        if (query.isNotBlank()) {
                            fun choose(name: String, point: LatLon) {
                                vm.select(Target(name, point))
                                query = ""
                                vm.searchOffline("")
                            }
                            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                                Places.search(vm.places, query, vm.position).take(5).forEach { p ->
                                    SearchRow("★ ${p.name}", p.category, p.point, vm.position) {
                                        vm.select(p.asTarget())
                                        query = ""
                                        vm.searchOffline("")
                                    }
                                }
                                vm.offlineHits.forEach { h ->
                                    SearchRow(h.name, h.detail, h.point, vm.position) { choose(h.name, h.point) }
                                }
                                vm.onlineHits?.forEach { h ->
                                    SearchRow("🌐 ${h.name}", h.detail, h.point, vm.position) { choose(h.name, h.point) }
                                }
                            }
                            vm.searchNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (!vm.hasOffline(OfflineKind.SEARCH)) {
                                Text("No offline search index yet.", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton(
                                    onClick = { vm.searchOnline(query) },
                                    enabled = query.trim().length >= PlaceSearch.MIN_QUERY && "://" !in query,
                                ) { Text("Search online") }
                                TextButton(onClick = { vm.importText(query); query = ""; vm.searchOpen = false }) { Text("Read link") }
                                TextButton(onClick = { query = ""; vm.searchOffline("") }) { Text("Clear") }
                            }
                        }
                        if (!vm.hasOffline(OfflineKind.MAP)) {
                            Text("No offline map yet. Import it in Settings.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Scale bar: right edge, vertically centred. Hidden while routing to keep the map clear.
        if (!routing && slot == null) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) { ScaleBar(vm.mapZoom, vm.mapLat) }
        }

        // Compass on top of whatever panel is showing; the panel sits directly on the bottom bar.
        val note = vm.message ?: trip.message
        val sections = ArrayList<@Composable () -> Unit>()
        if (vm.busy != null || note != null) sections.add {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.busy?.let {
                    Text(it)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                vm.message?.let { Text(it, Modifier.clickable { vm.message = null }, color = MaterialTheme.colorScheme.error) }
                trip.message?.let { Text(it, Modifier.clickable { vm.clearTripMessage() }) }
            }
        }
        if (trip.active) {
            sections.add {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val p = trip.progress
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (vm.routeMinimized && p != null) "${TripService.distanceText(p.metersToNext)} · ${p.nextInstruction}" else "Trip",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                        )
                        TextButton(onClick = { vm.routeMinimized = !vm.routeMinimized }, contentPadding = tight) {
                            Text(if (vm.routeMinimized) "▴ Show" else "▾ Hide")
                        }
                        TextButton(onClick = { TripService.stop(context) }, contentPadding = tight) { Text("Stop trip") }
                    }
                    if (!vm.routeMinimized) {
                        if (p == null) {
                            Text("Waiting for GPS…")
                        } else {
                            Text(TripService.distanceText(p.metersToNext), style = MaterialTheme.typography.headlineMedium)
                            Text(p.nextInstruction, style = MaterialTheme.typography.titleMedium)
                            Text("${TripService.distanceText(p.remainingMeters)} left · ${(p.remainingSeconds / 60).toInt()} min")
                        }
                        if (trip.stops.isNotEmpty()) Text("Stops left: ${trip.stops.size}", style = MaterialTheme.typography.bodySmall)
                        trip.rain?.let { RainReport(it) }
                    }
                }
            }
        } else {
            val r = vm.route
            if (r != null) sections.add {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val via = if (vm.stops.isNotEmpty() && !r.rail) " via ${vm.stops.size} stop(s)" else ""
                    val summary = "${TripService.distanceText(r.distanceMeters)} · about ${(r.durationSeconds / 60).toInt()} min"
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (vm.routeMinimized) "To ${vm.routeTo?.name ?: "destination"} · $summary" else "To ${vm.routeTo?.name ?: "destination"}$via",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = if (vm.routeMinimized) 1 else 2,
                        )
                        TextButton(onClick = { vm.routeMinimized = !vm.routeMinimized }, contentPadding = tight) {
                            Text(if (vm.routeMinimized) "▴ Show" else "▾ Hide")
                        }
                        TextButton(onClick = { vm.clearRoute() }, contentPadding = tight) { Text("Clear") }
                    }
                    if (!vm.routeMinimized) {
                        Text("${r.mode.label}${if (r.rail) " + LRT/MRT" else ""} · $summary")
                        if (r.rail) {
                            r.maneuvers.filter { it.instruction.startsWith("Board") || it.instruction.startsWith("Get off") }
                                .forEach { Text(it.instruction, style = MaterialTheme.typography.bodySmall) }
                            Text("Times are estimates. Service hours are not checked.", style = MaterialTheme.typography.bodySmall)
                        }
                        vm.routeRain?.let { RainReport(it) }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = onStartTrip) { Text("Start trip") }
                            OutlinedButton(onClick = { vm.checkRain() }, enabled = vm.busy == null) { Text("Check rain") }
                            OutlinedButton(onClick = { vm.panel = true }) { Text("Edit route") }
                        }
                    }
                }
            }
            if (!routing) vm.target?.let { target -> sections.add { PinCard(vm, target) { saving = target } } }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Box(Modifier.fillMaxWidth()) {
                if (!routing && slot == null) {
                    Button(
                        onClick = { vm.position?.let { vm.focus = it } },
                        enabled = vm.position != null,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp),
                    ) { Text("◎ Me") }
                }
                Box(Modifier.align(Alignment.BottomCenter)) { MiniCompass(vm.mapBearing) { vm.resetNorth = true } }
            }
            if (sections.isNotEmpty()) {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    tonalElevation = 3.dp,
                    shadowElevation = 4.dp,
                ) {
                    Column(
                        Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sections.forEachIndexed { i, section ->
                            if (i > 0) HorizontalDivider()
                            section()
                        }
                    }
                }
            }
        }
    }

    saving?.let { target ->
        PlaceDialog(target.name, "Mall", target.note, target.point, onDismiss = { saving = null }) { name, category, note, point ->
            vm.savePlace(name, category, point, note)
            saving = null
            vm.select(null)
        }
    }
}
