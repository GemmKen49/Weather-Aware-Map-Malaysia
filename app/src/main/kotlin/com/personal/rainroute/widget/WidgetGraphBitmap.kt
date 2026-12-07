package com.personal.rainroute.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.personal.rainroute.core.GraphSeries

/** Draws a [GraphSeries] as a picture for the home screen widget, which can't host Compose. */
object WidgetGraphBitmap {
    fun draw(series: GraphSeries, widthPx: Int, heightPx: Int, density: Float, textScale: Float, main: Int, soft: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val textSize = 10f * density * textScale
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = soft; this.textSize = textSize }
        val title = Paint(label).apply { typeface = Typeface.DEFAULT_BOLD }
        val axis = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = soft; alpha = 90; strokeWidth = density }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = main; style = Paint.Style.STROKE; strokeWidth = 2f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val faint = Paint(line).apply { alpha = 110 }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = main; alpha = 36; style = Paint.Style.FILL }

        val present = series.values.filterNotNull() + series.second.orEmpty().filterNotNull()
        if (present.isEmpty()) return bitmap
        val lo = series.min ?: present.min()
        val hi = (series.max ?: present.max()).let { if (it - lo < 1e-9) lo + 1.0 else it }
        fun text(v: Double) = if (hi - lo < 4) "%.1f".format(v) else "%.0f".format(v)

        val titleH = textSize * 1.5f
        val bottomH = textSize * 1.6f
        val left = maxOf(label.measureText(text(hi)), label.measureText(text(lo))) + 6f * density
        val right = widthPx - 4f * density
        val top = titleH + 4f * density
        val bottom = heightPx - bottomH
        canvas.drawText(series.title, 0f, textSize * 1.1f, title)

        fun x(i: Int, n: Int) = left + if (n <= 1) 0f else (right - left) * i / (n - 1)
        fun y(v: Double) = top + (bottom - top) * (1f - ((v - lo) / (hi - lo)).toFloat())

        listOf(hi, (hi + lo) / 2, lo).forEachIndexed { i, tick ->
            val gy = top + (bottom - top) * i / 2f
            canvas.drawLine(left, gy, right, gy, axis)
            val t = text(tick)
            canvas.drawText(t, left - 4f * density - label.measureText(t), gy + textSize * 0.35f, label)
        }
        canvas.drawLine(left, bottom, right, bottom, axis)

        fun path(list: List<Double?>): Path {
            val p = Path()
            var open = false
            list.forEachIndexed { i, v ->
                if (v == null) { open = false; return@forEachIndexed }
                if (!open) { p.moveTo(x(i, list.size), y(v)); open = true } else p.lineTo(x(i, list.size), y(v))
            }
            return p
        }
        series.second?.let { canvas.drawPath(path(it), faint) }
        val mainPath = path(series.values)
        if (series.values.none { it == null }) {
            val area = Path(mainPath).apply { lineTo(x(series.values.size - 1, series.values.size), bottom); lineTo(left, bottom); close() }
            canvas.drawPath(area, fill)
        }
        canvas.drawPath(mainPath, line)

        val n = series.labels.size
        if (n > 0) {
            listOf(0, n / 2, n - 1).distinct().forEach { i ->
                val t = series.labels[i]
                val w = label.measureText(t)
                val tx = (x(i, n) - w / 2).coerceIn(0f, widthPx - w)
                canvas.drawText(t, tx, heightPx - textSize * 0.3f, label)
            }
        }
        return bitmap
    }
}
