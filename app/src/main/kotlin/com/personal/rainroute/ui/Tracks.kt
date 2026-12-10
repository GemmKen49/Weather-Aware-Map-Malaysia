package com.personal.rainroute.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.personal.rainroute.core.TrackMath
import com.personal.rainroute.data.TrackInfo
import com.personal.rainroute.trip.RecState
import com.personal.rainroute.trip.TripService
import kotlinx.coroutines.delay

private fun statsLine(t: TrackInfo): String {
    val s = t.stats
    return listOfNotNull(
        TrackMath.distanceText(s.distanceMeters),
        s.elapsedSeconds.takeIf { it > 0 }?.let { TrackMath.durationText(it) },
        s.averageKmh?.let { "avg %.0f km/h".format(it) },
        s.ascentMeters.takeIf { it >= 1 }?.let { "up ${it.toInt()} m" },
    ).joinToString(" · ")
}

/** The saved tracks: show one on the map, see its heights, export it as GPX, rename it or delete it. */
@Composable
fun TracksList(vm: AppViewModel) {
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importGpx) }
    var exporting by remember { mutableStateOf<TrackInfo?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val track = exporting
        exporting = null
        if (uri != null && track != null) vm.exportTrack(uri, track.id)
    }
    var renaming by remember { mutableStateOf<TrackInfo?>(null) }
    var deleting by remember { mutableStateOf<TrackInfo?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { import.launch(arrayOf("*/*")) }) { Text("Import GPX") }
            if (vm.shownTrack != null) OutlinedButton(onClick = { vm.hideTrack() }) { Text("Hide track on map") }
        }
        vm.message?.let { Text(it) }
        if (vm.tracks.isEmpty()) {
            Text(
                "No tracks yet. Press Record on the map to save a ride, or import a GPX file from another app.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.tracks, key = { it.id }) { t ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(t.name, style = MaterialTheme.typography.titleMedium)
                        t.startMs?.let { Text(clock(it / 1000), style = MaterialTheme.typography.bodySmall) }
                        Text(statsLine(t))
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick = { vm.showTrack(t.id) }) { Text(if (vm.shownTrack == t.id) "Show again" else "Show") }
                            TextButton(onClick = { vm.showTrackElevation(t.id) }) { Text("Heights") }
                            TextButton(onClick = { exporting = t; export.launch(t.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "track" } + ".gpx") }) { Text("Export") }
                            TextButton(onClick = { renaming = t }) { Text("Rename") }
                            TextButton(onClick = { deleting = t }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }

    renaming?.let { t ->
        var name by remember(t.id) { mutableStateOf(t.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename track") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameTrack(t.id, name); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${t.name}?") },
            text = { Text("The track is removed from this phone. Export it first to keep a copy.") },
            confirmButton = { TextButton(onClick = { vm.deleteTrack(t.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Climb, descent and the height graph of a route or a track. */
@Composable
fun ElevationDialog(vm: AppViewModel) {
    val p = vm.elevation ?: return
    AlertDialog(
        onDismissRequest = { vm.elevation = null },
        title = { Text(vm.elevationTitle, maxLines = 2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Climb ${p.ascent.toInt()} m · descent ${p.descent.toInt()} m", style = MaterialTheme.typography.titleSmall)
                val low = p.lowest
                val high = p.highest
                if (low != null && high != null) Text("Lowest ${low.toInt()} m · highest ${high.toInt()} m", style = MaterialTheme.typography.bodyMedium)
                LineChart(
                    values = p.elevations, labels = p.distances.map { "%.1f km".format(it / 1000) },
                    color = Color(0xFF6D4C41), unit = " m", modifier = Modifier.fillMaxWidth(), height = 180.dp,
                )
                Text("Heights are metres above sea level. Small bumps under 3 m are not counted as climbing.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = { TextButton(onClick = { vm.elevation = null }) { Text("Close") } },
    )
}

/** A live readout while a track is being recorded. */
@Composable
fun RecordingChip(rec: RecState, onStop: () -> Unit, modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rec.active) {
        while (rec.active) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Row(
        modifier.shadow(4.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFD81B60)))
        Column {
            Text(
                "${TripService.distanceText(rec.distanceMeters)} · ${TrackMath.durationText(((now - rec.startMs) / 1000).coerceAtLeast(0))}",
                style = MaterialTheme.typography.labelLarge,
            )
            rec.speedKmh?.let { Text("%.0f km/h".format(it), style = MaterialTheme.typography.labelSmall) }
        }
        TextButton(onClick = onStop) { Text("Stop") }
    }
}

/** Play, pause and scrub the radar pictures. */
@Composable
fun RadarBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    val set = vm.radarSet ?: return
    val count = set.images.size
    var now by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(vm.radarPlaying, count) {
        while (vm.radarPlaying && count > 1) {
            delay(if (vm.radarIndex == count - 1) 1400 else 650) // linger on the last picture before looping
            vm.radarIndex = (vm.radarIndex + 1) % count
        }
    }
    // Radar changes every 10 minutes; ask again at that pace while the layer is on.
    LaunchedEffect(Unit) {
        while (true) {
            delay(10 * 60_000L)
            now = System.currentTimeMillis() / 1000
            vm.refreshRadar()
        }
    }
    Column(
        modifier.shadow(4.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.radarPlaying = !vm.radarPlaying }) { Text(if (vm.radarPlaying) "Pause" else "Play") }
            Text(set.label(vm.radarIndex.coerceIn(0, count - 1), System.currentTimeMillis() / 1000), style = MaterialTheme.typography.labelLarge)
        }
        if (count > 1) {
            Slider(
                value = vm.radarIndex.toFloat(),
                onValueChange = { vm.radarPlaying = false; vm.radarIndex = it.toInt().coerceIn(0, count - 1) },
                valueRange = 0f..(count - 1).toFloat(),
                steps = (count - 2).coerceAtLeast(0),
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}
