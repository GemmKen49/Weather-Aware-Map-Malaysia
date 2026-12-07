package com.personal.rainroute.core

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/** [detail] is the kind of place (mall, cafe), [address] the street address when there is one. */
data class SearchHit(val name: String, val detail: String, val point: LatLon, val address: String = "")

object PlaceSearch {
    const val MIN_QUERY = 3

    /**
     * Searches index lines of the form name, kind, lat, lon, other names, address (tab separated; the last two are
     * optional, so older index files still work). Every word of the query must appear in the names, the kind or the address.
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
            val address = f.getOrElse(5) { "" }
            val searchable = "${f[0]} ${f[1]} ${f.getOrElse(4) { "" }}".lowercase()
            val inNames = words.all { it in searchable }
            if (!inNames && !words.all { it in "$searchable ${address.lowercase()}" }) continue
            val point = LatLon(f[2].toDoubleOrNull() ?: continue, f[3].toDoubleOrNull() ?: continue)
            val name = f[0].lowercase()
            val rank = when {
                name == q -> 0
                name.startsWith(q) -> 1
                " $q" in name -> 2
                q in name -> 3
                inNames -> 4
                else -> 5 // found only through its address
            }
            best.add(Ranked(rank, Geo.distance(near, point), SearchHit(f[0], f[1].replace('_', ' '), point, address)))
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
            val street = listOf(p.text("housenumber"), p.text("street")).filter { it.isNotBlank() }.joinToString(" ")
            val address = listOf(street, p.text("district"), p.text("city"), p.text("postcode"), p.text("state"))
                .filter { it.isNotBlank() && it != name }.distinct().joinToString(", ")
            SearchHit(name, p.text("osm_value").replace('_', ' ').takeIf { it != "yes" }.orEmpty(), LatLon(c.getDouble(1), c.getDouble(0)), address)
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
