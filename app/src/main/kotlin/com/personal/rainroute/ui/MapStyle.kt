package com.personal.rainroute.ui

import org.json.JSONArray
import org.json.JSONObject

/** Builds a MapLibre style for a Protomaps basemap stored on the device. */
object MapStyle {
    private fun arr(vararg values: Any) = JSONArray().apply { values.forEach { put(it) } }
    private fun obj(vararg pairs: Pair<String, Any>) = JSONObject().apply { pairs.forEach { put(it.first, it.second) } }
    private fun kinds(vararg k: String) = arr("in", arr("get", "kind"), arr("literal", arr(*k)))
    private fun byZoom(vararg stops: Number) = arr("interpolate", arr("linear"), arr("zoom"), *stops)

    private fun layer(
        id: String, type: String, source: String, sourceLayer: String? = null, filter: JSONArray? = null,
        paint: JSONObject = JSONObject(), layout: JSONObject = JSONObject(), minZoom: Int? = null,
    ) = obj("id" to id, "type" to type, "source" to source, "paint" to paint, "layout" to layout).apply {
        sourceLayer?.let { put("source-layer", it) }
        filter?.let { put("filter", it) }
        minZoom?.let { put("minzoom", it) }
    }

    private fun emptyGeoJson() = obj("type" to "geojson", "data" to obj("type" to "FeatureCollection", "features" to JSONArray()))

    private fun label(id: String, source: String, sourceLayer: String?, filter: JSONArray?, size: Int, minZoom: Int, onLine: Boolean = false) =
        layer(
            id, "symbol", source, sourceLayer, filter,
            paint = obj("text-color" to "#263238", "text-halo-color" to "#ffffff", "text-halo-width" to 1.5),
            layout = obj("text-field" to arr("get", "name"), "text-font" to arr("Noto Sans Regular"), "text-size" to size).apply {
                if (onLine) put("symbol-placement", "line") else {
                    put("text-anchor", "top")
                    put("text-offset", arr(0, 0.5))
                }
            },
            minZoom = minZoom,
        )

    /** Layer id of radar picture [i]. Only the picture being looked at is made visible. */
    fun radarLayer(i: Int) = "radar-$i"

    fun build(mapPath: String?, radar: com.personal.rainroute.core.RadarSet?): String {
        val sources = obj(
            "route" to emptyGeoJson(), "alts" to emptyGeoJson(), "places" to emptyGeoJson(), "plan" to emptyGeoJson(),
            "weather" to emptyGeoJson(), "target" to emptyGeoJson(), "me" to emptyGeoJson(),
            "passed" to emptyGeoJson(), "turns" to emptyGeoJson(),
            "rec" to emptyGeoJson(), "shown" to emptyGeoJson(),
        )
        val layers = arr(obj("id" to "background", "type" to "background", "paint" to obj("background-color" to "#aad3df")))
        if (mapPath == null) {
            layers.getJSONObject(0).put("paint", obj("background-color" to "#e8ecef"))
        } else {
            sources.put(
                "base",
                obj("type" to "vector", "url" to "pmtiles://file://$mapPath", "attribution" to "© OpenStreetMap, Protomaps"),
            )
            fun fill(id: String, sl: String, color: String, filter: JSONArray? = null) =
                layers.put(layer(id, "fill", "base", sl, filter, obj("fill-color" to color)))
            fill("earth", "earth", "#f2efe9")
            fill("green", "landuse", "#cfe8c4", kinds("park", "forest", "wood", "nature_reserve", "grass", "golf_course", "farmland"))
            fill("civic", "landuse", "#f3e3d3", kinds("hospital", "school", "university", "college", "industrial", "aerodrome"))
            fill("water", "water", "#aad3df", arr("==", arr("geometry-type"), "Polygon"))
            fill("buildings", "buildings", "#dcd3ca")
            fun road(id: String, color: String, width: JSONArray, filter: JSONArray) =
                layers.put(layer(id, "line", "base", "roads", filter, obj("line-color" to color, "line-width" to width), obj("line-cap" to "round")))
            road("path", "#b9a99a", byZoom(13, 0.5, 18, 3), kinds("path", "other"))
            road("rail", "#8d6e9f", byZoom(9, 0.6, 18, 4), kinds("rail"))
            road("minor", "#ffffff", byZoom(11, 0.5, 18, 12), kinds("minor_road"))
            road("major", "#ffe08a", byZoom(8, 0.8, 18, 16), kinds("major_road", "medium_road"))
            road("highway", "#f4a259", byZoom(6, 1, 18, 20), kinds("highway"))
            layers.put(label("road-names", "base", "roads", kinds("highway", "major_road", "minor_road"), 11, 13, onLine = true))
            layers.put(label("poi-names", "base", "pois", null, 11, 15))
            layers.put(label("place-names", "base", "places", kinds("locality", "neighbourhood", "region"), 13, 5))
        }
        if (radar != null) {
            // One layer per picture, all hidden: the map shows one at a time so the radar can be scrubbed or played.
            radar.images.indices.forEach { i ->
                sources.put("radar-$i", obj("type" to "raster", "tiles" to arr(radar.template(i)), "tileSize" to 256, "maxzoom" to 7, "attribution" to "RainViewer"))
                layers.put(
                    layer(
                        radarLayer(i), "raster", "radar-$i",
                        paint = obj("raster-opacity" to 0.6, "raster-fade-duration" to 0),
                        layout = obj("visibility" to "none"),
                    ),
                )
            }
        }
        // Recorded and opened tracks sit under the route.
        val round = obj("line-cap" to "round", "line-join" to "round")
        layers.put(layer("shown-track", "line", "shown", paint = obj("line-color" to "#6a1b9a", "line-width" to 5, "line-opacity" to 0.85), layout = round))
        layers.put(layer("rec-track", "line", "rec", paint = obj("line-color" to "#d81b60", "line-width" to 5), layout = round))
        // Pieces of the route carry a rain level: 0 dry, 1 light, 2 moderate, 3 heavy.
        val rainColour = arr("match", arr("get", "level"), 1, "#fdd835", 2, "#fb8c00", 3, "#d32f2f", "#1565c0")
        layers.put(layer("alts", "line", "alts", paint = obj("line-color" to "#78909c", "line-width" to 5, "line-opacity" to 0.85), layout = obj("line-cap" to "round", "line-join" to "round")))
        layers.put(layer("route", "line", "route", paint = obj("line-color" to rainColour, "line-width" to 6), layout = obj("line-cap" to "round", "line-join" to "round")))
        // The part of the route already driven turns grey, and turn arrows sit on the part still ahead.
        layers.put(layer("passed", "line", "passed", paint = obj("line-color" to "#9e9e9e", "line-width" to 6.5), layout = obj("line-cap" to "round", "line-join" to "round")))
        layers.put(
            layer(
                "turns", "symbol", "turns",
                layout = obj(
                    "icon-image" to arr("get", "icon"), "icon-rotate" to arr("get", "rot"),
                    "icon-rotation-alignment" to "map", "icon-pitch-alignment" to "map", "icon-allow-overlap" to false,
                ),
                minZoom = 13,
            ),
        )
        fun dot(id: String, color: String, radius: Int) = layers.put(
            layer(id, "circle", id, paint = obj("circle-color" to color, "circle-radius" to radius, "circle-stroke-color" to "#ffffff", "circle-stroke-width" to 2)),
        )
        dot("places", "#2e7d32", 6)
        dot("plan", "#ef6c00", 7)
        // The weather location gets a halo so it stands out from saved places.
        layers.put(layer("weather-halo", "circle", "weather", paint = obj("circle-color" to "#6a1b9a", "circle-opacity" to 0.28, "circle-radius" to 18)))
        dot("weather", "#6a1b9a", 9)
        dot("target", "#c62828", 9)
        // "Me" is an arrow turned the way the phone or vehicle faces, or a dot while the direction is unknown.
        layers.put(
            layer(
                "me", "symbol", "me",
                layout = obj(
                    "icon-image" to arr("get", "icon"), "icon-rotate" to arr("get", "rot"),
                    "icon-rotation-alignment" to "map", "icon-pitch-alignment" to "map",
                    "icon-allow-overlap" to true, "icon-ignore-placement" to true,
                ),
            ),
        )
        layers.put(label("saved-names", "places", null, null, 12, 12))
        layers.put(label("plan-names", "plan", null, null, 11, 0))
        layers.put(label("weather-name", "weather", null, null, 12, 0))
        return obj("version" to 8, "glyphs" to "asset://fonts/{fontstack}/{range}.pbf", "sources" to sources, "layers" to layers).toString()
    }

