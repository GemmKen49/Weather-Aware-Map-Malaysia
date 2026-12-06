package com.personal.rainroute.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class RainLevel { DRY, LIGHT, MODERATE, HEAVY }

data class RoutePoint(val point: LatLon, val alongMeters: Double, val etaEpochSeconds: Long)

data class HourForecast(
    val time: Long, val millimeters: Double, val probability: Int, val code: Int,
    val temperature: Double? = null, val windKmh: Double? = null,
)

/** One stop along the planned route, for the "weather along the route" list. */
data class RouteWeatherLine(val km: Int, val etaEpochSeconds: Long, val level: RainLevel, val temperature: Int?, val windKmh: Int?)

data class RainSample(
    val at: RoutePoint,
    val radarNow: RainLevel?,
    val forecast: HourForecast?,
) {
    val forecastLevel: RainLevel get() = forecast?.let { Rain.forecastLevel(it) } ?: RainLevel.DRY

    /** Radar shows the present, so it only counts for places reached soon. */
    fun level(nowEpochSeconds: Long): RainLevel {
        val soon = at.etaEpochSeconds - nowEpochSeconds <= Rain.RADAR_HORIZON_S
        val radar = if (soon) radarNow ?: RainLevel.DRY else RainLevel.DRY
        return maxOf(radar, forecastLevel)
    }
}

data class RouteSegment(val shape: List<LatLon>, val level: RainLevel)

object Rain {
    const val RADAR_HORIZON_S = 30 * 60L

    /** Points spread along the part of the route still ahead, each with its expected arrival time. */
    fun sample(
        route: Route,
        fromMeters: Double,
        nowEpochSeconds: Long,
        spacingMeters: Double = 4000.0,
        maxPoints: Int = 20,
    ): List<RoutePoint> {
        val total = route.cumulative.last()
        val start = fromMeters.coerceIn(0.0, total)
        val remaining = total - start
        val steps = if (remaining <= 0) 0 else ceil(remaining / spacingMeters).toInt().coerceIn(1, maxPoints - 1)
        val speed = if (route.durationSeconds > 0 && total > 0) total / route.durationSeconds else 8.0
        return (0..steps).map { i ->
            val along = if (steps == 0) start else start + remaining * i / steps
            RoutePoint(
                Geo.pointAt(route.shape, route.cumulative, along),
                along,
                nowEpochSeconds + ((along - start) / speed).toLong(),
            )
        }
    }

    /** Splits the route at the sample points so each piece can be coloured by its rain level. */
    fun colourSegments(route: Route, samples: List<RainSample>, nowEpochSeconds: Long): List<RouteSegment> {
        val cumulative = route.cumulative
        val sorted = samples.sortedBy { it.at.alongMeters }
        if (sorted.isEmpty()) return listOf(RouteSegment(route.shape, RainLevel.DRY))
        val out = ArrayList<RouteSegment>()
        fun add(from: Double, to: Double, level: RainLevel) {
            if (to - from > 1.0) out.add(RouteSegment(Geo.slice(route.shape, cumulative, from, to), level))
        }
        add(0.0, sorted.first().at.alongMeters, RainLevel.DRY)
        for (i in 0 until sorted.size - 1) {
            add(
                sorted[i].at.alongMeters, sorted[i + 1].at.alongMeters,
                maxOf(sorted[i].level(nowEpochSeconds), sorted[i + 1].level(nowEpochSeconds)),
            )
        }
        add(sorted.last().at.alongMeters, cumulative.last(), RainLevel.DRY)
        return out
    }

    fun forecastUrl(points: List<LatLon>): String {
        fun join(values: List<Double>) = values.joinToString(",") { String.format(Locale.US, "%.3f", it) }
        return "https://api.open-meteo.com/v1/forecast?latitude=${join(points.map { it.lat })}" +
            "&longitude=${join(points.map { it.lon })}" +
            "&hourly=precipitation,precipitation_probability,weather_code,temperature_2m,wind_speed_10m&timeformat=unixtime&forecast_days=2"
    }

