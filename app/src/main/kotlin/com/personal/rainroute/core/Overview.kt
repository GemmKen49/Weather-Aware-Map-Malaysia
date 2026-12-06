package com.personal.rainroute.core

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class CurrentWeather(
    val temperature: Int, val feelsLike: Int, val humidity: Int, val windKmh: Int,
    val rainMm: Double, val code: Int, val isDay: Boolean,
    /** Direction the wind comes FROM, in degrees; null when the saved copy predates this field. */
    val windFrom: Int? = null,
    val gustKmh: Int? = null,
    val pressureHpa: Int? = null,
    val cloudPercent: Int? = null,
    val visibilityKm: Double? = null,
    val uvIndex: Double? = null,
)

data class HourWeather(
    val time: Long, val temperature: Int, val rainChance: Int, val code: Int,
    val windKmh: Int? = null, val rainMm: Double? = null,
)

data class DayWeather(
    val time: Long, val min: Int, val max: Int, val rainChance: Int, val code: Int,
    val rainMm: Double? = null, val uvMax: Double? = null, val sunrise: Long? = null, val sunset: Long? = null,
)

/** Pollutants in micrograms per cubic metre; [aqi] is the US AQI scale. */
data class AirQuality(
    val aqi: Int, val pm25: Double, val pm10: Double, val ozone: Double,
    val no2: Double, val so2: Double, val co: Double,
) {
    /** 0 good, 1 moderate, 2 unhealthy for sensitive groups, 3 unhealthy, 4 very unhealthy, 5 hazardous. */
    val level: Int get() = when {
        aqi <= 50 -> 0
        aqi <= 100 -> 1
        aqi <= 150 -> 2
        aqi <= 200 -> 3
        aqi <= 300 -> 4
        else -> 5
    }
    val label: String get() = listOf("Good", "Moderate", "Unhealthy for sensitive groups", "Unhealthy", "Very unhealthy", "Hazardous")[level]
    val advice: String get() = listOf(
        "Air is clean.",
        "Fine for most people. Unusually sensitive people may notice it.",
        "Children, older people and anyone with asthma should limit long outdoor effort.",
        "Everyone should cut back on outdoor exertion. A mask helps.",
        "Stay indoors where you can. Wear a mask outside.",
        "Avoid going outside.",
    )[level]
}

/** Rain that fell in one past hour (model analysis, not a gauge). */
data class HourRain(val time: Long, val millimeters: Double)

data class Overview(
    val current: CurrentWeather,
    val hours: List<HourWeather>,
    val days: List<DayWeather>,
    val air: AirQuality? = null,
    val history: List<HourRain> = emptyList(),
)

object WeatherText {
    private val MALAYSIA = ZoneOffset.ofHours(8)

    private fun f(v: Double) = String.format(Locale.US, "%.3f", v)

