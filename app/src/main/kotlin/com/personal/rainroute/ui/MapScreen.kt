package com.personal.rainroute.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.PlaceSearch
import com.personal.rainroute.core.Places
import com.personal.rainroute.core.TravelMode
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
}

@Composable
private fun SearchRow(name: String, detail: String, point: LatLon, me: LatLon?, onClick: () -> Unit) {
    val away = me?.let { TripService.distanceText(Geo.distance(it, point)) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(name)
        Text(listOfNotNull(away, detail.ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun MapScreen(vm: AppViewModel, onStartTrip: () -> Unit) {
    val trip by Trip.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        OfflineMap(
            vm,
            route = if (trip.active) trip.route else vm.route,
            me = if (trip.active) trip.position ?: vm.position else vm.position,
            follow = trip.active,
            modifier = Modifier.fillMaxSize(),
        )

        if (!trip.active) {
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
                                SearchRow("★ ${p.name}", p.category, p.point, vm.position) { choose(p.name, p.point) }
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

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.End) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MiniCompass(vm.mapBearing) { vm.resetNorth = true }
                Button(onClick = { vm.update(vm.settings.copy(radarOverlay = !vm.settings.radarOverlay)) }) {
                    Text(if (vm.settings.radarOverlay) "Radar on" else "Radar off")
                }
                Button(onClick = { vm.position?.let { vm.focus = it } }, enabled = vm.position != null) { Text("◎ Me") }
            }
            val target = vm.target
            if (trip.active || target != null || vm.busy != null || vm.message != null || trip.message != null) {
                Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        vm.busy?.let {
                            Text(it)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        vm.message?.let { Text(it, Modifier.clickable { vm.message = null }, color = MaterialTheme.colorScheme.error) }
                        trip.message?.let { Text(it, Modifier.clickable { vm.clearTripMessage() }) }
                        if (trip.active) {
                            val p = trip.progress
                            if (p == null) {
                                Text("Waiting for GPS…")
                            } else {
                                Text(TripService.distanceText(p.metersToNext), style = MaterialTheme.typography.headlineMedium)
                                Text(p.nextInstruction, style = MaterialTheme.typography.titleMedium)
                                Text("${TripService.distanceText(p.remainingMeters)} left · ${(p.remainingSeconds / 60).toInt()} min")
                            }
                            trip.rain?.let { RainReport(it) }
                            Button(onClick = { TripService.stop(context) }) { Text("Stop trip") }
                        } else if (target != null) {
                            Text(target.name, style = MaterialTheme.typography.titleMedium)
                            Text("%.6f, %.6f".format(target.point.lat, target.point.lon), style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TravelMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = vm.settings.mode == mode,
                                        onClick = { vm.update(vm.settings.copy(mode = mode)); vm.select(target) },
                                        label = { Text(mode.label) },
                                    )
                                }
                            }
                            vm.customStart?.let { start ->
                                TextButton(onClick = { vm.customStart = null }) { Text("From: ${start.name} (tap to use GPS)") }
                            }
                            vm.route?.let { r ->
                                Text("${TripService.distanceText(r.distanceMeters)} · about ${(r.durationSeconds / 60).toInt()} min")
                                if (r.mode == TravelMode.RAIL) {
                                    r.maneuvers.filter { it.instruction.startsWith("Board") || it.instruction.startsWith("Get off") }
                                        .forEach { Text(it.instruction, style = MaterialTheme.typography.bodySmall) }
                                    Text("Times are estimates. Service hours are not checked.", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            vm.routeRain?.let { RainReport(it) }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (vm.route == null) {
                                    Button(onClick = { vm.plan() }, enabled = vm.busy == null) { Text("Route") }
                                } else {
                                    Button(onClick = onStartTrip) { Text("Start trip") }
                                    OutlinedButton(onClick = { vm.checkRain() }, enabled = vm.busy == null) { Text("Check rain") }
                                }
                                OutlinedButton(onClick = { saving = true }) { Text("Save") }
                                OutlinedButton(onClick = { vm.customStart = target; vm.select(null) }) { Text("Start here") }
                                TextButton(onClick = { vm.select(null) }) { Text("Close") }
                            }
                        }
                    }
                }
            }
        }
    }

    val target = vm.target
    if (saving && target != null) {
        PlaceDialog(target.name, "Mall", "", target.point, onDismiss = { saving = false }) { name, category, note, point ->
            vm.savePlace(name, category, point, note)
            saving = false
        }
    }
}
