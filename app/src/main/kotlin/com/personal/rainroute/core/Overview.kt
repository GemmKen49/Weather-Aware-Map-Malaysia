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
    val feelsLike: Int? = null, val humidity: Int? = null, val pressureHpa: Int? = null, val cloudPercent: Int? = null,
    val visibilityKm: Double? = null, val uvIndex: Double? = null, val gustKmh: Int? = null, val windFrom: Int? = null,
)

/** Forecast air quality index for one hour. */
/** One hour of air quality. The pollutants are null in saved data from before they were requested hourly. */
data class HourAqi(
    val time: Long, val aqi: Int,
    val pm25: Double? = null, val pm10: Double? = null, val ozone: Double? = null,
    val no2: Double? = null, val so2: Double? = null, val co: Double? = null,
)

data class DayWeather(
    val time: Long, val min: Int, val max: Int, val rainChance: Int, val code: Int,
    val rainMm: Double? = null, val uvMax: Double? = null, val sunrise: Long? = null, val sunset: Long? = null,
)

/** Pollutants in micrograms per cubic metre; [aqi] is the US AQI scale. */
data class AirQuality(
    val aqi: Int, val pm25: Double, val pm10: Double, val ozone: Double,
    val no2: Double, val so2: Double, val co: Double,
    val hourly: List<HourAqi> = emptyList(),
    /** Every hour the model returned, yesterday included, for the day tabs. */
    val all: List<HourAqi> = emptyList(),
    /** False for a day that only has the index, not the pollutants. */
    val hasPollutants: Boolean = true,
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

    companion object {
        /** Air quality for a whole day: averages of the hours given, or null if there are none. */
        fun forDay(hours: List<HourAqi>): AirQuality? {
            if (hours.isEmpty()) return null
            fun avg(f: (HourAqi) -> Double?) = hours.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()
            val pm25 = avg { it.pm25 }
            return AirQuality(
                hours.map { it.aqi }.average().roundToInt(),
                pm25 ?: 0.0, avg { it.pm10 } ?: 0.0, avg { it.ozone } ?: 0.0, avg { it.no2 } ?: 0.0, avg { it.so2 } ?: 0.0, avg { it.co } ?: 0.0,
                hasPollutants = pm25 != null,
            )
        }
    }
}

/** Rain that fell in one past hour (model analysis, not a gauge). */
data class HourRain(val time: Long, val millimeters: Double)

data class Overview(
    val current: CurrentWeather,
    val hours: List<HourWeather>,
    val days: List<DayWeather>,
    val air: AirQuality? = null,
    val history: List<HourRain> = emptyList(),
    /** Every hour returned, from yesterday to six days ahead, for the day tabs. [hours] is only the next 24. */
    val allHours: List<HourWeather> = emptyList(),
)

object WeatherText {
    private val MALAYSIA = ZoneOffset.ofHours(8)

    private fun f(v: Double) = String.format(Locale.US, "%.3f", v)

