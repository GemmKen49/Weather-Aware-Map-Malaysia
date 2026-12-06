package com.personal.rainroute.core

import org.json.JSONObject
import java.util.PriorityQueue

data class Station(val id: String, val name: String, val point: LatLon)

/** [shape] is the real track between the two stations; empty means "unknown, draw a straight line". */
data class RailEdge(
    val from: String,
    val to: String,
    val seconds: Double,
    val line: String,
    val shape: List<LatLon> = emptyList(),
)

data class RailRide(val line: String, val stations: List<Station>, val shape: List<LatLon> = stations.map { it.point })

data class RailPath(val rides: List<RailRide>, val seconds: Double) {
    val board: Station get() = rides.first().stations.first()
    val alight: Station get() = rides.last().stations.last()
}

class RailNetwork(val stations: List<Station>, edges: List<RailEdge>) {
    private data class State(val station: String, val line: String)

    private val byId = stations.associateBy { it.id }
    private val links: Map<String, List<RailEdge>>

    init {
        val transfers = ArrayList<RailEdge>()
        for (a in stations) for (b in stations) {
            if (a.id == b.id) continue
            val d = Geo.distance(a.point, b.point)
            if (d <= TRANSFER_RADIUS_M) transfers.add(RailEdge(a.id, b.id, d / WALK_MPS + TRANSFER_PENALTY_S, WALK))
        }
        links = (edges.filter { it.from in byId && it.to in byId } + transfers).groupBy { it.from }
    }

    fun nearest(p: LatLon, count: Int = 3, maxMeters: Double = 4000.0): List<Station> =
        stations.map { it to Geo.distance(p, it.point) }
            .filter { it.second <= maxMeters }
            .sortedBy { it.second }
            .take(count)
            .map { it.first }

    /** Fastest ride between two stations. State includes the line so boarding waits are counted. */
    fun path(fromId: String, toId: String): RailPath? {
        if (fromId == toId || fromId !in byId || toId !in byId) return null
        val start = State(fromId, WALK)
        val cost = HashMap<State, Double>().apply { put(start, 0.0) }
        val previous = HashMap<State, State>()
        val via = HashMap<State, RailEdge>()
        val queue = PriorityQueue<Pair<Double, State>>(compareBy { it.first })
        queue.add(0.0 to start)
        while (queue.isNotEmpty()) {
            val (c, state) = queue.poll()!!
            if (c > (cost[state] ?: Double.MAX_VALUE)) continue
            if (state.station == toId && state.line != WALK) return rebuild(generateSequence(state) { previous[it] }.toList().reversed(), via, c)
            for (edge in links[state.station].orEmpty()) {
                val boarding = if (edge.line != WALK && edge.line != state.line) BOARDING_WAIT_S else 0.0
                val next = State(edge.to, edge.line)
                val total = c + edge.seconds + boarding
                if (total < (cost[next] ?: Double.MAX_VALUE)) {
                    cost[next] = total
                    previous[next] = state
                    via[next] = edge
                    queue.add(total to next)
                }
            }
        }
        return null
    }

    private fun rebuild(states: List<State>, via: Map<State, RailEdge>, seconds: Double): RailPath? {
        val rides = ArrayList<RailRide>()
        var line = WALK
        var current = ArrayList<Station>()
        var track = ArrayList<LatLon>()

        fun add(edge: RailEdge?, to: Station) {
            val points = edge?.shape?.takeIf { it.size >= 2 } ?: listOf(to.point)
            // an edge's own first point repeats the previous end, so skip it when it does
            points.forEachIndexed { k, p -> if (k > 0 || track.isEmpty() || track.last() != p) track.add(p) }
        }
        for (i in 1 until states.size) {
            val state = states[i]
            if (state.line != line) {
                if (line != WALK) rides.add(RailRide(line, current, track))
                line = state.line
                val origin = byId.getValue(states[i - 1].station)
                current = arrayListOf(origin)
                track = arrayListOf(origin.point)
            }
            val station = byId.getValue(state.station)
            current.add(station)
            if (line != WALK) add(via[state], station)
        }
        if (line != WALK) rides.add(RailRide(line, current, track))
        return if (rides.isEmpty()) null else RailPath(rides, seconds)
    }

    companion object {
        const val WALK = "walk"
        const val BOARDING_WAIT_S = 300.0
        private const val TRANSFER_RADIUS_M = 300.0
        private const val TRANSFER_PENALTY_S = 60.0
        private const val WALK_MPS = 1.2

        private fun shapeOf(o: JSONObject): List<LatLon> {
            val a = o.optJSONArray("shape") ?: return emptyList()
            return (0 until a.length()).map { val p = a.getJSONArray(it); LatLon(p.getDouble(0), p.getDouble(1)) }
        }

        fun parse(json: String): RailNetwork {
            val root = JSONObject(json)
            val s = root.getJSONArray("stations")
            val e = root.getJSONArray("edges")
            return RailNetwork(
                (0 until s.length()).map {
                    val o = s.getJSONObject(it)
                    Station(o.getString("id"), o.getString("name"), LatLon(o.getDouble("lat"), o.getDouble("lon")))
                },
                (0 until e.length()).map {
                    val o = e.getJSONObject(it)
                    RailEdge(o.getString("from"), o.getString("to"), o.getDouble("seconds"), o.getString("line"), shapeOf(o))
                },
            )
        }
    }
}