    fun url(p: LatLon): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${f(p.lat)}&longitude=${f(p.lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m," +
            "wind_direction_10m,wind_gusts_10m,pressure_msl,cloud_cover,is_day" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,visibility,uv_index" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,uv_index_max,sunrise,sunset" +
            "&timezone=Asia%2FKuala_Lumpur&timeformat=unixtime&forecast_days=7&past_days=1"

    fun airUrl(p: LatLon): String =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${f(p.lat)}&longitude=${f(p.lon)}" +
            "&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide" +
            "&timezone=Asia%2FKuala_Lumpur&timeformat=unixtime"

    /** Null when the response has no usable air quality index (the model has gaps). */
    fun parseAir(json: String?): AirQuality? {
        if (json.isNullOrBlank()) return null
        val c = runCatching { JSONObject(json).optJSONObject("current") }.getOrNull() ?: return null
        if (c.isNull("us_aqi") || !c.has("us_aqi")) return null
        return AirQuality(
            c.getDouble("us_aqi").roundToInt(),
            c.optDouble("pm2_5", 0.0), c.optDouble("pm10", 0.0), c.optDouble("ozone", 0.0),
            c.optDouble("nitrogen_dioxide", 0.0), c.optDouble("sulphur_dioxide", 0.0), c.optDouble("carbon_monoxide", 0.0),
        )
    }

    private fun org.json.JSONArray?.num(i: Int): Double? =
        if (this == null || i >= length() || isNull(i)) null else optDouble(i).takeIf { !it.isNaN() }

    fun parse(json: String, nowEpochSeconds: Long, airJson: String? = null): Overview {
        val root = JSONObject(json)
        val c = root.getJSONObject("current")
        val h = root.getJSONObject("hourly")
        val hTime = h.getJSONArray("time")
        val indexes = (0 until hTime.length()).filter { hTime.getLong(it) > nowEpochSeconds - 3600 }.take(24)
        val first = indexes.firstOrNull()
        val history = (0 until hTime.length()).filter { hTime.getLong(it) <= nowEpochSeconds && hTime.getLong(it) > nowEpochSeconds - 24 * 3600 }
            .map { HourRain(hTime.getLong(it), h.optJSONArray("precipitation").num(it) ?: 0.0) }
        val hours = indexes.map {
            HourWeather(
                hTime.getLong(it),
                h.getJSONArray("temperature_2m").optDouble(it, 0.0).roundToInt(),
                h.getJSONArray("precipitation_probability").optInt(it, 0),
                h.getJSONArray("weather_code").optInt(it, 0),
                h.optJSONArray("wind_speed_10m").num(it)?.roundToInt(),
                h.optJSONArray("precipitation").num(it),
            )
        }
        val d = root.getJSONObject("daily")
        val dTime = d.getJSONArray("time")
        val today = date(nowEpochSeconds)
        val days = (0 until dTime.length()).filter { date(dTime.getLong(it)) >= today }.map {
            DayWeather(
                dTime.getLong(it),
                d.getJSONArray("temperature_2m_min").optDouble(it, 0.0).roundToInt(),
                d.getJSONArray("temperature_2m_max").optDouble(it, 0.0).roundToInt(),
                d.getJSONArray("precipitation_probability_max").optInt(it, 0),
                d.getJSONArray("weather_code").optInt(it, 0),
                d.optJSONArray("precipitation_sum").num(it),
                d.optJSONArray("uv_index_max").num(it),
                d.optJSONArray("sunrise").num(it)?.toLong(),
                d.optJSONArray("sunset").num(it)?.toLong(),
            )
        }
        fun now(name: String): Double? = if (c.has(name) && !c.isNull(name)) c.getDouble(name) else null
        val current = CurrentWeather(
            c.getDouble("temperature_2m").roundToInt(),
            c.getDouble("apparent_temperature").roundToInt(),
            c.optInt("relative_humidity_2m"),
            c.optDouble("wind_speed_10m", 0.0).roundToInt(),
            c.optDouble("precipitation", 0.0),
            c.optInt("weather_code"),
            c.optInt("is_day", 1) == 1,
            now("wind_direction_10m")?.roundToInt(),
            now("wind_gusts_10m")?.roundToInt(),
            now("pressure_msl")?.roundToInt(),
            now("cloud_cover")?.roundToInt(),
            first?.let { h.optJSONArray("visibility").num(it) }?.let { it / 1000.0 },
            first?.let { h.optJSONArray("uv_index").num(it) },
        )
        return Overview(current, hours, days, parseAir(airJson), history)
    }

    /**
     * What the hourly forecast says about the next few hours. Hourly data, so it can't say "in 10 minutes".
     */
    fun rainSoon(o: Overview, nowEpochSeconds: Long, lookAheadHours: Int = 3): String {
        fun wet(h: HourWeather) = Rain.forecastLevel(HourForecast(h.time, h.rainMm ?: 0.0, h.rainChance, h.code)) != RainLevel.DRY
        val ahead = o.hours.filter { it.time > nowEpochSeconds - 1800 && it.time <= nowEpochSeconds + lookAheadHours * 3600L }
        val now = o.current.rainMm >= 0.2
        val firstWet = ahead.firstOrNull { wet(it) }
        val firstDry = ahead.firstOrNull { !wet(it) }
        return when {
            now && firstDry != null -> "Raining now. Looks like it eases around ${hour(firstDry.time)}."
            now -> "Raining now, and the next $lookAheadHours hours stay wet."
            firstWet != null -> {
                val level = Rain.forecastLevel(HourForecast(firstWet.time, firstWet.rainMm ?: 0.0, firstWet.rainChance, firstWet.code))
                "${level.name.lowercase().replaceFirstChar { it.uppercase() }} rain likely around ${hour(firstWet.time)} (${firstWet.rainChance}% chance)."
            }
            else -> "No rain expected in the next $lookAheadHours hours."
        }
    }

    fun uvLabel(uv: Double): String = when {
        uv < 3 -> "Low"
        uv < 6 -> "Moderate"
        uv < 8 -> "High"
        uv < 11 -> "Very high"
        else -> "Extreme"
    }

    private fun date(epoch: Long) = Instant.ofEpochSecond(epoch).atOffset(MALAYSIA).toLocalDate()

    fun hour(epoch: Long): String =
        DateTimeFormatter.ofPattern("HH:mm", Locale.US).format(Instant.ofEpochSecond(epoch).atOffset(MALAYSIA))

    fun day(epoch: Long, nowEpochSeconds: Long): String =
        if (date(epoch) == date(nowEpochSeconds)) "Today"
        else DateTimeFormatter.ofPattern("EEE", Locale.US).format(date(epoch))

    fun label(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        61, 80 -> "Light rain"
        63, 81 -> "Rain"
        65, 66, 67, 82 -> "Heavy rain"
        in 95..99 -> "Thunderstorm"
        else -> "Cloudy"
    }

    fun icon(code: Int, isDay: Boolean = true): String = when (code) {
        0, 1 -> if (isDay) "☀️" else "🌙"
        2 -> if (isDay) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67, in 80..82 -> "🌧️"
        in 95..99 -> "⛈️"
        else -> "☁️"
    }
}
