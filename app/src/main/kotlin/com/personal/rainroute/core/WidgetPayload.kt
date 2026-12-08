package com.personal.rainroute.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * The weather snapshot RainRoute hands to other apps of mine (the home screen), as compact JSON.
 * Everything is already worked out here (labels, icons) so the reader needs no weather logic of its own.
 * Changing a field's meaning needs a new [VERSION]; adding fields does not.
 */
object WidgetPayload {
    const val VERSION = 1

    private const val OFFSET = 8 * 3600L

    private fun isDayAt(epoch: Long): Boolean = Math.floorMod(epoch + OFFSET, 86_400L) / 3600 in 6..18

    fun build(
        area: String, fetchedAt: Long, stale: Boolean, o: Overview, warning: String?,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000,
    ): String {
        val c = o.current
        val current = JSONObject()
            .put("temp", c.temperature).put("feels", c.feelsLike).put("humidity", c.humidity)
            .put("wind", c.windKmh).put("rainMm", c.rainMm).put("code", c.code)
            .put("label", WeatherText.label(c.code)).put("icon", WeatherText.icon(c.code, c.isDay))
            .put("isDay", c.isDay)
        c.windFrom?.let { current.put("windFrom", it).put("windDir", Geo.cardinal(it.toDouble())) }
        c.gustKmh?.let { current.put("gust", it) }
        c.pressureHpa?.let { current.put("pressure", it) }
        c.cloudPercent?.let { current.put("cloud", it) }
        c.visibilityKm?.let { current.put("visibility", it) }
        c.uvIndex?.let { current.put("uv", it) }

        val hours = JSONArray()
        o.allHours.ifEmpty { o.hours }.forEach { h ->
            val e = JSONObject().put("t", h.time).put("temp", h.temperature).put("rain", h.rainChance)
                .put("code", h.code).put("icon", WeatherText.icon(h.code, isDayAt(h.time)))
            h.feelsLike?.let { e.put("feels", it) }
            h.windKmh?.let { e.put("wind", it) }
            h.gustKmh?.let { e.put("gust", it) }
            h.uvIndex?.let { e.put("uv", it) }
            h.rainMm?.let { e.put("mm", it) }
            hours.put(e)
        }
        val days = JSONArray()
        o.days.forEach { d ->
            days.put(
                JSONObject().put("t", d.time).put("min", d.min).put("max", d.max).put("rain", d.rainChance)
                    .put("code", d.code).put("icon", WeatherText.icon(d.code, true))
                    .put("day", WeatherText.day(d.time, nowEpochSeconds)),
            )
        }
        val root = JSONObject()
            .put("v", VERSION).put("area", area).put("fetchedAt", fetchedAt).put("stale", stale)
            .put("now", nowEpochSeconds).put("current", current).put("hours", hours).put("days", days)
        o.air?.let { a ->
            val ah = JSONArray()
            a.all.ifEmpty { a.hourly }.forEach { ah.put(JSONArray().put(it.time).put(it.aqi)) }
            root.put("air", JSONObject().put("aqi", a.aqi).put("label", a.label).put("hourly", ah))
        }
        if (!warning.isNullOrBlank()) root.put("warning", warning)
        return root.toString()
    }
}
