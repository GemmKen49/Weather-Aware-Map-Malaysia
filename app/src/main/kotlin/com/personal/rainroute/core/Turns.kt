package com.personal.rainroute.core

import kotlin.math.abs

/** How sharp a turn is. [degrees] is the arrow's bend: negative is left, positive is right, 180 is a U-turn. */
enum class TurnKind(val degrees: Int) {
    SHARP_LEFT(-140), LEFT(-90), SLIGHT_LEFT(-40),
    SLIGHT_RIGHT(40), RIGHT(90), SHARP_RIGHT(140),
    U_TURN_LEFT(-180), U_TURN_RIGHT(180);

    /** Name of the map icon that draws this turn. */
    val icon get() = "turn-" + name.lowercase()
}

/** A turn on the route: where it is, how it bends, and which way you are heading when you reach it. */
data class RouteTurn(val point: LatLon, val kind: TurnKind, val incomingBearing: Double, val atMeters: Double)

object Turns {
    /** Below this the road just bends and no arrow is worth drawing. */
    private const val STRAIGHT_BELOW = 25.0
    private const val LOOK_M = 30.0

    /** The kind of turn for a signed bearing change (positive is right), or null when it is close to straight. */
    fun classify(delta: Double): TurnKind? {
        val size = abs(delta)
        if (size < STRAIGHT_BELOW) return null
        val right = delta > 0
        return when {
            size >= 165 -> if (right) TurnKind.U_TURN_RIGHT else TurnKind.U_TURN_LEFT
            size >= 120 -> if (right) TurnKind.SHARP_RIGHT else TurnKind.SHARP_LEFT
            size >= 60 -> if (right) TurnKind.RIGHT else TurnKind.LEFT
            else -> if (right) TurnKind.SLIGHT_RIGHT else TurnKind.SLIGHT_LEFT
        }
    }

    /** Every turning point of [route], measured from the road geometry around each manoeuvre. */
    fun of(route: Route): List<RouteTurn> {
        val shape = route.shape
        val cumulative = route.cumulative
        val turns = ArrayList<RouteTurn>()
        for (m in route.maneuvers) {
            val i = m.beginIndex
            if (i < 1 || i >= shape.lastIndex) continue // the start and the end are not turns
            if (m.instruction.contains("destination", true) || m.instruction.contains("arrive", true)) continue
            val at = cumulative[i]
            val here = shape[i]
            val before = Geo.pointAt(shape, cumulative, at - LOOK_M)
            val after = Geo.pointAt(shape, cumulative, at + LOOK_M)
            if (Geo.distance(before, here) < 3 || Geo.distance(here, after) < 3) continue
            val incoming = Geo.bearing(before, here)
            val kind = classify(Geo.turn(incoming, Geo.bearing(here, after))) ?: continue
            turns.add(RouteTurn(here, kind, incoming, at))
        }
        return turns
    }
}