    private fun feature(type: String, coordinates: Any, name: String = "", level: Int = 0) = obj(
        "type" to "Feature",
        "properties" to obj("name" to name, "level" to level),
        "geometry" to obj("type" to type, "coordinates" to coordinates),
    )

    private fun collection(features: List<JSONObject>) =
        obj("type" to "FeatureCollection", "features" to JSONArray().apply { features.forEach { put(it) } }).toString()

    fun points(items: List<Pair<com.personal.rainroute.core.LatLon, String>>) =
        collection(items.map { feature("Point", arr(it.first.lon, it.first.lat), it.second) })

    fun routeLine(segments: List<com.personal.rainroute.core.RouteSegment>) = collection(
        segments.map { seg ->
            feature("LineString", JSONArray().apply { seg.shape.forEach { put(arr(it.lon, it.lat)) } }, "", seg.level.ordinal)
        },
    )

    /** The turn arrows. Each icon is drawn as if arriving from the south, then rotated to the real direction. */
    fun turns(turns: List<com.personal.rainroute.core.RouteTurn>) = collection(
        turns.map {
            feature("Point", arr(it.point.lon, it.point.lat)).apply {
                getJSONObject("properties").put("icon", it.kind.icon).put("rot", it.incomingBearing)
            }
        },
    )

    /** "Me": an arrow facing [bearing], or a plain dot when it is null. */
    fun me(position: com.personal.rainroute.core.LatLon?, bearing: Double?) = collection(
        listOfNotNull(
            position?.let {
                feature("Point", arr(it.lon, it.lat)).apply {
                    getJSONObject("properties").put("icon", if (bearing == null) MapIcons.ME_DOT else MapIcons.ME).put("rot", bearing ?: 0.0)
                }
            },
        ),
    )

    fun lines(shapes: List<List<com.personal.rainroute.core.LatLon>>) = collection(
        shapes.map { shape -> feature("LineString", JSONArray().apply { shape.forEach { put(arr(it.lon, it.lat)) } }) },
    )

    fun line(shape: List<com.personal.rainroute.core.LatLon>?) = collection(
        if (shape == null) emptyList()
        else listOf(feature("LineString", JSONArray().apply { shape.forEach { put(arr(it.lon, it.lat)) } })),
    )
}
