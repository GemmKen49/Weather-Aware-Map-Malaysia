package com.personal.rainroute.core

import kotlin.math.abs

data class TrackStats(
    val distanceMeters: Double,
    /** First to last fix, including stops. Zero when the points carry no times. */
    val elapsedSeconds: Long,
    /** Time spent actually moving. */
    val movingSeconds: Long,
    val ascentMeters: Double,
    val descentMeters: Double,
    val averageKmh: Double?,
    val maxKmh: Double?,
    val minElevation: Double?,
    val maxElevation: Double?,
)

object TrackMath {
    private const val MOVING_MS = 0.3 // metres per second; slower counts as standing still
    private const val GAP_S = 60 // a longer pause between fixes is a stop, not travel time
    private const val IMPLAUSIBLE_KMH = 250.0

    fun distance(points: List<TrackPoint>): Double =
        points.zipWithNext().sumOf { (a, b) -> Geo.distance(a.point, b.point) }

    /** Running average over [window] values, ignoring missing ones. GPS altitude jitters by several metres. */
    fun smooth(values: List<Double?>, window: Int = 5): List<Double?> {
        val half = window / 2
        return values.indices.map { i ->
            val near = (maxOf(0, i - half)..minOf(values.lastIndex, i + half)).mapNotNull { values[it] }
            if (values[i] == null || near.isEmpty()) null else near.average()
        }
    }

    /**
     * Total climbing and descending. Changes smaller than [threshold] metres are ignored until they add up, so
     * noise on a flat road does not count as hills.
     */
    fun climb(elevations: List<Double>, threshold: Double = 3.0): Pair<Double, Double> {
        if (elevations.size < 2) return 0.0 to 0.0
        var up = 0.0
        var down = 0.0
        var reference = elevations.first()
        for (e in elevations) {
            if (e - reference >= threshold) { up += e - reference; reference = e }
            else if (reference - e >= threshold) { down += reference - e; reference = e }
        }
        return up to down
    }

    fun stats(points: List<TrackPoint>): TrackStats {
        var moving = 0.0
        var max = 0.0
        var any = false
        points.zipWithNext().forEach { (a, b) ->
            val t0 = a.timeMs
            val t1 = b.timeMs
            if (t0 == null || t1 == null) return@forEach
            val dt = (t1 - t0) / 1000.0
            if (dt < 1) return@forEach
            val d = Geo.distance(a.point, b.point)
            val v = d / dt
            if (v * 3.6 > IMPLAUSIBLE_KMH) return@forEach
            any = true
            if (v >= MOVING_MS && dt <= GAP_S) moving += dt
            if (dt <= GAP_S) max = maxOf(max, v * 3.6)
        }
        val times = points.mapNotNull { it.timeMs }
        val elapsed = if (times.size >= 2) (times.max() - times.min()) / 1000 else 0L
        val distance = distance(points)
        val ele = smooth(points.map { it.ele }).filterNotNull()
        val (up, down) = climb(ele)
        return TrackStats(
            distance, elapsed, moving.toLong(), up, down,
            if (any && moving > 0) distance / moving * 3.6 else null,
            if (any) max else null,
            ele.minOrNull(), ele.maxOrNull(),
        )
    }

    fun durationText(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return if (h > 0) "${h} h ${m} min" else "${m} min"
    }

    fun distanceText(meters: Double): String =
        if (abs(meters) >= 1000) String.format(java.util.Locale.US, "%.1f km", meters / 1000) else "${meters.toInt()} m"
}
