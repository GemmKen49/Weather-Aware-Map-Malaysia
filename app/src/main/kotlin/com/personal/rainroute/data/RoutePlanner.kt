package com.personal.rainroute.data

import android.content.Context
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.Maneuver
import com.personal.rainroute.core.RailPath
import com.personal.rainroute.core.Route
import com.personal.rainroute.core.RouteJson
import com.personal.rainroute.core.TravelMode
import com.valhalla.config.ValhallaConfigBuilder
import com.valhalla.valhalla.Valhalla
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** All routing happens on the device. */
class RoutePlanner(private val context: Context, private val files: OfflineFiles) {
    private val lock = Mutex()
    private var engine: Valhalla? = null

    suspend fun reset() = lock.withLock {
        engine?.close()
        engine = null
    }

    suspend fun plan(from: LatLon, to: LatLon, mode: TravelMode, avoidTolls: Boolean): Route {
        require(Geo.inPeninsula(from) && Geo.inPeninsula(to)) { "Both ends must be in Peninsular Malaysia" }
        return withContext(Dispatchers.Default) {
            lock.withLock {
                val costing = mode.costing
                if (costing != null) road(from, to, mode, costing, avoidTolls) else rail(from, to)
            }
        }
    }

    private fun road(from: LatLon, to: LatLon, mode: TravelMode, costing: String, avoidTolls: Boolean): Route {
        check(files.has(OfflineKind.ROUTING)) { "Import the offline routing file in Settings first" }
        val valhalla = engine ?: Valhalla(
            context,
            ValhallaConfigBuilder().withTileExtract(files.file(OfflineKind.ROUTING).absolutePath).build(),
        ).also { engine = it }
        return RouteJson.parse(valhalla.routeRaw(RouteJson.request(from, to, costing, avoidTolls)), mode)
    }

    private fun rail(from: LatLon, to: LatLon): Route {
        val network = checkNotNull(files.rail()) { "Import rail.json in Settings first" }
        val best = network.nearest(from).flatMap { a ->
            network.nearest(to).mapNotNull { b ->
                network.path(a.id, b.id)?.let { path ->
                    val walking = (Geo.distance(from, a.point) + Geo.distance(b.point, to)) * 1.3 / 1.2
                    path to path.seconds + walking
                }
            }
        }.minByOrNull { it.second }?.first
        checkNotNull(best) { "No LRT/MRT trip found with stations within 4 km of both ends" }
        return join(walk(from, best.board.point), best, walk(best.alight.point, to))
    }

    /** Street walking when routing data allows, otherwise a straight line that says so. */
    private fun walk(from: LatLon, to: LatLon): Route =
        runCatching { road(from, to, TravelMode.WALK, "pedestrian", false) }.getOrElse {
            val d = Geo.distance(from, to)
            Route(TravelMode.WALK, listOf(from, to), listOf(Maneuver("Walk (straight-line estimate)", 0)), d, d * 1.3 / 1.2)
        }

    private fun join(first: Route, path: RailPath, last: Route): Route {
        val shape = ArrayList(first.shape)
        val maneuvers = ArrayList(first.maneuvers.dropLast(if (first.maneuvers.size > 1) 1 else 0))
        path.rides.forEach { ride ->
            maneuvers.add(
                Maneuver(
                    "Board ${ride.line} at ${ride.stations.first().name}, ride ${ride.stations.size - 1} stops to ${ride.stations.last().name}",
                    shape.size,
                ),
            )
            shape.addAll(ride.stations.map { it.point })
        }
        maneuvers.add(Maneuver("Get off at ${path.alight.name}", shape.size - 1))
        val offset = shape.size
        shape.addAll(last.shape)
        maneuvers.addAll(last.maneuvers.map { it.copy(beginIndex = it.beginIndex + offset) })
        val length = Geo.cumulative(shape).last()
        return Route(TravelMode.RAIL, shape, maneuvers, length, first.durationSeconds + path.seconds + last.durationSeconds)
    }
}
