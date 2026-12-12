package com.personal.rainroute.ui

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.rainroute.core.Geo
import com.personal.rainroute.trip.TripService
import kotlin.math.abs
import kotlin.math.roundToInt

private val NORTH_RED = Color(0xFFFF5252)
private val GOLD = Color(0xFFFFC857)
private val GOLD_DARK = Color(0xFFC79A2E)
private val CYAN = Color(0xFF4DD0E1)

private val DIRECTIONS = listOf("N" to 0, "NE" to 45, "E" to 90, "SE" to 135, "S" to 180, "SW" to 225, "W" to 270, "NW" to 315)

/**
 * Draws one dial around [centre]. The golden hand always points up, which is the way the screen faces.
 * The ring turns by [ringDegrees], so N, NE, E, SE, S, SW, W and NW show where those directions really are.
 * [destination] is an optional angle relative to the top of the screen, drawn as a cyan arrow.
 */
private fun DrawScope.drawDial(
    centre: Offset,
    radius: Float,
    ringDegrees: Float,
    measurer: TextMeasurer,
    fine: Boolean,
    destination: Float?,
) {
    drawCircle(
        brush = Brush.radialGradient(listOf(Color(0xFF3B4C55), Color(0xFF0E161A)), centre, radius),
        radius = radius,
        center = centre,
    )
    drawCircle(
        brush = Brush.sweepGradient(
            listOf(Color(0xFFECEFF1), Color(0xFF78909C), Color(0xFFECEFF1), Color(0xFF455A64), Color(0xFFECEFF1)),
            centre,
        ),
        radius = radius * 0.985f,
        center = centre,
        style = Stroke(radius * 0.045f),
    )
    drawCircle(Color.White.copy(alpha = 0.18f), radius * 0.46f, centre, style = Stroke(radius * 0.008f))

    rotate(ringDegrees, centre) {
        val spacing = if (fine) 5 else 15
        for (deg in 0 until 360 step spacing) {
            val major = deg % 45 == 0
            val medium = deg % 15 == 0
            val length = radius * if (major) 0.11f else if (medium) 0.07f else 0.04f
            val colour = if (deg == 0) NORTH_RED else Color.White.copy(alpha = if (major) 0.95f else 0.5f)
            rotate(deg.toFloat(), centre) {
                drawLine(
                    colour,
                    Offset(centre.x, centre.y - radius * 0.9f),
                    Offset(centre.x, centre.y - radius * 0.9f + length),
                    radius * if (major) 0.026f else 0.012f,
                )
            }
        }
        for ((name, deg) in DIRECTIONS) {
            val main = deg % 90 == 0
            val style = TextStyle(
                fontSize = (radius * if (main) 0.2f else 0.115f).toSp(),
                fontWeight = FontWeight.Bold,
                color = if (deg == 0) NORTH_RED else Color.White.copy(alpha = if (main) 1f else 0.72f),
            )
            val text = measurer.measure(name, style)
            rotate(deg.toFloat(), centre) {
                drawText(
                    text,
                    topLeft = Offset(centre.x - text.size.width / 2f, centre.y - radius * 0.68f - text.size.height / 2f),
                )
            }
        }
    }

    if (destination != null) {
        rotate(destination, centre) {
            val arrow = Path().apply {
                moveTo(centre.x, centre.y - radius * 0.82f)
                lineTo(centre.x + radius * 0.09f, centre.y - radius * 0.3f)
                lineTo(centre.x, centre.y - radius * 0.36f)
                lineTo(centre.x - radius * 0.09f, centre.y - radius * 0.3f)
                close()
            }
            drawPath(arrow, CYAN)
        }
    }

    // The fixed hand, in two shades so it looks raised.
    val tip = Offset(centre.x, centre.y - radius * 0.6f)
    val w = radius * 0.065f
    drawPath(
        Path().apply { moveTo(tip.x, tip.y); lineTo(centre.x, centre.y + w); lineTo(centre.x - w, centre.y); close() },
        GOLD_DARK,
    )
    drawPath(
        Path().apply { moveTo(tip.x, tip.y); lineTo(centre.x + w, centre.y); lineTo(centre.x, centre.y + w); close() },
        GOLD,
    )
    drawCircle(Color(0xFF10181C), radius * 0.065f, centre)
    drawCircle(GOLD, radius * 0.04f, centre)
    // Marker on the rim that the ring turns under.
    drawPath(
        Path().apply {
            moveTo(centre.x - radius * 0.045f, centre.y - radius)
            lineTo(centre.x + radius * 0.045f, centre.y - radius)
            lineTo(centre.x, centre.y - radius * 0.9f)
            close()
        },
        GOLD,
    )
}

