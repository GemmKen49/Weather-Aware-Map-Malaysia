package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import com.personal.rainroute.core.WidgetGraph
import com.personal.rainroute.data.WidgetTextSize
import com.personal.rainroute.data.WidgetTheme
import com.personal.rainroute.data.WidgetStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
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
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.heightIn
import com.personal.rainroute.core.MetMalaysia
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.dp
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.Place
import com.personal.rainroute.core.Places
import com.personal.rainroute.data.Net
import com.personal.rainroute.data.OfflineKind
import com.personal.rainroute.trip.TripService

@Composable
fun Chips(options: List<String>, selected: (String) -> Boolean, onClick: (String) -> Unit) {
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
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Place?>(null) }
    var deleting by remember { mutableStateOf<Place?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportPlaces) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importPlaces) }

    val tracksMode = vm.expanded["places:tracks"] == true
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tracksMode) OutlinedButton(onClick = { vm.expanded["places:tracks"] = false }) { Text("Places") }
            else Button(onClick = {}) { Text("Places") }
            if (tracksMode) Button(onClick = {}) { Text("Tracks (${vm.tracks.size})") }
            else OutlinedButton(onClick = { vm.expanded["places:tracks"] = true; vm.refreshTracks() }) { Text("Tracks (${vm.tracks.size})") }
        }
        if (tracksMode) {
            TracksList(vm)
            return@Column
        }
        OutlinedTextField(vm.placesQuery, { vm.placesQuery = it }, label = { Text("Search my places") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { adding = true }) { Text("Add") }
            OutlinedButton(onClick = { export.launch("rainroute-places.json") }) { Text("Back up") }
            OutlinedButton(onClick = { import.launch(arrayOf("*/*")) }) { Text("Restore") }
        }
        vm.message?.let { Text(it) }
        LazyColumn(state = vm.placesList, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Places.search(vm.places, vm.placesQuery, vm.position), key = { it.id }) { place ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(place.name, style = MaterialTheme.typography.titleMedium)
                        val away = vm.position?.let { " · " + TripService.distanceText(com.personal.rainroute.core.Geo.distance(it, place.point)) }.orEmpty()
                        Text(place.category + away)
                        if (place.note.isNotEmpty()) Text(place.note, style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { vm.select(place.asTarget()) }) { Text("Go") }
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
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

/** A collapsible group of settings, so the long list stays short until you open what you need. */
@Composable
private fun Group(vm: AppViewModel, title: String, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val open = vm.expanded["settings:$title"] ?: startOpen
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.expanded["settings:$title"] = !open }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (open) "▾" else "▸", style = MaterialTheme.typography.titleMedium)
            }
            if (open) {
                content()
                Box(Modifier.padding(bottom = 6.dp))
            }
        }
    }
}

@Composable
private fun StatesDialog(vm: AppViewModel, onDone: () -> Unit) {
    val mine = vm.settings.states
    AlertDialog(
        onDismissRequest = onDone,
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
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
    )
}

