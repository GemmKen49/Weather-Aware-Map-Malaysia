package com.personal.rainroute.trip

import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.Progress
import com.personal.rainroute.core.Route
import com.personal.rainroute.data.RouteRain
import kotlinx.coroutines.flow.MutableStateFlow

data class TripState(
    val active: Boolean = false,
    val destinationName: String = "",
    val destination: LatLon? = null,
    val stops: List<LatLon> = emptyList(),
    val route: Route? = null,
    val position: LatLon? = null,
    val progress: Progress? = null,
    val rain: RouteRain? = null,
    /** Speed from the GPS, and the posted limit of the road if it is known. */
    val speedKmh: Double? = null,
    val speedLimit: Int? = null,
    val message: String? = null,
    /** Road already driven on earlier routes of this trip, kept when a reroute replaces the route. */
    val driven: List<LatLon> = emptyList(),
)

/** The single source of truth shared between the trip service and the screens. */
object Trip {
    val state = MutableStateFlow(TripState())
}
