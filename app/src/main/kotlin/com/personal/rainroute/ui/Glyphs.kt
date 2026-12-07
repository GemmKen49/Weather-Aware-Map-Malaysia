package com.personal.rainroute.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Flat, single-colour line icons. They take the surrounding text colour, so they follow the theme. */
enum class Glyph {
    COMPASS, PIN, MAP, CLOUD, GEAR, SEARCH, LOCATE, WARNING, CHECK, DROP, WIND, GLOBE, STAR,
    THERMO, GAUGE, EYE, SUN, MOON, AIR, RAIN, SUNRISE, SUNSET, BACK,
}

@Composable
fun GlyphIcon(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = LocalContentColor.current) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f // everything below is drawn on a 24 x 24 grid
        val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawGlyph(glyph, u, tint, stroke)
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, u: Float, c: Color, stroke: Stroke) {
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, p(x1, y1), p(x2, y2), stroke.width, StrokeCap.Round)
    fun path(build: Path.() -> Unit, fill: Boolean = false) =
        drawPath(Path().apply(build), c, style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else stroke)
    fun ring(cx: Float, cy: Float, r: Float) = drawCircle(c, r * u, p(cx, cy), style = stroke)
    fun dot(cx: Float, cy: Float, r: Float) = drawCircle(c, r * u, p(cx, cy))

    when (glyph) {
        Glyph.COMPASS -> {
            ring(12f, 12f, 9f)
            path({ moveTo(15.5f * u, 8.5f * u); lineTo(13.5f * u, 13.5f * u); lineTo(8.5f * u, 15.5f * u); lineTo(10.5f * u, 10.5f * u); close() })
        }
        Glyph.PIN -> {
            path({
                moveTo(12f * u, 21f * u)
                cubicTo(6f * u, 15f * u, 5f * u, 12.5f * u, 5f * u, 9.5f * u)
                cubicTo(5f * u, 5.8f * u, 8f * u, 3f * u, 12f * u, 3f * u)
                cubicTo(16f * u, 3f * u, 19f * u, 5.8f * u, 19f * u, 9.5f * u)
                cubicTo(19f * u, 12.5f * u, 18f * u, 15f * u, 12f * u, 21f * u)
                close()
            })
            ring(12f, 9.5f, 2.4f)
        }
        Glyph.MAP -> {
            path({
                moveTo(3f * u, 6f * u); lineTo(9f * u, 4f * u); lineTo(15f * u, 6f * u); lineTo(21f * u, 4f * u)
                lineTo(21f * u, 18f * u); lineTo(15f * u, 20f * u); lineTo(9f * u, 18f * u); lineTo(3f * u, 20f * u); close()
            })
            line(9f, 4f, 9f, 18f)
            line(15f, 6f, 15f, 20f)
        }
        Glyph.CLOUD -> {
            path({
                moveTo(7f * u, 18f * u)
                cubicTo(3.5f * u, 18f * u, 2.5f * u, 12.5f * u, 7.2f * u, 11.5f * u)
                cubicTo(8f * u, 7f * u, 15f * u, 6.5f * u, 16.2f * u, 11f * u)
                cubicTo(21.5f * u, 10.5f * u, 22f * u, 18f * u, 17f * u, 18f * u)
                close()
            })
        }
        Glyph.GEAR -> {
            ring(12f, 12f, 3.2f)
            ring(12f, 12f, 7f)
            for (i in 0 until 8) {
                val a = i * PI / 4
                line(12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(), 12f + 9.6f * cos(a).toFloat(), 12f + 9.6f * sin(a).toFloat())
            }
        }
        Glyph.SEARCH -> {
            ring(10.5f, 10.5f, 6.5f)
            line(15.3f, 15.3f, 20.5f, 20.5f)
        }
        Glyph.LOCATE -> {
            ring(12f, 12f, 6f)
            dot(12f, 12f, 2.2f)
            line(12f, 2.5f, 12f, 5.5f); line(12f, 18.5f, 12f, 21.5f)
            line(2.5f, 12f, 5.5f, 12f); line(18.5f, 12f, 21.5f, 12f)
        }
        Glyph.WARNING -> {
            path({ moveTo(12f * u, 3.5f * u); lineTo(21.5f * u, 20f * u); lineTo(2.5f * u, 20f * u); close() })
            line(12f, 9.5f, 12f, 14f)
            dot(12f, 17f, 1.1f)
        }
        Glyph.CHECK -> path({ moveTo(4.5f * u, 12.5f * u); lineTo(10f * u, 18f * u); lineTo(19.5f * u, 6.5f * u) })
        Glyph.DROP -> path({
            moveTo(12f * u, 3f * u)
            cubicTo(12f * u, 3f * u, 5.5f * u, 10.5f * u, 5.5f * u, 15f * u)
            cubicTo(5.5f * u, 18.6f * u, 8.4f * u, 21f * u, 12f * u, 21f * u)
            cubicTo(15.6f * u, 21f * u, 18.5f * u, 18.6f * u, 18.5f * u, 15f * u)
            cubicTo(18.5f * u, 10.5f * u, 12f * u, 3f * u, 12f * u, 3f * u)
            close()
        })
        Glyph.WIND -> {
            path({ moveTo(3f * u, 9f * u); lineTo(14f * u, 9f * u); cubicTo(18f * u, 9f * u, 18f * u, 4.5f * u, 14.5f * u, 4.5f * u) })
            path({ moveTo(3f * u, 14f * u); lineTo(17f * u, 14f * u); cubicTo(21f * u, 14f * u, 21f * u, 19.5f * u, 17.5f * u, 19.5f * u) })
        }
        Glyph.GLOBE -> {
            ring(12f, 12f, 9f)
            line(3f, 12f, 21f, 12f)
            drawOval(c, p(7.5f, 3f), Size(9f * u, 18f * u), style = stroke)
        }
        Glyph.THERMO -> {
            path({
                moveTo(9.5f * u, 14.5f * u); lineTo(9.5f * u, 5.5f * u)
                cubicTo(9.5f * u, 2.5f * u, 14.5f * u, 2.5f * u, 14.5f * u, 5.5f * u)
                lineTo(14.5f * u, 14.5f * u)
            })
            ring(12f, 17.5f, 3.6f)
            line(12f, 8f, 12f, 16f)
        }
        Glyph.GAUGE -> {
            drawArc(c, 180f, 180f, false, p(3f, 5f), Size(18f * u, 18f * u), style = stroke)
            line(3f, 14f, 6f, 14f); line(18f, 14f, 21f, 14f)
            line(12f, 14f, 16f, 9.5f)
            dot(12f, 14f, 1.5f)
        }
        Glyph.EYE -> {
            path({
                moveTo(2.5f * u, 12f * u)
                cubicTo(6f * u, 6f * u, 18f * u, 6f * u, 21.5f * u, 12f * u)
                cubicTo(18f * u, 18f * u, 6f * u, 18f * u, 2.5f * u, 12f * u)
                close()
            })
            ring(12f, 12f, 3f)
        }
        Glyph.SUN -> {
            ring(12f, 12f, 4.2f)
            for (i in 0 until 8) {
                val a = i * PI / 4
                line(12f + 7f * cos(a).toFloat(), 12f + 7f * sin(a).toFloat(), 12f + 9.6f * cos(a).toFloat(), 12f + 9.6f * sin(a).toFloat())
            }
        }
        Glyph.MOON -> {
            ring(12f, 12f, 8.5f)
            // left half filled, like a half moon
            path({
                moveTo(12f * u, 3.5f * u)
                arcTo(androidx.compose.ui.geometry.Rect(3.5f * u, 3.5f * u, 20.5f * u, 20.5f * u), -90f, -180f, false)
                close()
            }, fill = true)
        }
        Glyph.AIR -> {
            dot(7f, 8f, 1.7f); dot(14f, 6f, 1.3f); dot(17.5f, 12f, 1.9f)
            dot(9.5f, 15f, 1.5f); dot(15f, 18f, 1.3f); dot(5f, 13f, 1.1f); dot(11.5f, 11f, 1.1f)
        }
        Glyph.RAIN -> {
            path({
                moveTo(7f * u, 14f * u)
                cubicTo(3.5f * u, 14f * u, 2.8f * u, 9.5f * u, 7f * u, 8.8f * u)
                cubicTo(8f * u, 5f * u, 14.5f * u, 4.8f * u, 15.6f * u, 8.6f * u)
                cubicTo(20.5f * u, 8.5f * u, 20.8f * u, 14f * u, 16.5f * u, 14f * u)
                close()
            })
            line(8f, 17f, 7f, 20.5f); line(12f, 17f, 11f, 20.5f); line(16f, 17f, 15f, 20.5f)
        }
        Glyph.SUNRISE, Glyph.SUNSET -> {
            drawArc(c, 180f, 180f, false, p(7f, 8f), Size(10f * u, 10f * u), style = stroke)
            line(2.5f, 13f, 21.5f, 13f)
            line(12f, 3f, 12f, 5f); line(5.5f, 6.5f, 7f, 8f); line(18.5f, 6.5f, 17f, 8f)
            if (glyph == Glyph.SUNRISE) {
                line(12f, 21f, 12f, 16f); line(12f, 16f, 9.5f, 18.5f); line(12f, 16f, 14.5f, 18.5f)
            } else {
                line(12f, 16f, 12f, 21f); line(12f, 21f, 9.5f, 18.5f); line(12f, 21f, 14.5f, 18.5f)
            }
        }
        Glyph.BACK -> {
            line(20f, 12f, 5f, 12f); line(5f, 12f, 11f, 6f); line(5f, 12f, 11f, 18f)
        }
        Glyph.STAR -> path({
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) 9f else 4f
                val a = -PI / 2 + i * PI / 5
                val x = (12f + r * cos(a).toFloat()) * u
                val y = (12.5f + r * sin(a).toFloat()) * u
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        })
    }
}

/** An icon followed by text, for buttons and short labels. */
@Composable
fun IconLabel(glyph: Glyph, text: String, size: Dp = 18.dp) {
    androidx.compose.foundation.layout.Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        GlyphIcon(glyph, size = size)
        androidx.compose.material3.Text(text)
    }
}
