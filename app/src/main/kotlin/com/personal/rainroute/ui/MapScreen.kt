package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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

/** Bottom-left distance ruler, like Organic Maps. */
@Composable
private fun ScaleBar(zoom: Double, lat: Double) {
    val perDp = Geo.metersPerDp(lat, zoom)
    if (perDp.isNaN() || perDp <= 0.0) return
    val meters = Geo.scaleStep(110.0 * perDp)
    val width = (meters / perDp).toFloat()
    Column(
        Modifier.background(Color.White.copy(alpha = 0.78f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Text(Geo.scaleLabel(meters), style = MaterialTheme.typography.labelSmall, color = Color.Black)
        Canvas(Modifier.width(width.dp).height(6.dp)) {
            val stroke = 2.dp.toPx()
            drawLine(Color.Black, Offset(0f, size.height), Offset(size.width, size.height), stroke)
            drawLine(Color.Black, Offset(0f, 0f), Offset(0f, size.height), stroke)
            drawLine(Color.Black, Offset(size.width, 0f), Offset(size.width, size.height), stroke)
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { vm.infoMinimized = !vm.infoMinimized },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(target.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(if (vm.infoMinimized) "▴ Show" else "▾ Hide", style = MaterialTheme.typography.labelMedium)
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
                    TextButton(onClick = { vm.select(null) }) { Text("Close") }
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
        } else if (!trip.active) {
            Card(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
                Column(Modifier.padding(8.dp)) {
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
                            TextButton(onClick = { vm.importText(query); query = "" }) { Text("Read link") }
                            TextButton(onClick = { query = ""; vm.searchOffline("") }) { Text("Clear") }
                        }
                    }
                    if (!vm.hasOffline(OfflineKind.MAP)) {
                        Text("No offline map yet. Import it in Settings.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // Half of the dial sinks into the bottom bar below the map.
        Box(Modifier.align(Alignment.BottomCenter)) { MiniCompass(vm.mapBearing) { vm.resetNorth = true } }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 54.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                ScaleBar(vm.mapZoom, vm.mapLat)
                Box(Modifier.weight(1f))
                Button(onClick = { vm.position?.let { vm.focus = it } }, enabled = vm.position != null) { Text("◎ Me") }
            }
            Column(
                Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val note = vm.message ?: trip.message
                if (vm.busy != null || note != null) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            vm.busy?.let {
                                Text(it)
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            vm.message?.let { Text(it, Modifier.clickable { vm.message = null }, color = MaterialTheme.colorScheme.error) }
                            trip.message?.let { Text(it, Modifier.clickable { vm.clearTripMessage() }) }
                        }
                    }
                }
                if (trip.active) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val p = trip.progress
                            if (p == null) {
                                Text("Waiting for GPS…")
                            } else {
                                Text(TripService.distanceText(p.metersToNext), style = MaterialTheme.typography.headlineMedium)
                                Text(p.nextInstruction, style = MaterialTheme.typography.titleMedium)
                                Text("${TripService.distanceText(p.remainingMeters)} left · ${(p.remainingSeconds / 60).toInt()} min")
                            }
                            if (trip.stops.isNotEmpty()) Text("Stops left: ${trip.stops.size}", style = MaterialTheme.typography.bodySmall)
                            trip.rain?.let { RainReport(it) }
                            Button(onClick = { TripService.stop(context) }) { Text("Stop trip") }
                        }
                    }
                } else {
                    val r = vm.route
                    if (r != null) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val via = if (vm.stops.isNotEmpty() && !r.rail) " via ${vm.stops.size} stop(s)" else ""
                                Text("To ${vm.routeTo?.name ?: "destination"}$via", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${r.mode.label}${if (r.rail) " + LRT/MRT" else ""} · ${TripService.distanceText(r.distanceMeters)} · about ${(r.durationSeconds / 60).toInt()} min",
                                )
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
                                    TextButton(onClick = { vm.clearRoute() }) { Text("Clear") }
                                }
                            }
                        }
                    }
                    vm.target?.let { target -> PinCard(vm, target) { saving = target } }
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
