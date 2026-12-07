package com.personal.rainroute.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.personal.rainroute.core.WeatherText.SkyKind
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private const val LOOP_MS = 24_000

/**
 * A quiet looping scene behind the weather page that follows the current weather. It is drawn faintly so the
 * cards on top stay readable in light and dark themes. Every motion repeats a whole number of times per loop, so
 * the loop never jumps.
 */
@Composable
fun WeatherBackground(sky: SkyKind, isDay: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "weather")
    val t = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(LOOP_MS, easing = LinearEasing), RepeatMode.Restart), label = "t")
    val seeds = remember { List(60) { Triple(Random(it * 7 + 1).nextFloat(), Random(it * 13 + 5).nextFloat(), Random(it * 31 + 3).nextFloat()) } }

    Canvas(modifier) {
        val time = t.value // read here, so only drawing repeats, not the whole screen
        val top = when (sky) {
            SkyKind.CLEAR -> if (isDay) Color(0xFF29B6F6) else Color(0xFF1A237E)
            SkyKind.PARTLY -> if (isDay) Color(0xFF4FC3F7) else Color(0xFF283593)
            SkyKind.CLOUDY -> Color(0xFF78909C)
            SkyKind.FOG -> Color(0xFF90A4AE)
            SkyKind.RAIN -> Color(0xFF546E7A)
            SkyKind.STORM -> Color(0xFF37474F)
        }
        drawRect(Brush.verticalGradient(listOf(top.copy(alpha = 0.32f), Color.Transparent), 0f, size.height * 0.7f))

        when (sky) {
            SkyKind.CLEAR -> if (isDay) sun(time) else stars(time, seeds)
            SkyKind.PARTLY -> {
                if (isDay) sun(time) else stars(time, seeds, 0.5f)
                clouds(time, seeds, 3, 0.35f)
            }
            SkyKind.CLOUDY -> clouds(time, seeds, 6, 0.4f)
            SkyKind.FOG -> fog(time)
            SkyKind.RAIN -> {
                clouds(time, seeds, 4, 0.4f)
                rain(time, seeds, 40, Color(0xFF42A5F5))
            }
            SkyKind.STORM -> {
                clouds(time, seeds, 5, 0.5f)
                rain(time, seeds, 55, Color(0xFF64B5F6))
                lightning(time)
            }
        }
    }
}

