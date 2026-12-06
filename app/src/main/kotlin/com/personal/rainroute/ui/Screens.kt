package com.personal.rainroute.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.Place
import com.personal.rainroute.core.Places
import com.personal.rainroute.data.Net
import com.personal.rainroute.data.OfflineKind
import com.personal.rainroute.trip.TripService

@Composable
private fun Chips(options: List<String>, selected: (String) -> Boolean, onClick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { FilterChip(selected = selected(it), onClick = { onClick(it) }, label = { Text(it) }) }
    }
}

@Composable
fun PlaceDialog(
    name: String,
    category: String,
    note: String,
    point: LatLon?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, LatLon) -> Unit,
) {
    var newName by remember { mutableStateOf(name) }
    var newCategory by remember { mutableStateOf(category) }
    var newNote by remember { mutableStateOf(note) }
    var location by remember { mutableStateOf(point?.let { "${it.lat}, ${it.lon}" }.orEmpty()) }
    val parsed = (LinkParser.parse(location) as? ParseResult.Found)?.location?.point

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Place") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it }, label = { Text("Name") }, singleLine = true)
                Chips(Places.CATEGORIES, { it == newCategory }, { newCategory = it })
                OutlinedTextField(location, { location = it }, label = { Text("Coordinates or full map link") }, maxLines = 3)
                if (parsed == null) Text("Enter valid coordinates", color = MaterialTheme.colorScheme.error)
                OutlinedTextField(newNote, { newNote = it }, label = { Text("Note, e.g. parking floor") })
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let { onSave(newName, newCategory, newNote, it) } }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun PlacesScreen(vm: AppViewModel) {
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Place?>(null) }
    var deleting by remember { mutableStateOf<Place?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportPlaces) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importPlaces) }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query, { query = it }, label = { Text("Search my places") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { adding = true }) { Text("Add") }
            OutlinedButton(onClick = { export.launch("rainroute-places.json") }) { Text("Back up") }
            OutlinedButton(onClick = { import.launch(arrayOf("*/*")) }) { Text("Restore") }
        }
        vm.message?.let { Text(it) }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Places.search(vm.places, query, vm.position), key = { it.id }) { place ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(place.name, style = MaterialTheme.typography.titleMedium)
                        val away = vm.position?.let { " · " + TripService.distanceText(com.personal.rainroute.core.Geo.distance(it, place.point)) }.orEmpty()
                        Text(place.category + away)
                        if (place.note.isNotEmpty()) Text(place.note, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { vm.select(Target(place.name, place.point)) }) { Text("Go") }
                            TextButton(onClick = { editing = place }) { Text("Edit") }
                            TextButton(onClick = { deleting = place }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        PlaceDialog("", "Mall", "", vm.position, { adding = false }) { n, c, note, p ->
            vm.savePlace(n, c, p, note)
            adding = false
        }
    }
    editing?.let { place ->
        PlaceDialog(place.name, place.category, place.note, place.point, { editing = null }) { n, c, note, p ->
            vm.savePlace(n, c, p, note, place.id)
            editing = null
        }
    }
    deleting?.let { place ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${place.name}?") },
            confirmButton = { TextButton(onClick = { vm.deletePlace(place); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun WeatherScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadWeather() }
    val mine = vm.settings.states
    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("My states", style = MaterialTheme.typography.titleMedium)
        Chips(MetMalaysia.PENINSULA_STATES, { it in mine }) {
            vm.update(vm.settings.copy(states = if (it in mine) mine - it else mine + it))
        }
        Button(onClick = { vm.loadWeather(force = true) }) { Text("Refresh now") }
        vm.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Text("MET Malaysia warnings", style = MaterialTheme.typography.titleLarge)
        val warnings = vm.warnings
        if (warnings == null) {
            Text("Not loaded yet")
        } else {
            Text("Updated ${clock(warnings.fetchedAt)}" + if (warnings.stale) " (offline copy)" else "", style = MaterialTheme.typography.bodySmall)
            val relevant = warnings.value.filter { w -> w.states.any { it in mine } }
            if (relevant.isEmpty()) Text("No active warnings naming your states")
            relevant.forEach { w ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(w.title, style = MaterialTheme.typography.titleMedium)
                        Text(w.text)
                        w.validTo?.let { Text("Until ${clock(it)}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }

        Text("Daily forecast", style = MaterialTheme.typography.titleLarge)
        vm.forecast?.let { f ->
            Text("Updated ${clock(f.fetchedAt)}" + if (f.stale) " (offline copy)" else "", style = MaterialTheme.typography.bodySmall)
            f.value.filter { day -> mine.any { day.place.contains(it, true) || it.contains(day.place, true) } }
                .groupBy { it.place }
                .forEach { (place, days) ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(place, style = MaterialTheme.typography.titleMedium)
                            days.take(4).forEach { d ->
                                Text("${d.date}  ${d.minTemp}–${d.maxTemp}°C", style = MaterialTheme.typography.titleSmall)
                                Text("AM ${d.morning} · PM ${d.afternoon} · Night ${d.night}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
        }
        Text("Data: MET Malaysia via data.gov.my. Route rain: Open-Meteo and RainViewer.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importOffline) }
    val s = vm.settings
    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Offline data", style = MaterialTheme.typography.titleLarge)
        vm.offlineVersion.let { _ ->
            OfflineKind.entries.forEach { kind ->
                val status = if (vm.hasOffline(kind)) "${vm.offlineSize(kind) / 1024 / 1024} MB installed" else "missing"
                Text("${kind.label}: $status")
            }
        }
        Button(onClick = { pick.launch(arrayOf("*/*")) }, enabled = vm.busy == null) { Text("Import a data file") }
        vm.busy?.let { Text(it) }
        vm.message?.let { Text(it) }
        Text("Get the files from your repo's \"offline-data\" release.", style = MaterialTheme.typography.bodySmall)

        Text("Trip", style = MaterialTheme.typography.titleLarge)
        Toggle("Rain alerts during trips (uses data)", s.rainAlerts) { vm.update(s.copy(rainAlerts = it)) }
        Text("Check every")
        Chips(listOf("5", "10", "15", "30").map { "$it min" }, { it == "${s.checkMinutes} min" }) {
            vm.update(s.copy(checkMinutes = it.substringBefore(' ').toInt()))
        }
        Toggle("Voice guidance", s.voice) { vm.update(s.copy(voice = it)) }
        Toggle("Avoid tolls (car and motorcycle)", s.avoidTolls) { vm.update(s.copy(avoidTolls = it)) }
        Toggle("Radar layer on map (uses data)", s.radarOverlay) { vm.update(s.copy(radarOverlay = it)) }
        Text("Weather data downloaded this session: ${Net.received.get() / 1024} KB (map radar layer not counted)", style = MaterialTheme.typography.bodySmall)
    }
}