    fun url(p: LatLon): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${f(p.lat)}&longitude=${f(p.lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m," +
            "wind_direction_10m,wind_gusts_10m,pressure_msl,cloud_cover,is_day" +
            "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,visibility,uv_index," +
            "relative_humidity_2m,apparent_temperature,pressure_msl,cloud_cover,wind_gusts_10m,wind_direction_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,uv_index_max,sunrise,sunset" +
            "&timezone=Asia%2FKuala_Lumpur&timeformat=unixtime&forecast_days=7&past_days=1"

    fun airUrl(p: LatLon): String =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${f(p.lat)}&longitude=${f(p.lon)}" +
            "&current=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide" +
            "&hourly=us_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide" +
            "&timezone=Asia%2FKuala_Lumpur&timeformat=unixtime&forecast_days=5&past_days=1"

    /** Null when the response has no usable air quality index (the model has gaps). */
    fun parseAir(json: String?, nowEpochSeconds: Long = 0L): AirQuality? {
        if (json.isNullOrBlank()) return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val c = root.optJSONObject("current") ?: return null
        if (c.isNull("us_aqi") || !c.has("us_aqi")) return null
        val hourly = root.optJSONObject("hourly")
        val times = hourly?.optJSONArray("time")
        val values = hourly?.optJSONArray("us_aqi")
        val every = if (times == null || values == null) emptyList() else
            (0 until minOf(times.length(), values.length()))
                .filter { !values.isNull(it) }
                .map {
                    HourAqi(
                        times.getLong(it), values.getDouble(it).roundToInt(),
                        hourly.optJSONArray("pm2_5").num(it), hourly.optJSONArray("pm10").num(it), hourly.optJSONArray("ozone").num(it),
                        hourly.optJSONArray("nitrogen_dioxide").num(it), hourly.optJSONArray("sulphur_dioxide").num(it),
                        hourly.optJSONArray("carbon_monoxide").num(it),
                    )
                }
        val forecast = every.filter { it.time > nowEpochSeconds - 3600 }.take(24)
        return AirQuality(
            c.getDouble("us_aqi").roundToInt(),
            c.optDouble("pm2_5", 0.0), c.optDouble("pm10", 0.0), c.optDouble("ozone", 0.0),
            c.optDouble("nitrogen_dioxide", 0.0), c.optDouble("sulphur_dioxide", 0.0), c.optDouble("carbon_monoxide", 0.0), forecast, every,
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
        fun hourAt(it: Int) =
            HourWeather(
                hTime.getLong(it),
                h.getJSONArray("temperature_2m").optDouble(it, 0.0).roundToInt(),
                h.getJSONArray("precipitation_probability").optInt(it, 0),
                h.getJSONArray("weather_code").optInt(it, 0),
                h.optJSONArray("wind_speed_10m").num(it)?.roundToInt(),
                h.optJSONArray("precipitation").num(it),
                h.optJSONArray("apparent_temperature").num(it)?.roundToInt(),
                h.optJSONArray("relative_humidity_2m").num(it)?.roundToInt(),
                h.optJSONArray("pressure_msl").num(it)?.roundToInt(),
                h.optJSONArray("cloud_cover").num(it)?.roundToInt(),
                h.optJSONArray("visibility").num(it)?.let { v -> v / 1000.0 },
                h.optJSONArray("uv_index").num(it),
                h.optJSONArray("wind_gusts_10m").num(it)?.roundToInt(),
                h.optJSONArray("wind_direction_10m").num(it)?.roundToInt(),
            )
        val hours = indexes.map { hourAt(it) }
        val allHours = (0 until hTime.length()).map { hourAt(it) }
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
        return Overview(current, hours, days, parseAir(airJson, nowEpochSeconds), history, allHours)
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

    enum class SkyKind { CLEAR, PARTLY, CLOUDY, FOG, RAIN, STORM }

    /** Groups a WMO weather code into what the background animation should show. */
    fun sky(code: Int): SkyKind = when (code) {
        0, 1 -> SkyKind.CLEAR
        2 -> SkyKind.PARTLY
        3 -> SkyKind.CLOUDY
        45, 48 -> SkyKind.FOG
        in 51..67, in 80..82 -> SkyKind.RAIN
        in 95..99 -> SkyKind.STORM
        else -> SkyKind.CLOUDY
    }

    /** Beaufort description of a wind speed in km/h. */
    fun beaufort(kmh: Double): String = when {
        kmh < 1 -> "Calm"
        kmh < 6 -> "Light air"
        kmh < 12 -> "Light breeze"
        kmh < 20 -> "Gentle breeze"
        kmh < 29 -> "Moderate breeze"
        kmh < 39 -> "Fresh breeze"
        kmh < 50 -> "Strong breeze"
        kmh < 62 -> "Near gale"
        kmh < 75 -> "Gale"
        kmh < 89 -> "Strong gale"
        kmh < 103 -> "Storm"
        kmh < 118 -> "Violent storm"
        else -> "Hurricane force"
    }

    /** Pressure change over the next six hours: Rising, Falling or Steady (2 hPa or more counts). */
    fun pressureTrend(hours: List<HourWeather>): String {
        val values = hours.mapNotNull { it.pressureHpa }
        if (values.size < 7) return "Steady"
        val change = values[6] - values[0]
        return when {
            change >= 2 -> "Rising"
            change <= -2 -> "Falling"
            else -> "Steady"
        }
    }

    fun duration(seconds: Long): String = "${seconds / 3600} h %02d min".format((seconds % 3600) / 60)

    fun visibilityLabel(km: Double): String = when {
        km < 1 -> "Fog"
        km < 4 -> "Poor, hazy"
        km < 10 -> "Moderate"
        else -> "Good"
    }

    fun humidityLabel(percent: Int): String = when {
        percent < 30 -> "Dry"
        percent < 60 -> "Comfortable"
        percent < 80 -> "Humid"
        else -> "Very humid"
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

/** The rain chance alert: one notification when the chance reaches the limit, then quiet until it has dropped below it. */
object RainChance {
    /** The hour with the highest rain chance in the next [lookAheadHours] hours (ties go to the earliest), or null. */
    fun peak(o: Overview, nowEpochSeconds: Long, lookAheadHours: Int = 3): HourWeather? =
        o.hours.filter { it.time > nowEpochSeconds - 1800 && it.time <= nowEpochSeconds + lookAheadHours * 3600L }
            .maxByOrNull { it.rainChance }

    /** Whether to notify, and the new remembered state: [alerted] is whether the last check was already at or above the limit. */
    fun decide(chance: Int, threshold: Int, alerted: Boolean): Pair<Boolean, Boolean> =
        if (chance >= threshold) (!alerted) to true else false to false
}

/** Stands in for "right now" when another day is picked: the day's averages, and the total for rain. */
object DaySummary {
    fun of(hours: List<HourWeather>, base: CurrentWeather): CurrentWeather {
        if (hours.isEmpty()) return base
        fun avg(f: (HourWeather) -> Double?): Int? = hours.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val noon = hours.minByOrNull { kotlin.math.abs(it.time - Days.startOf(it.time) - 12 * 3600L) } ?: hours.first()
        return CurrentWeather(
            temperature = avg { it.temperature.toDouble() } ?: base.temperature,
            feelsLike = avg { it.feelsLike?.toDouble() } ?: base.feelsLike,
            humidity = avg { it.humidity?.toDouble() } ?: base.humidity,
            windKmh = avg { it.windKmh?.toDouble() } ?: base.windKmh,
            rainMm = hours.sumOf { it.rainMm ?: 0.0 },
            code = noon.code,
            isDay = true,
            windFrom = noon.windFrom,
            gustKmh = avg { it.gustKmh?.toDouble() },
            pressureHpa = avg { it.pressureHpa?.toDouble() },
            cloudPercent = avg { it.cloudPercent?.toDouble() },
            visibilityKm = hours.mapNotNull { it.visibilityKm }.takeIf { it.isNotEmpty() }?.average(),
            uvIndex = hours.mapNotNull { it.uvIndex }.takeIf { it.isNotEmpty() }?.average(),
        )
    }
}

/** One tab of the day picker: Yesterday, Today, Tomorrow, then weekday names. [start] is that day's midnight in Malaysia. */
data class DayTab(val offset: Int, val label: String, val start: Long)

object Days {
    private val MALAYSIA = ZoneOffset.ofHours(8)
    const val DAY = 86_400L

    fun startOf(epochSeconds: Long): Long = Instant.ofEpochSecond(epochSeconds).atOffset(MALAYSIA).toLocalDate().atStartOfDay(MALAYSIA).toEpochSecond()

    /** Yesterday to six days ahead, but only days that have hourly data in [all]. */
    fun tabs(all: List<HourWeather>, nowEpochSeconds: Long): List<DayTab> = tabsFor(all.map { it.time }, nowEpochSeconds)

    /** The same for any list of hourly timestamps, so a page can offer only the days its own data covers. */
    fun tabsFor(times: List<Long>, nowEpochSeconds: Long): List<DayTab> {
        val today = startOf(nowEpochSeconds)
        return (-1..6).mapNotNull { offset ->
            val start = today + offset * DAY
            if (times.none { it >= start && it < start + DAY }) return@mapNotNull null
            val label = when (offset) {
                -1 -> "Yesterday"
                0 -> "Today"
                1 -> "Tomorrow"
                else -> java.time.format.DateTimeFormatter.ofPattern("EEEE", Locale.US).format(Instant.ofEpochSecond(start).atOffset(MALAYSIA))
            }
            DayTab(offset, label, start)
        }
    }

    /** The hours of one day, midnight to midnight. */
    fun hoursOn(all: List<HourWeather>, start: Long): List<HourWeather> = all.filter { it.time >= start && it.time < start + DAY }

    fun airOn(all: List<HourAqi>, start: Long): List<HourAqi> = all.filter { it.time >= start && it.time < start + DAY }

    /** The day plus the next day's midnight, so a graph can run to 24:00. The extra point is only there if the data has it. */
    fun hoursWithEnd(all: List<HourWeather>, start: Long): List<HourWeather> =
        hoursOn(all, start) + listOfNotNull(all.firstOrNull { it.time == start + DAY })

    fun airWithEnd(all: List<HourAqi>, start: Long): List<HourAqi> =
        airOn(all, start) + listOfNotNull(all.firstOrNull { it.time == start + DAY })
}