/**
 * Map overlay, also the "me" button. Only the top half of the dial shows, the rest sinks into the bottom bar.
 * It turns north-up first; tapped again it centres on you and turns the map the way you face. The little arrow
 * is lit while the map is following you.
 */
@Composable
fun MiniCompass(mapBearing: Double, following: Boolean, hasPosition: Boolean, onClick: () -> Unit) {
    val measurer = rememberTextMeasurer()
    Box(Modifier.width(104.dp).height(52.dp).clickable(onClick = onClick)) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            drawDial(Offset(size.width / 2, size.height), size.width / 2, (-mapBearing).toFloat(), measurer, false, null)
            val c = Offset(size.width / 2, size.height - 17.dp.toPx())
            val r = 9.dp.toPx()
            drawCircle(Color(0xCC0E161A), r + 3.dp.toPx(), c)
            val colour = if (following) Color(0xFF42A5F5) else if (hasPosition) Color.White else Color(0xFF78909C)
            val arrow = Path().apply {
                moveTo(c.x, c.y - r)
                lineTo(c.x + r * 0.75f, c.y + r * 0.8f)
                lineTo(c.x, c.y + r * 0.3f)
                lineTo(c.x - r * 0.75f, c.y + r * 0.8f)
                close()
            }
            drawPath(arrow, colour)
        }
    }
}

internal data class Heading(val magnetic: Double?, val accuracy: Int)

/**
 * The phone's compass heading (magnetic north). With [uprightAware], a phone held upright, as in a mount, reports
 * where its back faces instead of where its top points. Read the state inside effects to avoid recomposing.
 */
@Composable
internal fun rememberHeading(uprightAware: Boolean = false): Pair<Boolean, State<Heading>> {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val rotation = remember { manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val accelerometer = remember { manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val magnetometer = remember { manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) }
    val available = magnetometer != null && (rotation != null || accelerometer != null)
    val headingState = remember { mutableStateOf(Heading(null, SensorManager.SENSOR_STATUS_ACCURACY_HIGH)) }
    var heading by headingState

    DisposableEffect(lifecycle) {
        val listener = object : SensorEventListener {
            private var gravity: FloatArray? = null
            private var field: FloatArray? = null
            private val matrix = FloatArray(9)
            private val screen = FloatArray(9)
            private val angles = FloatArray(3)

            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    Sensor.TYPE_ACCELEROMETER -> {
                        gravity = event.values.clone()
                        if (!fromRawSensors()) return
                    }
                    else -> {
                        field = event.values.clone()
                        if (!fromRawSensors()) return
                    }
                }
                val upright = uprightAware && view.display?.rotation == Surface.ROTATION_0 && kotlin.math.abs(matrix[8]) < 0.7f
                val (x, y) = if (upright) SensorManager.AXIS_X to SensorManager.AXIS_Z else when (view.display?.rotation) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                SensorManager.remapCoordinateSystem(matrix, x, y, screen)
                SensorManager.getOrientation(screen, angles)
                val new = Geo.normalize(Math.toDegrees(angles[0].toDouble()))
                heading = heading.copy(magnetic = heading.magnetic?.let { Geo.blendAngle(it, new, 0.15) } ?: new)
            }

            private fun fromRawSensors(): Boolean {
                val g = gravity ?: return false
                val f = field ?: return false
                return SensorManager.getRotationMatrix(matrix, null, g, f)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                if (sensor.type != Sensor.TYPE_ACCELEROMETER) heading = heading.copy(accuracy = accuracy)
            }
        }
        val sensors = if (rotation != null) listOf(rotation) else listOfNotNull(accelerometer, magnetometer)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && available) {
                sensors.forEach { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
            }
            if (event == Lifecycle.Event.ON_PAUSE) manager.unregisterListener(listener)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            manager.unregisterListener(listener)
        }
    }
    return available to headingState
}

