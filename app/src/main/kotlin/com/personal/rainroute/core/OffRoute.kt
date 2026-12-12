package com.personal.rainroute.core

enum class OffRouteAction { NONE, TURN_BACK, REROUTE }

/**
 * Decides what to do when you leave the route: first ask you to turn back (you may just have missed a turn or
 * be taking a shortcut), and only plan a new route if you keep going the other way.
 *
 * Call [update] on every fix. [REROUTE][OffRouteAction.REROUTE] keeps coming until you are back on the route,
 * so the caller should rate-limit how often it actually plans.
 */
class OffRouteMonitor(
    private val confirmFixes: Int = 2,
    private val turnBackMs: Long = 15_000,
    private val extraAwayMeters: Double = 100.0,
) {
    private var fixes = 0
    private var startedAt = 0L
    private var startAway = 0.0
    private var asked = false

    fun update(offRoute: Boolean, awayMeters: Double, nowMs: Long): OffRouteAction {
        if (!offRoute) {
            reset()
            return OffRouteAction.NONE
        }
        fixes++
        if (fixes < confirmFixes) return OffRouteAction.NONE
        if (!asked) {
            asked = true
            startedAt = nowMs
            startAway = awayMeters
            return OffRouteAction.TURN_BACK
        }
        val keptGoing = awayMeters >= startAway + extraAwayMeters
        return if (nowMs - startedAt >= turnBackMs || keptGoing) OffRouteAction.REROUTE else OffRouteAction.NONE
    }

    fun reset() {
        fixes = 0
        asked = false
    }
}
