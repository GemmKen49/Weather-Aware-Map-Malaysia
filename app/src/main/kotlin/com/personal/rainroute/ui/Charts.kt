package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Three labels under a chart: start, middle and end. */
@Composable
private fun AxisLabels(labels: List<String>) {
    if (labels.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        labels.forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
}

/** Picks start, middle and end from a list, for [AxisLabels]. */
fun <T> edgeLabels(items: List<T>, text: (T) -> String): List<String> =
    if (items.size < 3) items.map(text) else listOf(items.first(), items[items.size / 2], items.last()).map(text)

/**
 * A line chart with a faint fill. Missing points (null) leave a gap. [second] draws a lighter second line on the
 * same scale, such as gusts against wind speed. Low and high values are written above the chart.
 */
@Composable
fun LineChart(
    values: List<Double?>,
    labels: List<String>,
    color: Color,
    unit: String,
    modifier: Modifier = Modifier,
    second: List<Double?>? = null,
    fixedMin: Double? = null,
    fixedMax: Double? = null,
    height: Dp = 130.dp,
    decimals: Int = 0,
) {
    val present = values.filterNotNull() + second.orEmpty().filterNotNull()
    if (present.isEmpty()) {
        Text("No data for this yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lo = fixedMin ?: present.min()
    val hi = (fixedMax ?: present.max()).let { if (it - lo < 1e-9) lo + 1.0 else it }
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val shown = values.filterNotNull()
        if (shown.isNotEmpty()) {
            Text(
                "Low ${"%.${decimals}f".format(shown.min())}$unit · High ${"%.${decimals}f".format(shown.max())}$unit",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val pad = 6.dp.toPx()
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            fun x(i: Int, n: Int) = pad + if (n <= 1) 0f else w * i / (n - 1)
            fun y(v: Double) = pad + h * (1f - ((v - lo) / (hi - lo)).toFloat())
            for (g in 0..2) {
                val gy = pad + h * g / 2f
                drawLine(grid, Offset(pad, gy), Offset(size.width - pad, gy), 1.dp.toPx())
            }
            fun line(list: List<Double?>, c: Color, fill: Boolean) {
                val path = Path()
                var open = false
                var firstX = 0f
                var lastX = 0f
                list.forEachIndexed { i, v ->
                    if (v == null) { open = false; return@forEachIndexed }
                    val px = x(i, list.size)
                    val py = y(v)
                    if (!open) { path.moveTo(px, py); open = true; firstX = px } else path.lineTo(px, py)
                    lastX = px
                }
                if (fill && list.none { it == null }) {
                    val area = Path().apply {
                        addPath(path)
                        lineTo(lastX, pad + h); lineTo(firstX, pad + h); close()
                    }
                    drawPath(area, c.copy(alpha = 0.14f), style = Fill)
                }
                drawPath(path, c, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            second?.let { line(it, color.copy(alpha = 0.45f), false) }
            line(values, color, true)
            values.firstOrNull()?.let { drawCircle(color, 4.dp.toPx(), Offset(x(0, values.size), y(it))) }
        }
        AxisLabels(labels)
    }
}

/** Vertical bars, one per value, on a scale that starts at zero. */
@Composable
fun BarChart(
    values: List<Double>,
    labels: List<String>,
    color: (Int, Double) -> Color,
    modifier: Modifier = Modifier,
    minTop: Double = 1.0,
    height: Dp = 100.dp,
) {
    if (values.isEmpty()) return
    val top = maxOf(values.max(), minTop).toFloat()
    val axis = MaterialTheme.colorScheme.outline
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val slot = size.width / values.size
            values.forEachIndexed { i, v ->
                val bar = size.height * (v.toFloat() / top)
                if (bar > 0.5f) drawRect(color(i, v), Offset(i * slot + slot * 0.15f, size.height - bar), Size(slot * 0.7f, bar))
            }
            drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }
        AxisLabels(labels)
    }
}

/** Day by day temperature ranges: each bar runs from the day's low to its high. */
@Composable
fun RangeChart(lows: List<Int>, highs: List<Int>, dayNames: List<String>, color: Color, modifier: Modifier = Modifier) {
    if (lows.isEmpty()) return
    val lo = lows.min().toFloat()
    val hi = highs.max().toFloat().let { if (it - lo < 1f) lo + 1f else it }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            highs.forEach { Text("$it°", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            val slot = size.width / lows.size
            val pad = 4.dp.toPx()
            fun y(v: Float) = pad + (size.height - 2 * pad) * (1f - (v - lo) / (hi - lo))
            lows.indices.forEach { i ->
                val cx = i * slot + slot / 2
                drawLine(color, Offset(cx, y(highs[i].toFloat())), Offset(cx, y(lows[i].toFloat())), 10.dp.toPx(), StrokeCap.Round)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            lows.forEach { Text("$it°", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        Row(Modifier.fillMaxWidth()) {
            dayNames.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
    }
}

/** A coloured scale with a marker, for things with named bands such as UV or air quality. Bands are upper limits. */
@Composable
fun ScaleBand(value: Double, bands: List<Pair<Double, Color>>, max: Double, modifier: Modifier = Modifier, min: Double = 0.0) {
    val span = max - min
    Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val bar = 10.dp.toPx()
        val y = size.height - bar
        var from = min
        bands.forEach { (limit, c) ->
            val end = limit.coerceAtMost(max)
            val x0 = size.width * ((from - min) / span).toFloat()
            val x1 = size.width * ((end - min) / span).toFloat()
            if (x1 > x0) drawRect(c, Offset(x0, y), Size(x1 - x0, bar))
            from = end
        }
        val mx = size.width * ((value - min) / span).coerceIn(0.0, 1.0).toFloat()
        val tri = Path().apply {
            moveTo(mx, y - 1.dp.toPx()); lineTo(mx - 6.dp.toPx(), 0f); lineTo(mx + 6.dp.toPx(), 0f); close()
        }
        drawPath(tri, Color(0xFF616161))
    }
}

/** The sun's path across the sky from sunrise to sunset, with a dot where it is now (null at night). */
@Composable
fun SunArc(progress: Double?, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.fillMaxWidth().height(110.dp)) {
        val pad = 14.dp.toPx()
        val r = minOf((size.width - 2 * pad) / 2, size.height - pad)
        val cx = size.width / 2
        val cy = size.height - pad / 2
        drawArc(track, 180f, 180f, false, Offset(cx - r, cy - r), Size(2 * r, 2 * r), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        drawLine(track, Offset(pad / 2, cy), Offset(size.width - pad / 2, cy), 1.dp.toPx())
        if (progress != null) {
            drawArc(color, 180f, (180f * progress).toFloat(), false, Offset(cx - r, cy - r), Size(2 * r, 2 * r), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            val a = Math.PI * (1 + progress)
            drawCircle(color, 8.dp.toPx(), Offset(cx + (r * Math.cos(a)).toFloat(), cy + (r * Math.sin(a)).toFloat()))
        }
    }
}

/** A row of small arrows for wind direction, one per label. Each arrow points where the wind blows to. */
@Composable
fun DirectionRow(from: List<Int?>, labels: List<String>, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        from.forEachIndexed { i, deg ->
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Canvas(Modifier.size(26.dp)) {
                    if (deg != null) {
                        val c = Offset(size.width / 2, size.height / 2)
                        val r = size.minDimension / 2 - 2.dp.toPx()
                        rotate(((deg + 180) % 360).toFloat(), c) {
                            val w = 2.dp.toPx()
                            drawLine(color, Offset(c.x, c.y + r), Offset(c.x, c.y - r), w, StrokeCap.Round)
                            drawLine(color, Offset(c.x, c.y - r), Offset(c.x - r * 0.45f, c.y - r * 0.4f), w, StrokeCap.Round)
                            drawLine(color, Offset(c.x, c.y - r), Offset(c.x + r * 0.45f, c.y - r * 0.4f), w, StrokeCap.Round)
                        }
                    }
                }
                Text(labels.getOrElse(i) { "" }, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

