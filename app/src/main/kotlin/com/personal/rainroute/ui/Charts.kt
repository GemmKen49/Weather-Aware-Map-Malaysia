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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun tickIndexes(n: Int): List<Int> =
    if (n <= 1) listOf(0) else minOf(n, 5).let { count -> (0 until count).map { it * (n - 1) / (count - 1) }.distinct() }

private fun fmt(v: Double, decimals: Int) = "%.${decimals}f".format(v)

/** Index of the point nearest to [x] between [left] and [right]. */
private fun nearest(x: Float, left: Float, right: Float, n: Int): Int =
    if (n <= 1 || right <= left) 0 else (((x - left) / (right - left)) * (n - 1)).roundToInt().coerceIn(0, n - 1)

/**
 * Reports the x position of a touch, a drag or a mouse hover. A finger decides what it is doing once it has moved a
 * little: sideways reads the graph and keeps the page from scrolling, up or down leaves the gesture to the page's
 * scroll. A tap without movement reads the point it landed on. A mouse just hovers and never takes the gesture.
 */
private fun Modifier.pickX(key1: Any, key2: Any, onPick: (x: Float, width: Float) -> Unit): Modifier = pointerInput(key1, key2) {
    awaitPointerEventScope {
        var startX = 0f
        var startY = 0f
        // null: not decided yet, true: reading the graph, false: the page is scrolling
        var reading: Boolean? = null
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: continue
            val width = size.width.toFloat()
            if (change.type == PointerType.Mouse) {
                if (event.type == PointerEventType.Press || event.type == PointerEventType.Move) onPick(change.position.x, width)
                continue
            }
            when (event.type) {
                PointerEventType.Press -> {
                    startX = change.position.x; startY = change.position.y; reading = null
                }
                PointerEventType.Move -> if (change.pressed) {
                    if (reading == null) {
                        val dx = change.position.x - startX
                        val dy = change.position.y - startY
                        if (kotlin.math.hypot(dx, dy) > viewConfiguration.touchSlop) reading = kotlin.math.abs(dx) > kotlin.math.abs(dy)
                    }
                    if (reading == true) {
                        onPick(change.position.x, width)
                        change.consume()
                    }
                }
                PointerEventType.Release -> {
                    if (reading == null) onPick(change.position.x, width) // a tap
                    reading = null
                }
            }
        }
    }
}

/** Index of the entry in [times] closest to [now], or null when there are none. */
fun closestIndex(times: List<Long>, now: Long): Int? = times.indices.minByOrNull { kotlin.math.abs(times[it] - now) }

/** Where to write each x axis label: (index into the points, text). Per point labels are thinned to about five. */
private fun xTicks(labels: List<String>, n: Int): List<Pair<Float, String>> {
    if (labels.isEmpty() || n == 0) return emptyList()
    if (labels.size == n) return tickIndexes(n).map { (if (n <= 1) 0f else it.toFloat() / (n - 1)) to labels[it] }
    return labels.mapIndexed { i, t -> (if (labels.size <= 1) 0f else i.toFloat() / (labels.size - 1)) to t }.filter { it.second.isNotBlank() }
}

/**
 * A line chart with a faint fill, y axis values on the left and labels along the bottom. Tap, drag or hover to read a
 * point. Missing points (null) leave a gap. [second] draws a lighter line on the same scale, such as gusts against wind.
 * [labels] holds one text per point (or a few edge labels).
 */
