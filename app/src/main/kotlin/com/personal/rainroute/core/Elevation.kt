package com.personal.rainroute.core

import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil

/** Height along a route or track: [distances] in metres from the start, [elevations] in metres above sea level. */
data class ElevationProfile(val distances: List<Double>, val elevations: List<Double>) {
    val ascent: Double get() = TrackMath.climb(elevations).first
    val descent: Double get() = TrackMath.climb(elevations).second
    val lowest: Double? get() = elevations.minOrNull()
    val highest: Double? get() = elevations.maxOrNull()
}

/**
 * Elevation comes from Open-Meteo's free elevation service, only when asked for, because the offline routing data has
 * no heights. Recorded tracks use the altitude their GPS saved and need no internet.
 */
object Elevation {
    /** The service accepts up to 100 coordinates per request. */
    const val MAX_POINTS = 100
    private const val SPACING_M = 250.0

    /** Evenly spread points along a line, never more than [MAX_POINTS], with the distance of each from the start. */
    fun sample(shape: List<LatLon>, cumulative: DoubleArray = Geo.cumulative(shape)): List<Pair<LatLon, Double>> {
        val total = cumulative.lastOrNull() ?: return emptyList()
        if (shape.size < 2 || total <= 0) return emptyList()
        val n = ceil(total / SPACING_M).toInt().coerceIn(2, MAX_POINTS)
        return (0 until n).map { i ->
            val along = total * i / (n - 1)
            Geo.pointAt(shape, cumulative, along) to along
        }
    }

    fun url(points: List<LatLon>): String {
        fun join(values: List<Double>) = values.joinToString(",") { String.format(Locale.US, "%.5f", it) }
        return "https://api.open-meteo.com/v1/elevation?latitude=${join(points.map { it.lat })}&longitude=${join(points.map { it.lon })}"
    }

    fun parse(json: String): List<Double> {
        val a = JSONObject(json).getJSONArray("elevation")
        return (0 until a.length()).map { a.getDouble(it) }
    }

    /** A profile from a track that already carries altitudes, smoothed, or null when too few points have one. */
    fun fromTrack(points: List<TrackPoint>): ElevationProfile? {
        if (points.count { it.ele != null } < points.size * 0.8 || points.size < 2) return null
        val cumulative = DoubleArray(points.size)
        for (i in 1 until points.size) cumulative[i] = cumulative[i - 1] + Geo.distance(points[i - 1].point, points[i].point)
        val smooth = TrackMath.smooth(points.map { it.ele }, 7)
        // Thin to a drawable size.
        val step = ceil(points.size / 300.0).toInt().coerceAtLeast(1)
        val idx = points.indices.filter { it % step == 0 || it == points.lastIndex }
        val ele = idx.map { smooth[it] ?: return null }
        return ElevationProfile(idx.map { cumulative[it] }, ele)
    }
}
