package com.personal.rainroute.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.Places
import com.personal.rainroute.core.ShareLinks
import com.personal.rainroute.core.TravelMode
import com.personal.rainroute.trip.TripService

@Composable
private fun Endpoint(label: String, value: String, onMap: () -> Unit, onSaved: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onMap) { Text("Pick on map") }
            OutlinedButton(onClick = onSaved) { Text("Saved places") }
        }
    }
}

/** Route settings. "Pick on map" hides this so the map is free for a long-press. */
@Composable
fun RoutePanel(vm: AppViewModel) {
    val s = vm.settings
    val gps = vm.position
    val fromText = vm.routeFrom?.name ?: if (gps != null) "My location (GPS)" else "No GPS yet. Pick a start."
    var menu by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { vm.panel = false },
        title = { Text("Route") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Endpoint("From", fromText, { vm.startPick(Pick.FROM) }, { vm.quick = Pick.FROM })
                if (vm.routeFrom != null && gps != null) {
                    TextButton(onClick = { vm.useGpsAsStart() }) { Text("Use my GPS position") }
                }
                vm.stops.forEachIndexed { i, stop ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Stop ${i + 1}: ${stop.name}", Modifier.weight(1f))
                        TextButton(onClick = { vm.removeStop(i) }) { Text("Remove") }
                    }
                }
                Endpoint("To", vm.routeTo?.name ?: "Not chosen yet", { vm.startPick(Pick.TO) }, { vm.quick = Pick.TO })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { vm.swapEnds() }) { Text("⇅ Swap") }
                    TextButton(onClick = { vm.startPick(Pick.STOP) }, enabled = !s.useRail) { Text("+ Stop on map") }
                    TextButton(onClick = { vm.quick = Pick.STOP }, enabled = !s.useRail) { Text("+ Saved stop") }
                }

                Text("Travel by", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text("${s.mode.label} ▾") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf(TravelMode.WALK, TravelMode.CAR, TravelMode.MOTORCYCLE, TravelMode.BICYCLE).forEach { m ->
                            DropdownMenuItem(text = { Text(m.label) }, onClick = { vm.update(s.copy(mode = m)); menu = false })
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = vm.stops.isEmpty()) { vm.update(s.copy(useRail = !s.useRail)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(s.useRail, onCheckedChange = { vm.update(s.copy(useRail = it)) }, enabled = vm.stops.isEmpty())
                    Column {
                        Text("Use LRT/MRT")
                        Text(
                            when {
                                vm.stops.isNotEmpty() -> "Not available with stops"
                                s.mode == TravelMode.WALK -> "Walk to a station, ride, then walk"
                                else -> "${s.mode.label} to the nearest station, ride, then walk"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (s.mode == TravelMode.CAR || s.mode == TravelMode.MOTORCYCLE) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Avoid tolls", Modifier.weight(1f))
                        Switch(s.avoidTolls, { vm.update(s.copy(avoidTolls = it)) })
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Prefer main roads", Modifier.weight(1f))
                        Switch(s.preferMainRoads, { vm.update(s.copy(preferMainRoads = it)) })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { vm.plan() }, enabled = vm.routeTo != null && (vm.routeFrom != null || gps != null)) { Text("Route") }
        },
        dismissButton = { TextButton(onClick = { vm.panel = false }) { Text("Cancel") } },
    )
}

/** Browse saved places for the route start, destination, a stop or the weather location. */
@Composable
fun QuickPickDialog(vm: AppViewModel, slot: Pick) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { vm.quick = null },
        title = { Text("Choose ${slot.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Search saved places") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (vm.position != null && (slot == Pick.FROM || slot == Pick.WEATHER)) {
                        Text(
                            "My location (GPS)",
                            Modifier.fillMaxWidth().clickable {
                                if (slot == Pick.FROM) vm.useGpsAsStart() else vm.setWeatherSpot(null, null, null)
                                vm.cancelPick()
                            }.padding(vertical = 10.dp),
                        )
                    }
                    val list = Places.search(vm.places, query, vm.position)
                    if (list.isEmpty()) Text("No saved places match", style = MaterialTheme.typography.bodySmall)
                    list.forEach { place ->
                        val away = vm.position?.let { " · " + TripService.distanceText(Geo.distance(it, place.point)) }.orEmpty()
                        Column(Modifier.fillMaxWidth().clickable { vm.assign(slot, place.asTarget()) }.padding(vertical = 8.dp)) {
                            Text(place.name, style = MaterialTheme.typography.titleSmall)
                            Text(place.category + away, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.quick = null }) { Text("Close") } },
    )
}

@Composable
fun ShareDialog(vm: AppViewModel, target: Target) {
    val context = LocalContext.current
    fun send(text: String) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, "Share location"))
        vm.shareFor = null
    }
    val p: LatLon = target.point
    AlertDialog(
        onDismissRequest = { vm.shareFor = null },
        title = { Text("Share ${target.name}") },
        text = {
            Column {
                Text("%.6f, %.6f".format(p.lat, p.lon), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { send("${target.name}\n${ShareLinks.googleMaps(p)}") }) { Text("Google Maps link") }
                TextButton(onClick = { send("${target.name}\n${ShareLinks.openStreetMap(p)}") }) { Text("OpenStreetMap link") }
                TextButton(onClick = { send("${target.name}\n${ShareLinks.plain(p)}") }) { Text("Coordinates only") }
            }
        },
        confirmButton = { TextButton(onClick = { vm.shareFor = null }) { Text("Cancel") } },
    )
}
