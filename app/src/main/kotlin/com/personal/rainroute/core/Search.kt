package com.personal.rainroute.core

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

data class SearchHit(val name: String, val detail: String, val point: LatLon)

object PlaceSearch {
    const val MIN_QUERY = 3

    /**
     * Searches index lines of the form name, kind, lat, lon, other names (tab separated).
     * Every word of the query must appear in the names or the kind.
     */
    fun searchIndex(lines: Sequence<String>, query: String, near: LatLon, limit: Int = 20): List<SearchHit> {
        val q = query.trim().lowercase()
        if (q.length < MIN_QUERY) return emptyList()
        val words = q.split(Regex("\\s+"))
        data class Ranked(val rank: Int, val meters: Double, val hit: SearchHit)
        val order = compareBy<Ranked>({ it.rank }, { it.meters })
        val best = ArrayList<Ranked>()
        for (line in lines) {
            if (!words.all { line.contains(it, ignoreCase = true) }) continue
            val f = line.split('\t')
            if (f.size < 4) continue
            val searchable = "${f[0]} ${f[1]} ${f.getOrElse(4) { "" }}".lowercase()
            if (!words.all { it in searchable }) continue
            val point = LatLon(f[2].toDoubleOrNull() ?: continue, f[3].toDoubleOrNull() ?: continue)
            val name = f[0].lowercase()
            val rank = when {
                name == q -> 0
                name.startsWith(q) -> 1
                " $q" in name -> 2
                q in name -> 3
                else -> 4
            }
            best.add(Ranked(rank, Geo.distance(near, point), SearchHit(f[0], f[1].replace('_', ' '), point)))
            if (best.size > limit * 10) {
                best.sortWith(order)
                best.subList(limit, best.size).clear()
            }
        }
        return best.sortedWith(order).take(limit).map { it.hit }
    }

    fun onlineUrl(query: String, near: LatLon): String =
        "https://photon.komoot.io/api/?q=${URLEncoder.encode(query.trim(), "UTF-8")}&limit=10&bbox=99.5,1.15,104.6,6.8" +
            "&lat=${String.format(Locale.US, "%.2f", near.lat)}&lon=${String.format(Locale.US, "%.2f", near.lon)}"

    fun reverseUrl(p: LatLon): String =
        "https://photon.komoot.io/reverse?lat=${String.format(Locale.US, "%.3f", p.lat)}&lon=${String.format(Locale.US, "%.3f", p.lon)}"

    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

    fun parseOnline(json: String): List<SearchHit> {
        val features = JSONObject(json).getJSONArray("features")
        return (0 until features.length()).mapNotNull { i ->
            val f = features.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val name = p.text("name").ifBlank { listOf(p.text("housenumber"), p.text("street")).filter { it.isNotBlank() }.joinToString(" ") }
            if (name.isBlank()) return@mapNotNull null
            val detail = listOf(p.text("street"), p.text("district"), p.text("city"), p.text("state"))
                .filter { it.isNotBlank() && it != name }.distinct().joinToString(", ")
            SearchHit(name, detail, LatLon(c.getDouble(1), c.getDouble(0)))
        }
    }

    /** A short area name for a position, or null if the response has none. */
    fun parseAreaName(json: String): String? {
        val features = JSONObject(json).getJSONArray("features")
        if (features.length() == 0) return null
        val p = features.getJSONObject(0).getJSONObject("properties")
        return listOf("district", "locality", "city", "county", "state").map { p.text(it) }.firstOrNull { it.isNotBlank() }
    }
}