@Composable
fun CompassScreen(vm: AppViewModel) {
    val (available, readingState) = rememberHeading()
    val reading = readingState.value
    val measurer = rememberTextMeasurer()
    var toDestination by remember { mutableStateOf(false) }
    val here = vm.position
    val reference = here ?: vm.camera?.point
    val declination = remember(reference) {
        reference?.let {
            GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble()
        } ?: 0.0
    }
    val heading = reading.magnetic?.let { Geo.normalize(it + declination) }
    val destination = vm.target ?: vm.routeTo
    val bearing = if (here != null && destination != null) Geo.bearing(here, destination.point) else null
    val canPoint = bearing != null
    val pointing = toDestination && canPoint

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!available) {
                Text("This phone has no magnetic compass sensor.")
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !pointing, onClick = { toDestination = false }, label = { Text("North") })
                FilterChip(selected = pointing, onClick = { toDestination = true }, enabled = canPoint, label = { Text("Destination") })
            }
            if (pointing && heading != null && bearing != null && destination != null && here != null) {
                val turn = Geo.turn(heading, bearing)
                Text(
                    when {
                        abs(turn) < 5 -> "Straight ahead"
                        turn > 0 -> "Turn right ${turn.roundToInt()}°"
                        else -> "Turn left ${(-turn).roundToInt()}°"
                    },
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(
                    "${destination.name} · ${TripService.distanceText(Geo.distance(here, destination.point))} ${Geo.cardinal(bearing)}",
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                Text(
                    heading?.let { "${it.roundToInt() % 360}° ${Geo.cardinal(it)}" } ?: "Reading sensor…",
                    style = MaterialTheme.typography.displayMedium,
                )
                Text(
                    if (canPoint) "Switch to Destination to follow the cyan arrow" else "Pick a destination on the map to point at it",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            vm.local?.value?.overview?.current?.let { w ->
                w.windFrom?.let { from ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // The arrow shows where the wind is blowing to, relative to the way the phone points.
                        WindArrow(((from + 180) % 360 - (heading ?: 0.0)).toFloat())
                        Column {
                            Text("Wind from ${Geo.cardinal(from.toDouble())} ($from°)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${w.windKmh} km/h" + (w.gustKmh?.let { ", gusts $it km/h" } ?: "") +
                                    if (heading == null) " · arrow points to north-up" else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            if (reading.accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) {
                Text("Low accuracy. Move the phone in a figure 8, away from metal and magnets.", color = MaterialTheme.colorScheme.error)
            }
            Text(
                here?.let { "%.5f, %.5f".format(it.lat, it.lon) } ?: "Waiting for GPS (north still works)",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (available) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                val dial = minOf(maxWidth - 16.dp, 440.dp)
                Canvas(Modifier.width(dial).height(dial / 2).clipToBounds()) {
                    val turn = (-(heading ?: 0.0)).toFloat()
                    val arrow = if (pointing && heading != null && bearing != null) Geo.turn(heading, bearing).toFloat() else null
                    drawDial(Offset(size.width / 2, size.height), size.width / 2, turn, measurer, true, arrow)
                }
            }
        }
    }
}

/** Small arrow for the direction the wind blows towards; 0 degrees points up the screen. */
@Composable
private fun WindArrow(degrees: Float) {
    val colour = MaterialTheme.colorScheme.primary
    Canvas(Modifier.width(40.dp).height(40.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension / 2 - 2.dp.toPx()
        drawCircle(colour.copy(alpha = 0.25f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        rotate(degrees, c) {
            val w = 2.5.dp.toPx()
            drawLine(colour, Offset(c.x, c.y + r * 0.7f), Offset(c.x, c.y - r * 0.7f), w, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(colour, Offset(c.x, c.y - r * 0.7f), Offset(c.x - r * 0.38f, c.y - r * 0.2f), w, androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(colour, Offset(c.x, c.y - r * 0.7f), Offset(c.x + r * 0.38f, c.y - r * 0.2f), w, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}
