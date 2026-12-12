package com.personal.rainroute.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.personal.rainroute.core.TurnKind
import org.maplibre.android.maps.Style
import kotlin.math.cos
import kotlin.math.sin

/** Pictures the map style refers to by name: the "me" arrow and the turn arrows. Drawn in code, so no image files. */
object MapIcons {
    const val ME = "me-arrow"
    const val ME_DOT = "me-dot"

    private const val BLUE = 0xFF1E88E5.toInt()
    private const val DARK = 0xFF37474F.toInt()
    private const val ROUTE_BLUE = 0xFF1565C0.toInt()

    fun install(style: Style, density: Float) {
        style.addImage(ME, meArrow(density))
        style.addImage(ME_DOT, meDot(density))
        TurnKind.values().forEach { style.addImage(it.icon, turn(it, density)) }
    }

    /** A square bitmap of [dp] size whose drawing coordinates are dp, with (0, 0) in the middle. */
    private fun draw(dp: Float, density: Float, block: Canvas.() -> Unit): Bitmap {
        val px = (dp * density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(px / 2f, px / 2f)
        canvas.scale(density, density)
        canvas.block()
        return bitmap
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** The Google Maps look: a blue arrow with a white outline on a pale halo. Points up (north). */
    private fun meArrow(density: Float) = draw(56f, density) {
        drawCircle(0f, 0f, 26f, fill(0x331E88E5))
        val arrow = Path().apply {
            moveTo(0f, -15f)
            lineTo(11f, 13f)
            lineTo(0f, 6f)
            lineTo(-11f, 13f)
            close()
        }
        drawPath(arrow, stroke(Color.WHITE, 5f))
        drawPath(arrow, fill(BLUE))
    }

    private fun meDot(density: Float) = draw(48f, density) {
        drawCircle(0f, 0f, 22f, fill(0x331E88E5))
        drawCircle(0f, 0f, 10f, fill(Color.WHITE))
        drawCircle(0f, 0f, 7f, fill(BLUE))
    }

    /**
     * A round badge with an arrow that arrives from the bottom and bends by the turn's angle. The map rotates the
     * whole icon to the real direction of travel, so the arrow lies along the road.
     */
    private fun turn(kind: TurnKind, density: Float) = draw(44f, density) {
        drawCircle(0f, 0f, 19f, fill(Color.WHITE))
        drawCircle(0f, 0f, 19f, stroke(DARK, 2f))
        val line = stroke(ROUTE_BLUE, 3.6f)
        val head = fill(ROUTE_BLUE)
        val degrees = kind.degrees
        if (kotlin.math.abs(degrees) == 180) {
            val side = if (degrees > 0) 1f else -1f
            val x0 = -5f * side
            val x1 = 5f * side
            val path = Path().apply {
                moveTo(x0, 12f)
                lineTo(x0, -3f)
                cubicTo(x0, -10f, x1, -10f, x1, -3f)
                lineTo(x1, 3f)
            }
            drawPath(path, line)
            drawPath(Path().apply { moveTo(x1 - 4.5f, 3f); lineTo(x1 + 4.5f, 3f); lineTo(x1, 10f); close() }, head)
        } else {
            val a = Math.toRadians(degrees.toDouble())
            val dx = sin(a).toFloat()
            val dy = -cos(a).toFloat()
            val ex = dx * 9f
            val ey = -2f + dy * 9f
            drawPath(Path().apply { moveTo(0f, 13f); lineTo(0f, -2f); lineTo(ex, ey) }, line)
            val nx = cos(a).toFloat()
            val ny = sin(a).toFloat()
            drawPath(
                Path().apply {
                    moveTo(ex + dx * 5f, ey + dy * 5f)
                    lineTo(ex + nx * 5f, ey + ny * 5f)
                    lineTo(ex - nx * 5f, ey - ny * 5f)
                    close()
                },
                head,
            )
        }
    }
}