@Composable
fun LineChart(
    values: List<Double?>,
    labels: List<String>,
    color: Color,
    unit: String,
    modifier: Modifier = Modifier,
    second: List<Double?>? = null,
    secondName: String = "also",
    fixedMin: Double? = null,
    fixedMax: Double? = null,
    height: Dp = 170.dp,
    decimals: Int = 0,
    /** The point selected when the graph first shows, such as the hour closest to now. */
    initial: Int? = null,
) {
    val present = values.filterNotNull() + second.orEmpty().filterNotNull()
    if (present.isEmpty()) {
        Text("No data for this yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val lo = fixedMin ?: present.min()
    val hi = (fixedMax ?: present.max()).let { if (it - lo < 1e-9) lo + 1.0 else it }
    val axisDecimals = if (hi - lo < 4 && decimals == 0) 1 else decimals
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.outline
    val textColour = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = TextStyle(color = textColour, fontSize = 10.sp)
    val yTicks = listOf(hi, (hi + lo) / 2, lo)
    val yText = yTicks.map { fmt(it, axisDecimals) }
    val leftPx = yText.maxOf { measurer.measure(it, labelStyle).size.width } + with(density) { 8.dp.toPx() }
    val n = values.size
    val rightPx = with(density) { 8.dp.toPx() }
    var sel by remember(values, initial) { mutableStateOf(initial?.takeIf { it in values.indices }) }
    val perPoint = labels.size == n

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val s = sel
        val shown = values.filterNotNull()
        Text(
            if (s != null) {
                (if (perPoint) labels[s] else "Point ${s + 1}") + ": " +
                    (values[s]?.let { fmt(it, decimals) + unit } ?: "no data") +
                    (second?.getOrNull(s)?.let { " · $secondName ${fmt(it, decimals)}$unit" } ?: "")
            } else if (shown.isNotEmpty()) {
                "Low ${fmt(shown.min(), decimals)}$unit · High ${fmt(shown.max(), decimals)}$unit · tap or hover the graph to read a point"
            } else "No data",
            style = MaterialTheme.typography.labelMedium,
        )
        Canvas(Modifier.fillMaxWidth().height(height).pickX(values, leftPx) { x, width ->
            sel = nearest(x, leftPx, width - rightPx, n)
        }) {
            val padTop = 8.dp.toPx()
            val padRight = 8.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val w = size.width - padRight - leftPx
            val h = bottom - padTop
            fun x(i: Int) = leftPx + if (n <= 1) 0f else w * i / (n - 1)
            fun y(v: Double) = padTop + h * (1f - ((v - lo) / (hi - lo)).toFloat())
            yTicks.forEachIndexed { i, _ ->
                val gy = padTop + h * i / 2f
                drawLine(grid, Offset(leftPx, gy), Offset(size.width - padRight, gy), 1.dp.toPx())
                val m = measurer.measure(yText[i], labelStyle)
                drawText(m, topLeft = Offset(leftPx - 6.dp.toPx() - m.size.width, (gy - m.size.height / 2f).coerceIn(0f, size.height - m.size.height)))
            }
            drawLine(axis, Offset(leftPx, padTop), Offset(leftPx, bottom), 1.dp.toPx())
            drawLine(axis, Offset(leftPx, bottom), Offset(size.width - padRight, bottom), 1.dp.toPx())
            xTicks(labels, n).forEach { (fraction, text) ->
                val m = measurer.measure(text, labelStyle)
                val tx = leftPx + w * fraction
                drawLine(axis, Offset(tx, bottom), Offset(tx, bottom + 3.dp.toPx()), 1.dp.toPx())
                drawText(m, topLeft = Offset((tx - m.size.width / 2f).coerceIn(0f, size.width - m.size.width), bottom + 4.dp.toPx()))
            }
            fun line(list: List<Double?>, c: Color, fill: Boolean) {
                val path = Path()
                var open = false
                var firstX = 0f
                var lastX = 0f
                list.forEachIndexed { i, v ->
                    if (v == null) { open = false; return@forEachIndexed }
                    val px = x(i)
                    val py = y(v)
                    if (!open) { path.moveTo(px, py); open = true; firstX = px } else path.lineTo(px, py)
                    lastX = px
                }
                if (fill && list.none { it == null }) {
                    val area = Path().apply {
                        addPath(path)
                        lineTo(lastX, bottom); lineTo(firstX, bottom); close()
                    }
                    drawPath(area, c.copy(alpha = 0.14f), style = Fill)
                }
                drawPath(path, c, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (list.size <= 25) list.forEachIndexed { i, v -> if (v != null) drawCircle(c, 2.5.dp.toPx(), Offset(x(i), y(v))) }
            }
            second?.let { line(it, color.copy(alpha = 0.45f), false) }
            line(values, color, true)
            sel?.let { i ->
                drawLine(axis, Offset(x(i), padTop), Offset(x(i), bottom), 1.dp.toPx())
                second?.getOrNull(i)?.let { drawCircle(color.copy(alpha = 0.6f), 5.dp.toPx(), Offset(x(i), y(it))) }
                values.getOrNull(i)?.let { v ->
                    drawCircle(Color.White, 7.dp.toPx(), Offset(x(i), y(v)))
                    drawCircle(color, 5.dp.toPx(), Offset(x(i), y(v)))
                }
            }
        }
    }
}

/**
 * Vertical bars on a scale that starts at zero, with y axis values and labels. Tap, drag or hover to read a bar.
 * [labels] holds one text per bar (or a few edge labels).
 */
@Composable
fun BarChart(
    values: List<Double>,
    labels: List<String>,
    color: (Int, Double) -> Color,
    modifier: Modifier = Modifier,
    minTop: Double = 1.0,
    height: Dp = 150.dp,
    unit: String = "",
    decimals: Int = 0,
    initial: Int? = null,
) {
    if (values.isEmpty()) return
    val top = maxOf(values.max(), minTop)
    val axis = MaterialTheme.colorScheme.outline
    val grid = MaterialTheme.colorScheme.outlineVariant
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = TextStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    val yTicks = listOf(top, top / 2, 0.0)
    val yText = yTicks.map { fmt(it, decimals) }
    val leftPx = yText.maxOf { measurer.measure(it, labelStyle).size.width } + with(density) { 8.dp.toPx() }
    val n = values.size
    val rightPx = with(density) { 8.dp.toPx() }
    var sel by remember(values, initial) { mutableStateOf(initial?.takeIf { it in values.indices }) }
    val perBar = labels.size == n
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val s = sel
        Text(
            if (s != null) (if (perBar) labels[s] else "Bar ${s + 1}") + ": " + fmt(values[s], decimals) + unit
            else "Tap or hover the graph to read a value",
            style = MaterialTheme.typography.labelMedium,
        )
        Canvas(Modifier.fillMaxWidth().height(height).pickX(values, leftPx) { x, width ->
            sel = (((x - leftPx) / (width - rightPx - leftPx)) * n).toInt().coerceIn(0, n - 1)
        }) {
            val padTop = 8.dp.toPx()
            val padRight = 8.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val h = bottom - padTop
            val plotW = size.width - padRight - leftPx
            val slot = plotW / n
            yTicks.forEachIndexed { i, _ ->
                val gy = padTop + h * i / 2f
                drawLine(grid, Offset(leftPx, gy), Offset(size.width - padRight, gy), 1.dp.toPx())
                val m = measurer.measure(yText[i], labelStyle)
                drawText(m, topLeft = Offset(leftPx - 6.dp.toPx() - m.size.width, (gy - m.size.height / 2f).coerceIn(0f, size.height - m.size.height)))
            }
            values.forEachIndexed { i, v ->
                val bar = h * (v / top).toFloat()
                val topLeft = Offset(leftPx + i * slot + slot * 0.15f, bottom - bar)
                if (bar > 0.5f) drawRect(color(i, v), topLeft, Size(slot * 0.7f, bar))
                if (i == sel) drawRect(axis, Offset(leftPx + i * slot + slot * 0.1f, padTop), Size(slot * 0.8f, h), style = Stroke(1.5.dp.toPx()))
            }
            drawLine(axis, Offset(leftPx, padTop), Offset(leftPx, bottom), 1.dp.toPx())
            drawLine(axis, Offset(leftPx, bottom), Offset(size.width - padRight, bottom), 1.dp.toPx())
            xTicks(labels, n).forEach { (fraction, text) ->
                val m = measurer.measure(text, labelStyle)
                // Bars are centred in their slot, so per bar labels sit under the bar.
                val tx = if (perBar) leftPx + slot * (fraction * (n - 1) + 0.5f) else leftPx + plotW * fraction
                drawText(m, topLeft = Offset((tx - m.size.width / 2f).coerceIn(0f, size.width - m.size.width), bottom + 4.dp.toPx()))
            }
        }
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

