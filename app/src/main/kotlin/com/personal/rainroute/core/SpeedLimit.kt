package com.personal.rainroute.core

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** A stretch of road with a posted limit in km/h. */
data class LimitWay(val shape: List<LatLon>, val kmh: Int)

/**
 * Speed limits from OpenStreetMap's road tags, fetched through the Overpass service for the part of the route just
 * ahead. They are online-only and only as complete as the map: many roads carry no limit, and then none is shown.
 */
object SpeedLimit {
    private const val NEAR_M = 30.0

    fun url(points: List<LatLon>): String {
        val coords = points.joinToString(",") { String.format(Locale.US, "%.5f,%.5f", it.lat, it.lon) }
        val query = "[out:json][timeout:8];way(around:20,$coords)[\"highway\"][\"maxspeed\"];out tags geom;"
        return "https://overpass-api.de/api/interpreter?data=" + URLEncoder.encode(query, "UTF-8")
    }

    /** "60", "60 km/h" and "40 mph" give a number; "none", "signals" and country codes such as "MY:urban" do not. */
    fun parseMaxspeed(tag: String): Int? {
        val t = tag.trim().lowercase()
        val number = Regex("^(\\d{1,3})\\s*(km/h|kph|mph)?$").find(t) ?: return null
        val value = number.groupValues[1].toInt()
        val kmh = if (number.groupValues[2] == "mph") Math.round(value * 1.609344).toInt() else value
        return kmh.takeIf { it in 5..140 }
    }

    fun parse(json: String): List<LimitWay> {
        val elements = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        return (0 until elements.length()).mapNotNull { i ->
            val e = elements.optJSONObject(i) ?: return@mapNotNull null
            val limit = parseMaxspeed(e.optJSONObject("tags")?.optString("maxspeed").orEmpty()) ?: return@mapNotNull null
            val geometry = e.optJSONArray("geometry") ?: return@mapNotNull null
            val shape = (0 until geometry.length()).mapNotNull { j ->
                geometry.optJSONObject(j)?.let { LatLon(it.getDouble("lat"), it.getDouble("lon")) }
            }
            if (shape.size < 2) null else LimitWay(shape, limit)
        }
    }

    /** The limit of the nearest known road within [NEAR_M] of [at], or null. */
    fun at(ways: List<LimitWay>, at: LatLon): Int? = ways
        .map { it to Geo.project(at, it.shape, Geo.cumulative(it.shape)).offMeters }
        .filter { it.second <= NEAR_M }
        .minByOrNull { it.second }?.first?.kmh
}
