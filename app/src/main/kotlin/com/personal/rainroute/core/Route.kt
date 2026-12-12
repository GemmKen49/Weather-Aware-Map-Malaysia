package com.personal.rainroute.core

import org.json.JSONArray
import org.json.JSONObject

enum class TravelMode(val label: String, val costing: String) {
    MOTORCYCLE("Motorcycle", "motorcycle"),
    CAR("Car", "auto"),
    BICYCLE("Bicycle", "bicycle"),
    WALK("Walk", "pedestrian"),
}

data class Maneuver(val instruction: String, val beginIndex: Int)

data class Route(
    val mode: TravelMode,
    val shape: List<LatLon>,
    val maneuvers: List<Maneuver>,
    val distanceMeters: Double,
    val durationSeconds: Double,
    /** True when part of the trip is on the LRT/MRT. */
    val rail: Boolean = false,
) {
    val cumulative: DoubleArray by lazy { Geo.cumulative(shape) }
}

object RouteJson {
    fun request(from: LatLon, to: LatLon, costing: String, avoidTolls: Boolean): String =
        request(listOf(from, to), costing, avoidTolls)

    /**
     * Every point after the first is a stop where a new leg begins.
     *
     * [preferMainRoads] makes car and motorcycle routes avoid narrow service and living streets when a bigger road
     * will do. [alternates] asks for that many extra routes, which Valhalla only gives for plain two-point trips.
     */
    fun request(
        points: List<LatLon>, costing: String, avoidTolls: Boolean,
        preferMainRoads: Boolean = false, alternates: Int = 0,
    ): String {
        require(points.size >= 2) { "A route needs a start and an end" }
        val body = JSONObject()
            .put(
                "locations",
                JSONArray().apply { points.forEach { put(JSONObject().put("lat", it.lat).put("lon", it.lon)) } },
            )
            .put("costing", costing)
            .put("units", "kilometers")
        val motor = costing == "auto" || costing == "motorcycle"
        val options = JSONObject()
        if (avoidTolls && motor) options.put("use_tolls", 0)
        if (preferMainRoads && motor) {
            options.put("service_penalty", 300).put("service_factor", 3).put("use_living_streets", 0).put("maneuver_penalty", 20)
        }
        if (options.length() > 0) body.put("costing_options", JSONObject().put(costing, options))
        if (alternates > 0 && points.size == 2) body.put("alternates", alternates)
        return body.toString()
    }

    fun parse(json: String, mode: TravelMode): Route = tripToRoute(JSONObject(json).getJSONObject("trip"), mode)

    /** The best route first, then any alternates Valhalla found. */
    fun parseAll(json: String, mode: TravelMode): List<Route> {
        val root = JSONObject(json)
        val routes = arrayListOf(tripToRoute(root.getJSONObject("trip"), mode))
        val alternates = root.optJSONArray("alternates")
        if (alternates != null) {
            for (i in 0 until alternates.length()) {
                val trip = alternates.optJSONObject(i)?.optJSONObject("trip") ?: continue
                runCatching { tripToRoute(trip, mode) }.getOrNull()?.let { routes.add(it) }
            }
        }
        return routes
    }

    private fun tripToRoute(trip: JSONObject, mode: TravelMode): Route {
        val legs = trip.getJSONArray("legs")
        val shape = ArrayList<LatLon>()
        val maneuvers = ArrayList<Maneuver>()
        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val offset = shape.size
            shape.addAll(Geo.decodePolyline(leg.getString("shape")))
            val list = leg.getJSONArray("maneuvers")
            for (j in 0 until list.length()) {
                val m = list.getJSONObject(j)
                maneuvers.add(Maneuver(m.getString("instruction"), offset + m.getInt("begin_shape_index")))
            }
        }
        require(shape.size >= 2) { "Route has no shape" }
        val summary = trip.getJSONObject("summary")
        return Route(mode, shape, maneuvers, summary.getDouble("length") * 1000, summary.getDouble("time"))
    }
}

data class Progress(
    val alongMeters: Double,
    val offRoute: Boolean,
    val nextInstruction: String,
    val metersToNext: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val arrived: Boolean,
    /** How far you are from the nearest point of the route. */
    val awayMeters: Double = 0.0,
)

object NavTracker {
    private const val OFF_ROUTE_M = 60.0
    private const val ARRIVE_M = 30.0

    fun progress(route: Route, position: LatLon, accuracyMeters: Float = 0f): Progress {
        val total = route.cumulative.last()
        val projection = Geo.project(position, route.shape, route.cumulative)
        val along = projection.alongMeters
        val next = route.maneuvers.firstOrNull { route.cumulative[it.beginIndex.coerceIn(0, route.shape.lastIndex)] > along + 5 }
        val nextAt = next?.let { route.cumulative[it.beginIndex.coerceIn(0, route.shape.lastIndex)] } ?: total
        val remaining = (total - along).coerceAtLeast(0.0)
        return Progress(
            alongMeters = along,
            offRoute = projection.offMeters > OFF_ROUTE_M + accuracyMeters,
            nextInstruction = next?.instruction ?: "Continue to destination",
            metersToNext = (nextAt - along).coerceAtLeast(0.0),
            remainingMeters = remaining,
            remainingSeconds = if (total > 0) route.durationSeconds * remaining / total else 0.0,
            arrived = remaining < ARRIVE_M && projection.offMeters < OFF_ROUTE_M,
            awayMeters = projection.offMeters,
        )
    }
}
