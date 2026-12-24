package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.RainLevel
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import androidx.compose.runtime.mutableLongStateOf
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
import com.personal.rainroute.trip.Recorder
import com.personal.rainroute.trip.TrackService
import com.personal.rainroute.trip.Trip
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.material3.FilledTonalButton
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.text.font.FontWeight
import com.personal.rainroute.trip.TripService
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun clock(epochSeconds: Long): String =
    DateTimeFormatter.ofPattern("d MMM HH:mm").withZone(ZoneId.of("Asia/Kuala_Lumpur")).format(Instant.ofEpochSecond(epochSeconds))

@Composable
private fun RainReport(rain: RouteRain) {
    var list by remember { mutableStateOf(false) }
    val lines = remember(rain) { Rain.alongRoute(rain.samples, rain.checkedAt) }
    Text(rain.summary, style = MaterialTheme.typography.titleSmall)
    Rain.conditions(lines)?.let { Text("Along the route: $it", style = MaterialTheme.typography.bodyMedium) }
    Text(
        (listOf("Checked ${clock(rain.checkedAt)}") + rain.problems).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
    )
    Text("Route colour: yellow light rain, orange moderate, red heavy", style = MaterialTheme.typography.labelSmall)
    if (lines.size > 1) {
        TextButton(onClick = { list = !list }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(if (list) "▾ Hide stops" else "▸ Weather at each stop")
        }
        if (list) {
            lines.forEach { l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${l.km} km", Modifier.width(52.dp), style = MaterialTheme.typography.labelMedium)
                    Text(clock(l.etaEpochSeconds), Modifier.width(56.dp), style = MaterialTheme.typography.labelMedium)
                    Text(
                        l.level.name.lowercase().replaceFirstChar { it.uppercase() },
                        Modifier.width(84.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = when (l.level) {
                            RainLevel.DRY -> MaterialTheme.colorScheme.onSurfaceVariant
                            RainLevel.LIGHT -> Color(0xFFB28704)
                            RainLevel.MODERATE -> Color(0xFFE65100)
                            RainLevel.HEAVY -> Color(0xFFE53935)
                        },
                    )
                    Text(
                        listOfNotNull(l.temperature?.let { "$it°" }, l.windKmh?.let { "$it km/h" }).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchRow(name: String, detail: String, point: LatLon, me: LatLon?, address: String = "", onClick: () -> Unit) {
    val away = me?.let { TripService.distanceText(Geo.distance(it, point)) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Text(name)
        Text(listOfNotNull(away, detail.ifBlank { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (address.isNotBlank()) Text(address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Simple distance ruler, like Organic Maps. It sits on the panel, next to the compass. Tap it to tilt or level the map. */
@Composable
private fun ScaleBar(zoom: Double, lat: Double, onClick: () -> Unit) {
    val perDp = Geo.metersPerDp(lat, zoom)
    if (perDp.isNaN() || perDp <= 0.0) return
    val meters = Geo.scaleStep(80.0 * perDp)
    val width = (meters / perDp).toFloat()
    Column(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick)
            .background(Color.White.copy(alpha = 0.78f)).padding(horizontal = 6.dp, vertical = 3.dp),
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
                }
            }
        }
    }
}

/**
 * The search control. Closed it is a round button at the top right. Opening stretches the circle leftwards into the
 * search bar while the magnifying glass slides to its left end and an X appears at the right end to close it.
 * The text and results live in the view model, so they are still there after switching tabs.
 */
@Composable
private fun BoxScope.SearchBar(vm: AppViewModel) {
    val open = vm.searchOpen
    val query = vm.searchQuery
    val tight = PaddingValues(horizontal = 8.dp)
    BoxWithConstraints(Modifier.align(Alignment.TopEnd).fillMaxWidth()) {
        val full = maxWidth - 20.dp
        // The keyboard floats over the screen; only the results shrink to stay clear of it. The bottom bar is about 80 dp
        // of the area the keyboard covers, and the search bar and margins take the top of the screen.
        val density = LocalDensity.current
        val keyboard = with(density) { WindowInsets.ime.getBottom(density).toDp() }
        val resultsMax = (maxHeight - (keyboard - 80.dp).coerceAtLeast(0.dp) - 100.dp).coerceIn(96.dp, 320.dp)
        val width by animateDpAsState(if (open) full else 44.dp, tween(300), label = "searchWidth")
        val progress by animateFloatAsState(if (open) 1f else 0f, tween(300), label = "searchFade")
        val focus = remember { FocusRequester() }
        LaunchedEffect(open) {
            if (open) {
                delay(250)
                runCatching { focus.requestFocus() }
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalAlignment = Alignment.End) {
            Row(
                Modifier.width(width).height(44.dp).shadow(4.dp, CircleShape).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clickable(enabled = !open, onClickLabel = "Search") { vm.searchOpen = true },
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyph.SEARCH, tint = MaterialTheme.colorScheme.onSurface) }
                if (progress > 0.02f) {
                    Box(Modifier.weight(1f).alpha(progress), contentAlignment = Alignment.CenterStart) {
                        BasicTextField(
                            value = query,
                            onValueChange = { vm.searchQuery = it; vm.searchOffline(it) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            decorationBox = { inner ->
                                if (query.isEmpty()) {
                                    Text("Search a place, or paste a link", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                inner()
                            },
                        )
                    }
                    val xColour = MaterialTheme.colorScheme.onSurface
                    Box(
                        Modifier.size(44.dp).alpha(progress).clickable(enabled = open, onClickLabel = "Close search") { vm.searchOpen = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.size(14.dp)) {
                            drawLine(xColour, Offset(0f, 0f), Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                            drawLine(xColour, Offset(size.width, 0f), Offset(0f, size.height), 2.dp.toPx(), StrokeCap.Round)
                        }
                    }
                }
            }
            if (open && (query.isNotBlank() || !vm.hasOffline(OfflineKind.MAP))) {
                Card(Modifier.width(width).padding(top = 6.dp)) {
                    Column(Modifier.padding(8.dp)) {
                        if (query.isNotBlank()) {
                            fun choose(name: String, point: LatLon) {
                                vm.select(Target(name, point))
                                vm.searchQuery = ""
                                vm.searchOffline("")
                            }
                            Column(Modifier.heightIn(max = resultsMax).verticalScroll(rememberScrollState())) {
                                Places.search(vm.places, query, vm.position).take(5).forEach { p ->
                                    SearchRow(p.name, p.category, p.point, vm.position) {
                                        vm.select(p.asTarget())
                                        vm.searchQuery = ""
                                        vm.searchOffline("")
                                    }
                                }
                                vm.offlineHits.forEach { h ->
                                    SearchRow(h.name, h.detail, h.point, vm.position, h.address) { choose(h.name, h.point) }
                                }
                                vm.onlineHits?.forEach { h ->
                                    SearchRow(h.name, h.detail, h.point, vm.position, h.address) { choose(h.name, h.point) }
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
                                    contentPadding = tight,
                                ) { Text("Search online") }
                                TextButton(onClick = { vm.importText(query); vm.searchQuery = ""; vm.searchOpen = false }, contentPadding = tight) { Text("Read link") }
                                TextButton(onClick = { vm.searchQuery = ""; vm.searchOffline("") }, contentPadding = tight) { Text("Clear") }
                            }
                        }
                        if (!vm.hasOffline(OfflineKind.MAP)) {
                            Text("No offline map yet. Import it in Settings.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MapScreen(vm: AppViewModel, onStartTrip: () -> Unit) {
    val trip by Trip.state.collectAsStateWithLifecycle()
    val rec by Recorder.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val exportRoute = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { it?.let(vm::exportRoute) }
    // A finished recording is a new saved track.
    LaunchedEffect(rec.active) { if (!rec.active) vm.refreshTracks() }
    fun toggleRecording() {
        if (rec.active) {
            TrackService.stop(context)
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            vm.message = "Allow location for RainRoute in the phone settings to record a track"
        } else {
            TrackService.start(context)
        }
    }
    // Ticks so the Record button disappears when the GPS goes quiet.
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            clock = System.currentTimeMillis()
        }
    }
    /** First tap turns the map north-up. The next one centres on me and turns the map the way I face. */
    fun compassTap() {
        val northUp = kotlin.math.abs((((vm.mapBearing + 180) % 360) + 360) % 360 - 180) < 1.0
        when {
            trip.active && vm.camMode == CamMode.FREE -> vm.camMode = CamMode.HEADING
            vm.camMode == CamMode.HEADING || !northUp -> {
                vm.camMode = CamMode.FREE
                vm.resetNorth = true
            }
            vm.position == null -> vm.message = "Waiting for GPS"
            else -> vm.camMode = CamMode.HEADING
        }
    }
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
            recording = rec.shape,
            alongMeters = if (trip.active) trip.progress?.alongMeters else null,
            driven = if (trip.active) trip.driven else emptyList(),
            modifier = Modifier.fillMaxSize(),
        )

        // Recording status, the opened track and the radar timeline stack at the top left, clear of the search button.
        if (slot == null && !vm.searchOpen) {
            Column(Modifier.align(Alignment.TopStart).padding(10.dp).width(250.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (rec.active) RecordingChip(rec, onStop = { toggleRecording() })
                vm.shownTrack?.let { id ->
                    val name = vm.tracks.firstOrNull { it.id == id }?.name ?: "Track"
                    Row(
                        Modifier.shadow(4.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        TextButton(onClick = { vm.hideTrack() }) { Text("Hide") }
                    }
                }
                if (vm.settings.radarOverlay && vm.radarSet != null) RadarBar(vm, Modifier.fillMaxWidth())
            }
        }

        if (slot != null) {
            PickBanner(vm, slot, Modifier.align(Alignment.TopCenter))
        } else if (!routing) {
            SearchBar(vm)
        }

        // Compass on top of whatever panel is showing; the panel sits directly on the bottom bar.
        val note = vm.message ?: trip.message ?: rec.message
        val sections = ArrayList<@Composable () -> Unit>()
        if (vm.busy != null || note != null) sections.add {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                vm.busy?.let {
                    Text(it)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                vm.message?.let { Text(it, Modifier.clickable { vm.message = null }, color = MaterialTheme.colorScheme.error) }
                trip.message?.let { Text(it, Modifier.clickable { vm.clearTripMessage() }) }
                rec.message?.let { Text(it, Modifier.clickable { Recorder.state.value = Recorder.state.value.copy(message = null) }) }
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
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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
                            trip.speedKmh?.let { v ->
                                val limit = trip.speedLimit
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        "%.0f km/h".format(v), style = MaterialTheme.typography.headlineSmall,
                                        color = if (limit != null && v > limit + 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (limit != null) {
                                        Box(Modifier.size(44.dp).border(4.dp, Color(0xFFD32F2F), CircleShape), contentAlignment = Alignment.Center) {
                                            Text("$limit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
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
                        Column(Modifier.weight(1f)) {
                            Text(
                                "To ${vm.routeTo?.name ?: "destination"}${if (vm.routeMinimized) "" else via}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = if (vm.routeMinimized) 1 else 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            if (vm.routeMinimized) {
                                Text(
                                    "${TripService.distanceText(r.distanceMeters)} · ${(r.durationSeconds / 60).toInt()} min",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                )
                            }
                        }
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
                        if (vm.leaveOptions.isNotEmpty()) {
                            val best = com.personal.rainroute.core.Departure.best(vm.leaveOptions)
                            Text("When to leave (forecast only). Tap a time to colour the route for it.", style = MaterialTheme.typography.labelMedium)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                vm.leaveOptions.forEach { o ->
                                    val wet = if (o.wetKm < 0.5) "dry" else "${o.worst.name.lowercase()}, ${o.wetKm.toInt()} km wet"
                                    val label = (if (o == best) "★ " else "") + "${o.label} · $wet"
                                    if (vm.routeRain?.leaveInMinutes == o.offsetMinutes) Button(onClick = { vm.chooseDeparture(o.offsetMinutes) }) { Text(label) }
                                    else OutlinedButton(onClick = { vm.chooseDeparture(o.offsetMinutes) }) { Text(label) }
                                }
                            }
                        }
                        if (vm.alternatives.size > 1) {
                            Text("Pick a route. The grey lines on the map are the others.", style = MaterialTheme.typography.labelMedium)
                            val best = vm.alternatives.first()
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                vm.alternatives.forEachIndexed { i, alt ->
                                    val minutes = (alt.durationSeconds / 60).toInt()
                                    val extra = minutes - (best.durationSeconds / 60).toInt()
                                    val label = "Route ${i + 1} · ${TripService.distanceText(alt.distanceMeters)} · $minutes min" +
                                        if (i > 0) " (${if (extra >= 0) "+" else ""}$extra min)" else ""
                                    if (i == vm.altIndex) Button(onClick = { vm.chooseRoute(i) }) { Text(label) }
                                    else OutlinedButton(onClick = { vm.chooseRoute(i) }) { Text(label) }
                                }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = onStartTrip) { Text("Start trip") }
                            OutlinedButton(onClick = { vm.checkRain() }, enabled = vm.busy == null) { Text("Check rain") }
                            OutlinedButton(onClick = { vm.planDeparture() }, enabled = vm.busy == null && !r.rail) { Text("Best time to leave") }
                            OutlinedButton(onClick = { vm.showRouteElevation() }, enabled = vm.busy == null) { Text("Elevation") }
                            OutlinedButton(onClick = { exportRoute.launch("route.gpx") }) { Text("Export GPX") }
                            OutlinedButton(onClick = { vm.panel = true }) { Text("Edit route") }
                        }
                    }
                }
            }
            if (!routing) vm.target?.let { target -> sections.add { PinCard(vm, target) { saving = target } } }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Box(Modifier.fillMaxWidth()) {
                // Only while the GPS is working (or a recording is running, so it can be stopped), and clear of the map credit.
                if (!routing && slot == null && (rec.active || clock - vm.fixAt < 20_000)) {
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 52.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = { toggleRecording() }) { Text(if (rec.active) "Stop rec" else "● Record") }
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter)) {
                    MiniCompass(vm.mapBearing) { compassTap() }
                }
                if (slot == null) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp)) { ScaleBar(vm.mapZoom, vm.mapLat) { vm.tiltOverride = vm.mapTilt < 1.0 } }
                }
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
