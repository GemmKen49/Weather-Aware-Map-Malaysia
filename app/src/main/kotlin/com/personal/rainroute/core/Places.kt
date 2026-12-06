package com.personal.rainroute.core

import org.json.JSONArray
import org.json.JSONObject

data class Place(val id: String, val name: String, val category: String, val point: LatLon, val note: String = "")

object Places {
    val CATEGORIES = listOf("Mall", "Food", "Home", "Work", "Petrol", "Shelter", "Other")

    fun encode(places: List<Place>): String = JSONArray().apply {
        places.forEach {
            put(
                JSONObject().put("id", it.id).put("name", it.name).put("category", it.category)
                    .put("lat", it.point.lat).put("lon", it.point.lon).put("note", it.note),
            )
        }
    }.toString(2)

    fun decode(json: String): List<Place> {
        val array = JSONArray(json)
        return (0 until array.length()).map {
            val o = array.getJSONObject(it)
            val point = LatLon(o.getDouble("lat"), o.getDouble("lon"))
            require(point.isValid) { "Invalid coordinates" }
            Place(o.getString("id"), o.getString("name"), o.optString("category", "Other"), point, o.optString("note"))
        }
    }

    fun search(places: List<Place>, query: String, near: LatLon?): List<Place> {
        val q = query.trim()
        val hits = places.filter {
            q.isEmpty() || it.name.contains(q, true) || it.category.contains(q, true) || it.note.contains(q, true)
        }
        return if (near == null) hits.sortedBy { it.name.lowercase() } else hits.sortedBy { Geo.distance(near, it.point) }
    }
}

/** Text that other apps can open or paste: links and plain coordinates. */
object ShareLinks {
    private fun n(v: Double) = String.format(java.util.Locale.US, "%.6f", v)

    fun googleMaps(p: LatLon) = "https://www.google.com/maps?q=${n(p.lat)},${n(p.lon)}"

    fun openStreetMap(p: LatLon) =
        "https://www.openstreetmap.org/?mlat=${n(p.lat)}&mlon=${n(p.lon)}#map=17/${n(p.lat)}/${n(p.lon)}"

    fun plain(p: LatLon) = "${n(p.lat)}, ${n(p.lon)}"
}
