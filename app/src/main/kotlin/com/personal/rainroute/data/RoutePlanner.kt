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

    /**
     * [useRail] drives (or cycles, or walks) to the nearest station, rides the LRT/MRT,
     * then walks to the destination. Stops are only supported for road routes.
     */
    suspend fun plan(
        from: LatLon,
        to: LatLon,
        mode: TravelMode,
        avoidTolls: Boolean,
        stops: List<LatLon> = emptyList(),
        useRail: Boolean = false,
    ): Route {
        val points = listOf(from) + stops + to
        require(points.all { Geo.inPeninsula(it) }) { "Every point must be in Peninsular Malaysia" }
        require(!(useRail && stops.isNotEmpty())) { "Stops can't be combined with LRT/MRT. Remove the stops or turn LRT/MRT off." }
        return withContext(Dispatchers.Default) {
            lock.withLock { if (useRail) rail(from, to, mode, avoidTolls) else road(points, mode, avoidTolls) }
        }
    }

    private fun road(points: List<LatLon>, mode: TravelMode, avoidTolls: Boolean): Route {
        check(files.has(OfflineKind.ROUTING)) { "Import the offline routing file in Settings first" }
        val valhalla = engine ?: Valhalla(
            context,
            ValhallaConfigBuilder().withTileExtract(files.file(OfflineKind.ROUTING).absolutePath).build(),
        ).also { engine = it }
        return RouteJson.parse(valhalla.routeRaw(RouteJson.request(points, mode.costing, avoidTolls)), mode)
    }

    private fun rail(from: LatLon, to: LatLon, mode: TravelMode, avoidTolls: Boolean): Route {
        val network = checkNotNull(files.rail()) { "Import rail.json in Settings first" }
        val driving = mode != TravelMode.WALK
        val speed = when (mode) { // rough metres per second, only used to pick between stations
            TravelMode.CAR, TravelMode.MOTORCYCLE -> 9.0
            TravelMode.BICYCLE -> 4.0
            TravelMode.WALK -> 1.2
        }
        val starts = network.nearest(from, 3, if (driving) 25_000.0 else 4_000.0)
        val ends = network.nearest(to, 3, 4_000.0)
        val best = starts.flatMap { a ->
            ends.mapNotNull { b ->
                network.path(a.id, b.id)?.let { path ->
                    val access = Geo.distance(from, path.board.point) * 1.4 / speed
                    val last = Geo.distance(path.alight.point, to) * 1.3 / 1.2
                    path to access + path.seconds + last
                }
            }
        }.minByOrNull { it.second }?.first
        checkNotNull(best) {
            val reach = if (driving) "25 km of the start" else "4 km of the start"
            "No LRT/MRT trip found with stations within $reach and 4 km of the destination"
        }
        val access = if (driving) road(listOf(from, best.board.point), mode, avoidTolls) else walk(from, best.board.point)
        return join(access, best, walk(best.alight.point, to), mode)
    }

    /** Street walking when routing data allows, otherwise a straight line that says so. */
    private fun walk(from: LatLon, to: LatLon): Route =
        runCatching { road(listOf(from, to), TravelMode.WALK, false) }.getOrElse {
            val d = Geo.distance(from, to)
            Route(TravelMode.WALK, listOf(from, to), listOf(Maneuver("Walk (straight-line estimate)", 0)), d, d * 1.3 / 1.2)
        }

    private fun join(first: Route, path: RailPath, last: Route, mode: TravelMode): Route {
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
        return Route(mode, shape, maneuvers, length, first.durationSeconds + path.seconds + last.durationSeconds, rail = true)
    }
}