    /** One list of hours per requested point. A single point returns an object, several an array. */
    fun parseForecast(json: String): List<List<HourForecast>> {
        val trimmed = json.trim()
        val array = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONArray().put(JSONObject(trimmed))
        return (0 until array.length()).map { i ->
            val hourly = array.getJSONObject(i).getJSONObject("hourly")
            val time = hourly.getJSONArray("time")
            val mm = hourly.getJSONArray("precipitation")
            val probability = hourly.getJSONArray("precipitation_probability")
            val code = hourly.getJSONArray("weather_code")
            val temperature = hourly.optJSONArray("temperature_2m")
            val wind = hourly.optJSONArray("wind_speed_10m")
            fun num(a: JSONArray?, j: Int) = if (a == null || a.isNull(j)) null else a.optDouble(j).takeIf { !it.isNaN() }
            (0 until time.length()).map { j ->
                HourForecast(time.getLong(j), mm.optDouble(j, 0.0), probability.optInt(j, 0), code.optInt(j, 0), num(temperature, j), num(wind, j))
            }
        }
    }

    /** Open-Meteo precipitation is the total for the hour ending at the timestamp. */
    fun hourFor(hours: List<HourForecast>, eta: Long): HourForecast? =
        hours.firstOrNull { it.time >= eta && it.time - eta <= 3600 }

    fun forecastLevel(h: HourForecast): RainLevel = when {
        h.millimeters >= 7.5 || h.code in listOf(95, 96, 99) && h.millimeters >= 1.0 -> RainLevel.HEAVY
        h.millimeters >= 2.5 -> RainLevel.MODERATE
        h.millimeters >= 0.2 && h.probability >= 40 -> RainLevel.LIGHT
        else -> RainLevel.DRY
    }

    /** Approximate intensity from a RainViewer "Universal Blue" pixel (ARGB). */
    fun radarLevel(argb: Int): RainLevel {
        val a = argb ushr 24
        val r = (argb shr 16) and 0xff
        val g = (argb shr 8) and 0xff
        val b = argb and 0xff
        return when {
            a < 100 -> RainLevel.DRY
            r > 150 && b < 120 -> RainLevel.HEAVY // yellow, orange and red cores
            r > 150 && g < 120 -> RainLevel.HEAVY // magenta cores
            b > r && g < 140 -> RainLevel.MODERATE // darker blues
            b > r -> RainLevel.LIGHT
            else -> RainLevel.DRY // grey or beige: very weak echoes
        }
    }

    /** Rain, temperature and wind at each sample point, in driving order. Distances count from the first sample. */
    fun alongRoute(samples: List<RainSample>, nowEpochSeconds: Long): List<RouteWeatherLine> {
        val sorted = samples.sortedBy { it.at.alongMeters }
        val start = sorted.firstOrNull()?.at?.alongMeters ?: return emptyList()
        return sorted.map {
            RouteWeatherLine(
                ((it.at.alongMeters - start) / 1000).roundToInt(), it.at.etaEpochSeconds, it.level(nowEpochSeconds),
                it.forecast?.temperature?.roundToInt(), it.forecast?.windKmh?.roundToInt(),
            )
        }
    }

    /** "26–31°, wind up to 24 km/h", or null when the forecast had no temperature or wind. */
    fun conditions(lines: List<RouteWeatherLine>): String? {
        val temps = lines.mapNotNull { it.temperature }
        val winds = lines.mapNotNull { it.windKmh }
        val parts = ArrayList<String>()
        if (temps.isNotEmpty()) parts.add(if (temps.min() == temps.max()) "${temps.min()}°" else "${temps.min()}–${temps.max()}°")
        if (winds.isNotEmpty()) parts.add("wind up to ${winds.max()} km/h")
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    fun summary(samples: List<RainSample>, nowEpochSeconds: Long): String {
        if (samples.isEmpty()) return "No rain data"
        val start = samples.first().at.alongMeters
        val wet = samples.firstOrNull { it.level(nowEpochSeconds) != RainLevel.DRY }
            ?: return "No rain expected along the route"
        val worst = samples.maxOf { it.level(nowEpochSeconds) }
        val km = ((wet.at.alongMeters - start) / 1000).roundToInt()
        val minutes = ((wet.at.etaEpochSeconds - nowEpochSeconds) / 60).coerceAtLeast(0)
        val seen = wet.at.etaEpochSeconds - nowEpochSeconds <= RADAR_HORIZON_S &&
            (wet.radarNow ?: RainLevel.DRY) != RainLevel.DRY
        val source = if (seen) "on radar now" else "forecast"
        val where = if (km <= 0) "where you are" else "in about $km km ($minutes min)"
        return "${wet.level(nowEpochSeconds).name.lowercase().replaceFirstChar { it.uppercase() }} rain $where, $source." +
            if (worst > wet.level(nowEpochSeconds)) " Up to ${worst.name.lowercase()} further on." else ""
    }
}
