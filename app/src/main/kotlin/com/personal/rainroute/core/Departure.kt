package com.personal.rainroute.core

/** How wet it would be to set off [offsetMinutes] from now, judged from the hourly forecast alone. */
data class DepartureOption(val offsetMinutes: Int, val worst: RainLevel, val wetKm: Double, val score: Double) {
    val label: String
        get() = when {
            offsetMinutes == 0 -> "Now"
            offsetMinutes < 60 -> "+$offsetMinutes min"
            offsetMinutes % 60 == 0 -> "+${offsetMinutes / 60} h"
            else -> "+${offsetMinutes / 60} h ${offsetMinutes % 60} min"
        }
}

/** The "when should I leave" planner: the same route and forecast, with the start time slid later. */
object Departure {
    val OFFSETS = listOf(0, 15, 30, 45, 60, 90, 120, 150, 180)

    private fun weight(level: RainLevel) = when (level) {
        RainLevel.DRY -> 0.0
        RainLevel.LIGHT -> 1.0
        RainLevel.MODERATE -> 3.0
        RainLevel.HEAVY -> 6.0
    }

    /** Samples for a departure [offsetMinutes] later: each arrival time moves, the places stay the same. */
    fun samples(points: List<RoutePoint>, forecasts: List<List<HourForecast>>, offsetMinutes: Int): List<RainSample> =
        points.mapIndexed { i, p ->
            val shifted = p.copy(etaEpochSeconds = p.etaEpochSeconds + offsetMinutes * 60L)
            RainSample(shifted, null, forecasts.getOrNull(i)?.let { Rain.hourFor(it, shifted.etaEpochSeconds) })
        }

    fun options(points: List<RoutePoint>, forecasts: List<List<HourForecast>>, offsets: List<Int> = OFFSETS): List<DepartureOption> {
        if (points.size < 2) return emptyList()
        val spacingKm = (points.last().alongMeters - points.first().alongMeters) / 1000 / (points.size - 1)
        return offsets.map { offset ->
            val levels = samples(points, forecasts, offset).map { it.forecastLevel }
            DepartureOption(
                offset,
                levels.maxOrNull() ?: RainLevel.DRY,
                levels.count { it != RainLevel.DRY } * spacingKm,
                levels.sumOf { weight(it) } * spacingKm,
            )
        }
    }

    /** The driest option; when several are equally dry, the earliest one. */
    fun best(options: List<DepartureOption>): DepartureOption? {
        val lowest = options.minOfOrNull { it.score } ?: return null
        return options.first { it.score <= lowest + 0.01 }
    }
}
