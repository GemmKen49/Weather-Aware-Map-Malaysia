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
)

data class HourWeather(val time: Long, val temperature: Int, val rainChance: Int, val code: Int)

data class DayWeather(val time: Long, val min: Int, val max: Int, val rainChance: Int, val code: Int)

data class Overview(val current: CurrentWeather, val hours: List<HourWeather>, val days: List<DayWeather>)

object WeatherText {
    private val MALAYSIA = ZoneOffset.ofHours(8)

    fun url(p: LatLon): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${String.format(Locale.US, "%.3f", p.lat)}" +
            "&longitude=${String.format(Locale.US, "%.3f", p.lon)}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m,is_day" +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=Asia%2FKuala_Lumpur&timeformat=unixtime&forecast_days=7"

    fun parse(json: String, nowEpochSeconds: Long): Overview {
        val root = JSONObject(json)
        val c = root.getJSONObject("current")
        val current = CurrentWeather(
            c.getDouble("temperature_2m").roundToInt(),
            c.getDouble("apparent_temperature").roundToInt(),
            c.optInt("relative_humidity_2m"),
            c.optDouble("wind_speed_10m", 0.0).roundToInt(),
            c.optDouble("precipitation", 0.0),
            c.optInt("weather_code"),
            c.optInt("is_day", 1) == 1,
        )
        val h = root.getJSONObject("hourly")
        val hTime = h.getJSONArray("time")
        val hours = (0 until hTime.length()).filter { hTime.getLong(it) > nowEpochSeconds - 3600 }.take(24).map {
            HourWeather(
                hTime.getLong(it),
                h.getJSONArray("temperature_2m").optDouble(it, 0.0).roundToInt(),
                h.getJSONArray("precipitation_probability").optInt(it, 0),
                h.getJSONArray("weather_code").optInt(it, 0),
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
            )
        }
        return Overview(current, hours, days)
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