/** A label with a drop down list to pick one of [options]. */
@Composable
private fun Dropdown(label: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }) { Text("$selected  ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onSelect(option); open = false })
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importOffline) }
    val s = vm.settings
    Column(Modifier.fillMaxSize().verticalScroll(vm.settingsScroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Group(vm, "Navigation", startOpen = true) {
            Toggle("Avoid tolls (car and motorcycle)", s.avoidTolls) { vm.update(s.copy(avoidTolls = it)) }
            Toggle("Prefer main roads, avoid narrow streets (car and motorcycle)", s.preferMainRoads) { vm.update(s.copy(preferMainRoads = it)) }
            Toggle("Voice guidance", s.voice) { vm.update(s.copy(voice = it)) }
            Toggle("Radar layer on map (uses data)", s.radarOverlay) { vm.update(s.copy(radarOverlay = it)) }
            Toggle("Show speed limits on trips (online, a few KB)", s.speedLimits) { vm.update(s.copy(speedLimits = it)) }
            Text("Map colours: orange roads are expressways, yellow main roads, white local streets.", style = MaterialTheme.typography.bodySmall)
        }

        Group(vm, "Alerts") {
            Toggle("Rain alerts during trips (uses data)", s.rainAlerts) { vm.update(s.copy(rainAlerts = it)) }
            Dropdown("Check every", listOf("5", "10", "15", "30").map { "$it min" }, "${s.checkMinutes} min") {
                vm.update(s.copy(checkMinutes = it.substringBefore(' ').toInt()))
            }
            Toggle("Haze alerts (air quality above 100)", s.hazeAlerts) { vm.update(s.copy(hazeAlerts = it)) }
            Toggle("MET Malaysia warnings for your states (hourly, also outside trips)", s.warningAlerts) { vm.update(s.copy(warningAlerts = it)) }
            Toggle("Rain chance alerts (weather location)", s.rainChanceAlerts) { vm.update(s.copy(rainChanceAlerts = it)) }
            if (s.rainChanceAlerts) {
                Dropdown("Alert when the chance reaches", listOf(30, 40, 50, 60, 70, 80, 90).map { "$it%" }, "${s.rainChanceThreshold}%") {
                    vm.update(s.copy(rainChanceThreshold = it.removeSuffix("%").toInt()))
                }
                Text("Looks at the next 3 hours whenever the weather refreshes (opening the app, the widget, or a trip). It alerts once, then again only after the chance has dropped below the limit.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Group(vm, "Weather page") {
            Toggle("Animation behind the weather page", s.weatherAnimation) { vm.update(s.copy(weatherAnimation = it)) }
            var opacity by remember(s.cardOpacity) { mutableStateOf(s.cardOpacity.toFloat()) }
            Label("Card opacity: ${opacity.toInt()}%")
            Slider(
                value = opacity, onValueChange = { opacity = it },
                onValueChangeFinished = { vm.update(s.copy(cardOpacity = opacity.toInt())) },
                valueRange = 0f..100f, steps = 19,
            )
            Text("0% is fully see-through, 100% is solid. The weather top bar follows it too.", style = MaterialTheme.typography.bodySmall)
            var choosingStates by remember { mutableStateOf(false) }
            OutlinedButton(onClick = { choosingStates = true }) { Text("MET warning states: ${s.states.joinToString(", ").ifEmpty { "none" }} · Change") }
            if (choosingStates) StatesDialog(vm) { choosingStates = false }
        }

        Group(vm, "Home screen widget") {
            val w = vm.widgetStyle
            WidgetPreview(w)
            Dropdown("Colours", WidgetTheme.entries.map { it.label }, w.theme.label) { pick ->
                vm.updateWidget(w.copy(theme = WidgetTheme.entries.first { it.label == pick }))
            }
            Dropdown("Text size", WidgetTextSize.entries.map { it.label }, w.textSize.label) { pick ->
                vm.updateWidget(w.copy(textSize = WidgetTextSize.entries.first { it.label == pick }))
            }
            Dropdown("Graph (tall widgets)", WidgetGraph.entries.map { it.label }, w.graph.label) { pick ->
                vm.updateWidget(w.copy(graph = WidgetGraph.entries.first { it.label == pick }))
            }
            Label("Show")
            Toggle("Place name and update time", w.showPlace) { vm.updateWidget(w.copy(showPlace = it)) }
            Toggle("Wind", w.showWind) { vm.updateWidget(w.copy(showWind = it)) }
            Toggle("Air quality", w.showAir) { vm.updateWidget(w.copy(showAir = it)) }
            Toggle("UV index", w.showUv) { vm.updateWidget(w.copy(showUv = it)) }
            Toggle("Humidity, pressure and visibility", w.showExtra) { vm.updateWidget(w.copy(showExtra = it)) }
            Toggle("Rain outlook", w.showOutlook) { vm.updateWidget(w.copy(showOutlook = it)) }
            Toggle("Next hours", w.showHours) { vm.updateWidget(w.copy(showHours = it)) }
            Toggle("Daily forecast", w.showDays) { vm.updateWidget(w.copy(showDays = it)) }
            Dropdown("Most days to show when the widget is wide", (3..7).map { "$it" }, "${w.maxDays}") { vm.updateWidget(w.copy(maxDays = it.toInt())) }
            Text(
                "Resize the widget on your home screen. Taller adds wind and air, then details, the rain outlook, the next hours and the graph. Wider shows more days.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Group(vm, "Data and storage") {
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
            Text("Weather data downloaded this session: ${Net.received.get() / 1024} KB (map radar layer not counted)", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A small stand-in for the widget, drawn with the chosen colours and sections. */
@Composable
private fun WidgetPreview(w: WidgetStyle) {
    val t = w.theme
    val f = w.textSize.factor
    val main = Color(t.text)
    val soft = Color(t.subText)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(t.top), Color(t.bottom)))).padding(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (w.showPlace) Text("Kuala Lumpur · 09:12", color = soft, fontSize = (12 * f).sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("27°", color = main, fontSize = (38 * f).sp)
                Column {
                    Text("Partly cloudy", color = main, fontSize = (15 * f).sp)
                    Text("Feels 31° · rain 40% next 6 h", color = soft, fontSize = (12 * f).sp)
                }
            }
            val info = listOfNotNull("Wind 12 km/h from SW".takeIf { w.showWind }, "AQI 64".takeIf { w.showAir }, "UV 7".takeIf { w.showUv })
            if (info.isNotEmpty()) Text(info.joinToString(" · "), color = soft, fontSize = (12 * f).sp)
            if (w.showExtra) Text("Humidity 78% · 1008 hPa · 9 km", color = soft, fontSize = (12 * f).sp)
            if (w.showOutlook) Text("Light rain likely around 15:00 (60% chance).", color = main, fontSize = (13 * f).sp)
            if (w.showHours) Text("10:00 27°   11:00 28°   12:00 29°   13:00 29°", color = main, fontSize = (12 * f).sp)
            if (w.graph != WidgetGraph.NONE) {
                Text(w.graph.label + ", today", color = soft, fontSize = (11 * f).sp)
                Canvas(Modifier.fillMaxWidth().height(34.dp)) {
                    val pts = listOf(0.7f, 0.6f, 0.45f, 0.3f, 0.2f, 0.25f, 0.4f, 0.6f, 0.75f)
                    val path = Path()
                    pts.forEachIndexed { i, v ->
                        val x = size.width * i / (pts.size - 1)
                        if (i == 0) path.moveTo(x, size.height * v) else path.lineTo(x, size.height * v)
                    }
                    drawPath(path, main, style = Stroke(2.dp.toPx()))
                }
            }
            if (w.showDays) Text(listOf("Today", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").take(w.maxDays).joinToString("   "), color = main, fontSize = (12 * f).sp)
        }
    }
}
