package com.personal.rainroute.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class LatLon(val lat: Double, val lon: Double) {
    val isValid: Boolean get() = lat in -90.0..90.0 && lon in -180.0..180.0
}

data class TilePixel(val x: Int, val y: Int, val px: Int, val py: Int)

data class Projection(val segment: Int, val alongMeters: Double, val offMeters: Double)

object Geo {
    private const val EARTH_M = 6_371_000.0

    /** Rough bounding box of Peninsular Malaysia, matching the offline data workflow. */
    fun inPeninsula(p: LatLon) = p.lat in 1.15..6.8 && p.lon in 99.5..104.6

    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_M * asin(min(1.0, sqrt(h)))
    }

    /** Initial compass bearing from [a] to [b], in degrees clockwise from north. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return normalize(Math.toDegrees(kotlin.math.atan2(y, x)))
    }

    fun normalize(degrees: Double): Double = ((degrees % 360) + 360) % 360

    /** Moves part of the way from one angle to another along the shorter arc. */
    fun blendAngle(from: Double, to: Double, weight: Double): Double {
        val difference = normalize(to - from + 180) - 180
        return normalize(from + difference * weight)
    }

    fun cardinal(degrees: Double): String =
        listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[((normalize(degrees) + 22.5) / 45).toInt() % 8]

    fun cumulative(line: List<LatLon>): DoubleArray {
        val out = DoubleArray(line.size)
        for (i in 1 until line.size) out[i] = out[i - 1] + distance(line[i - 1], line[i])
        return out
    }

    /** Valhalla encodes shapes as polylines with six decimal places. */
    fun decodePolyline(encoded: String, precision: Int = 6): List<LatLon> {
        val factor = 10.0.pow(precision)
        val out = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        fun next(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                require(index < encoded.length) { "Truncated polyline" }
                val b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        }
        while (index < encoded.length) {
            lat += next()
            lon += next()
            out.add(LatLon(lat / factor, lon / factor))
        }
        return out
    }

    /** Nearest point on [line] to [p], using a local flat-earth approximation per segment. */
    fun project(p: LatLon, line: List<LatLon>, cumulative: DoubleArray): Projection {
        require(line.isNotEmpty())
        if (line.size == 1) return Projection(0, 0.0, distance(p, line[0]))
        val mPerLat = 111_320.0
        val mPerLon = mPerLat * cos(Math.toRadians(p.lat))
        var best = Projection(0, 0.0, Double.MAX_VALUE)
        for (i in 0 until line.size - 1) {
            val ax = (line[i].lon - p.lon) * mPerLon
            val ay = (line[i].lat - p.lat) * mPerLat
            val dx = (line[i + 1].lon - line[i].lon) * mPerLon
            val dy = (line[i + 1].lat - line[i].lat) * mPerLat
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val off = hypot(ax + t * dx, ay + t * dy)
            if (off < best.offMeters) {
                best = Projection(i, cumulative[i] + t * (cumulative[i + 1] - cumulative[i]), off)
            }
        }
        return best
    }

    fun pointAt(line: List<LatLon>, cumulative: DoubleArray, meters: Double): LatLon {
        if (meters <= 0) return line.first()
        for (i in 1 until line.size) {
            if (cumulative[i] >= meters) {
                val span = cumulative[i] - cumulative[i - 1]
                val t = if (span == 0.0) 0.0 else (meters - cumulative[i - 1]) / span
                val a = line[i - 1]
                val b = line[i]
                return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
            }
        }
        return line.last()
    }

    /** The part of [line] between two distances measured along it. */
    fun slice(line: List<LatLon>, cumulative: DoubleArray, from: Double, to: Double): List<LatLon> {
        val out = ArrayList<LatLon>()
        out.add(pointAt(line, cumulative, from))
        for (i in line.indices) if (cumulative[i] > from && cumulative[i] < to) out.add(line[i])
        out.add(pointAt(line, cumulative, to))
        return out
    }

    /** Metres covered by one density-independent pixel (MapLibre's world is 512 of them wide at zoom 0). */
    fun metersPerDp(lat: Double, zoom: Double): Double =
        40_075_016.686 * cos(Math.toRadians(lat)) / (512.0 * 2.0.pow(zoom))

    /** Largest 1, 2 or 5 times a power of ten that fits in [maxMeters]. */
    fun scaleStep(maxMeters: Double): Double {
        if (maxMeters <= 0.0) return 1.0
        val base = 10.0.pow(floor(kotlin.math.log10(maxMeters)))
        return listOf(5.0, 2.0, 1.0).map { it * base }.first { it <= maxMeters }
    }

    /** "2 km", "1.25 km", "250 m", "0.5 m": up to two decimals, trailing zeros dropped. */
    fun scaleLabel(meters: Double): String {
        val km = meters >= 1000
        val value = if (km) meters / 1000 else meters
        val text = String.format(java.util.Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
        return "${text.ifEmpty { "0" }} ${if (km) "km" else "m"}"
    }

    /** Signed turn from facing [heading] to a [bearing]: negative is left, positive is right. */
    fun turn(heading: Double, bearing: Double): Double = normalize(bearing - heading + 180) - 180

    fun tilePixel(p: LatLon, zoom: Int, tileSize: Int = 256): TilePixel {
        val n = 2.0.pow(zoom)
        val x = (p.lon + 180.0) / 360.0 * n
        val rad = p.lat * PI / 180.0
        val y = (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n
        val tx = floor(x).toInt()
        val ty = floor(y).toInt()
        return TilePixel(
            tx, ty,
            ((x - tx) * tileSize).toInt().coerceIn(0, tileSize - 1),
            ((y - ty) * tileSize).toInt().coerceIn(0, tileSize - 1),
        )
    }
}
