package com.personal.rainroute.ui

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.rainroute.core.Geo
import com.personal.rainroute.trip.TripService
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val NORTH_RED = Color(0xFFD32F2F)

/** Small map overlay. The red end of the needle points to north; tapping turns the map north-up. */
@Composable
fun MiniCompass(mapBearing: Double, onClick: () -> Unit) {
    MaterialSurface(onClick = onClick, shape = CircleShape, shadowElevation = 4.dp, modifier = Modifier.size(48.dp)) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            rotate(-mapBearing.toFloat()) {
                val half = size.width * 0.18f
                val north = Path().apply {
                    moveTo(center.x, 0f)
                    lineTo(center.x + half, center.y)
                    lineTo(center.x - half, center.y)
                    close()
                }
                val south = Path().apply {
                    moveTo(center.x, size.height)
                    lineTo(center.x + half, center.y)
                    lineTo(center.x - half, center.y)
                    close()
                }
                drawPath(north, NORTH_RED)
                drawPath(south, Color(0xFF90A4AE))
            }
        }
    }
}

private data class Heading(val magnetic: Double?, val accuracy: Int)

@Composable
private fun rememberHeading(): Pair<Boolean, Heading> {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val rotation = remember { manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val accelerometer = remember { manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val magnetometer = remember { manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) }
    val available = magnetometer != null && (rotation != null || accelerometer != null)
    var heading by remember { mutableStateOf(Heading(null, SensorManager.SENSOR_STATUS_ACCURACY_HIGH)) }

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
                val (x, y) = when (view.display?.rotation) {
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
    return available to heading
}

@Composable
fun CompassScreen(vm: AppViewModel) {
    val (available, reading) = rememberHeading()
    val here = vm.position
    val reference = here ?: vm.camera?.point
    val declination = remember(reference) {
        reference?.let {
            GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble()
        } ?: 0.0
    }
    val heading = reading.magnetic?.let { Geo.normalize(it + declination) }
    val target = vm.target
    val targetBearing = if (here != null && target != null) Geo.bearing(here, target.point) else null
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!available) {
            Text("This phone has no magnetic compass sensor.")
            return@Column
        }
        Text(
            heading?.let { "${it.roundToInt() % 360}° ${Geo.cardinal(it)}" } ?: "Reading sensor…",
            style = MaterialTheme.typography.displayMedium,
        )
        Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
            val turn = heading ?: 0.0
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.width / 2
                for (degrees in 0 until 360 step 6) {
                    rotate((degrees - turn).toFloat()) {
                        val length = if (degrees % 30 == 0) 16.dp.toPx() else 8.dp.toPx()
                        drawLine(
                            if (degrees == 0) NORTH_RED else ink,
                            Offset(center.x, center.y - radius),
                            Offset(center.x, center.y - radius + length),
                            strokeWidth = if (degrees % 30 == 0) 3.dp.toPx() else 1.dp.toPx(),
                        )
                    }
                }
                // Fixed marker: the direction the top of the phone is facing.
                drawLine(accent, Offset(center.x, center.y - radius), Offset(center.x, center.y - radius + 36.dp.toPx()), 5.dp.toPx())
                if (targetBearing != null) {
                    rotate((targetBearing - turn).toFloat()) {
                        val arrow = Path().apply {
                            moveTo(center.x, center.y - radius * 0.5f)
                            lineTo(center.x + 18.dp.toPx(), center.y + 18.dp.toPx())
                            lineTo(center.x, center.y + 4.dp.toPx())
                            lineTo(center.x - 18.dp.toPx(), center.y + 18.dp.toPx())
                            close()
                        }
                        drawPath(arrow, accent)
                    }
                }
            }
            listOf("N" to 0, "E" to 90, "S" to 180, "W" to 270).forEach { (letter, degrees) ->
                val angle = Math.toRadians(degrees - turn)
                Text(
                    letter,
                    Modifier.offset((sin(angle) * 112).dp, (-cos(angle) * 112).dp),
                    color = if (letter == "N") NORTH_RED else ink,
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        if (reading.accuracy < SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM) {
            Text("Low accuracy. Move the phone in a figure 8, away from metal and magnets.", color = MaterialTheme.colorScheme.error)
        }
        if (here != null) Text("%.5f, %.5f".format(here.lat, here.lon)) else Text("Waiting for GPS (north still works)")
        if (target != null && here != null && targetBearing != null) {
            Text(
                "Arrow: ${target.name}, ${TripService.distanceText(Geo.distance(here, target.point))} ${Geo.cardinal(targetBearing)}",
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}