private fun DrawScope.sun(time: Float) {
    val centre = Offset(size.width * 0.82f, size.height * 0.1f)
    val pulse = 0.85f + 0.15f * sin(2 * PI * time * 4).toFloat() // 4 slow pulses per loop
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.55f), Color.Transparent), centre, 150.dp.toPx() * pulse),
        150.dp.toPx() * pulse, centre,
    )
    rotate(time * 360f, centre) {
        for (i in 0 until 12) {
            rotate(i * 30f, centre) {
                drawLine(Color(0xFFFFB300).copy(alpha = 0.45f), Offset(centre.x, centre.y - 40.dp.toPx()), Offset(centre.x, centre.y - 62.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    drawCircle(Color(0xFFFFCA28).copy(alpha = 0.8f), 26.dp.toPx(), centre)
}

private fun DrawScope.stars(time: Float, seeds: List<Triple<Float, Float, Float>>, strength: Float = 1f) {
    seeds.forEachIndexed { i, (x, y, k) ->
        val twinkle = 0.5f + 0.5f * sin(2 * PI * (time * (2 + i % 3) + k)).toFloat()
        drawCircle(Color.White.copy(alpha = (0.15f + 0.6f * twinkle) * strength), (1f + 1.6f * k).dp.toPx(), Offset(x * size.width, y * size.height * 0.45f))
    }
    val moon = Offset(size.width * 0.82f, size.height * 0.09f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF9C4).copy(alpha = 0.4f * strength), Color.Transparent), moon, 90.dp.toPx()), 90.dp.toPx(), moon)
    drawCircle(Color(0xFFFFF9C4).copy(alpha = 0.85f * strength), 20.dp.toPx(), moon)
}

/**
 * Soft clouds: each is a few overlapping puffs painted with a radial fade, so there are no hard edges. Two depth
 * layers drift at different speeds, the far one smaller and fainter. Each cloud crosses a whole number of times per loop.
 */
private fun DrawScope.clouds(time: Float, seeds: List<Triple<Float, Float, Float>>, count: Int, alpha: Float) {
    for (i in 0 until count) {
        val (a, b, c) = seeds[i]
        val far = i % 2 == 1
        val w = (if (far) 150 + 70 * c else 230 + 110 * c).dp.toPx()
        val travel = size.width + 2 * w
        val x = ((time * (if (far) 1 else 2) + a) % 1f) * travel - w
        val y = size.height * (0.03f + 0.3f * b)
        val tint = Color(if (far) 0xFFB0BEC5 else 0xFFECEFF1).copy(alpha = alpha * (if (far) 0.7f else 1f))
        // Puffs as (x offset, y offset, radius) in fractions of the cloud's width.
        listOf(
            Triple(0.25f, 0.06f, 0.26f), Triple(0.45f, -0.04f, 0.32f), Triple(0.68f, 0.02f, 0.28f),
            Triple(0.5f, 0.1f, 0.34f), Triple(0.85f, 0.08f, 0.2f),
        ).forEach { (dx, dy, r) ->
            val centre = Offset(x + w * dx, y + w * dy)
            val radius = w * r
            drawCircle(Brush.radialGradient(listOf(tint, tint.copy(alpha = tint.alpha * 0.55f), Color.Transparent), centre, radius), radius, centre)
        }
    }
}

private fun DrawScope.rain(time: Float, seeds: List<Triple<Float, Float, Float>>, count: Int, colour: Color) {
    for (i in 0 until count) {
        val (a, b, c) = seeds[i % seeds.size]
        val cycles = 18 + (i % 3) * 6 // whole numbers of falls per loop
        val fall = (time * cycles + b) % 1f
        val x = a * size.width + fall * 24.dp.toPx() // drops slant a little
        val y = fall * (size.height + 40.dp.toPx()) - 20.dp.toPx()
        val len = (10 + 10 * c).dp.toPx()
        drawLine(colour.copy(alpha = 0.35f + 0.25f * c), Offset(x, y), Offset(x - len * 0.25f, y - len), 1.6.dp.toPx(), StrokeCap.Round)
    }
}

private fun DrawScope.lightning(time: Float) {
    val phase = (time * 3) % 1f // three storms of light per loop
    val flash = when {
        phase < 0.03f -> 1f - phase / 0.03f
        phase in 0.07f..0.09f -> 0.6f
        else -> 0f
    }
    if (flash > 0f) {
        drawRect(Color.White.copy(alpha = 0.18f * flash))
        val x = size.width * (0.25f + 0.5f * ((time * 3).toInt() % 3) / 2f)
        val bolt = listOf(Offset(x, 0f), Offset(x - 14.dp.toPx(), size.height * 0.12f), Offset(x + 6.dp.toPx(), size.height * 0.14f), Offset(x - 18.dp.toPx(), size.height * 0.3f))
        bolt.zipWithNext().forEach { (p, q) -> drawLine(Color(0xFFFFF59D).copy(alpha = 0.8f * flash), p, q, 3.dp.toPx(), StrokeCap.Round) }
    }
}

private fun DrawScope.fog(time: Float) {
    for (i in 0 until 4) {
        val w = size.width * 1.4f
        val x = (((time * (1 + i % 2) + i * 0.25f) % 1f) * (size.width + w)) - w
        val y = size.height * (0.12f + 0.18f * i)
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.3f), Color.Transparent), x, x + w),
            Offset(x, y), Size(w, 46.dp.toPx()),
        )
    }
}
