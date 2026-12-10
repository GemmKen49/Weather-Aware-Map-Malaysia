package com.personal.rainroute.core

import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

/** One recorded or imported position. [ele] is metres above sea level, [timeMs] is epoch milliseconds. */
data class TrackPoint(val lat: Double, val lon: Double, val ele: Double? = null, val timeMs: Long? = null) {
    val point: LatLon get() = LatLon(lat, lon)
}

data class GpxWaypoint(val name: String, val point: LatLon, val note: String = "")

data class GpxTrack(val name: String, val points: List<TrackPoint>)

data class GpxFile(val tracks: List<GpxTrack>, val waypoints: List<GpxWaypoint>)

/**
 * GPX 1.1 reading and writing for tracks, routes and waypoints. Reading is deliberately forgiving about layout (it
 * looks for the elements it needs rather than validating the document) and never loads external entities.
 */
object Gpx {
    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val trk = Regex("<trk\\b[^>]*>(.*?)</trk>", RegexOption.DOT_MATCHES_ALL)
    private val rte = Regex("<rte\\b[^>]*>(.*?)</rte>", RegexOption.DOT_MATCHES_ALL)
    private val trkpt = Regex("<trkpt\\b([^>]*?)(?:/>|>(.*?)</trkpt>)", RegexOption.DOT_MATCHES_ALL)
    private val rtept = Regex("<rtept\\b([^>]*?)(?:/>|>(.*?)</rtept>)", RegexOption.DOT_MATCHES_ALL)
    private val wpt = Regex("<wpt\\b([^>]*?)(?:/>|>(.*?)</wpt>)", RegexOption.DOT_MATCHES_ALL)
    private val lat = Regex("\\blat\\s*=\\s*[\"']([^\"']+)[\"']")
    private val lon = Regex("\\blon\\s*=\\s*[\"']([^\"']+)[\"']")

    private fun tag(body: String, name: String): String? =
        Regex("<$name\\b[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)?.let(::unescape)?.trim()

    private fun unescape(s: String): String = s.replace(Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL)) { it.groupValues[1] }
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun escape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun parseTime(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        return runCatching { Instant.parse(text.trim()).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(text.trim()).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun points(regex: Regex, body: String): List<TrackPoint> = regex.findAll(body).mapNotNull { m ->
        val attributes = m.groupValues[1]
        val la = lat.find(attributes)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
        val lo = lon.find(attributes)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
        if (!LatLon(la, lo).isValid) return@mapNotNull null
        val inner = m.groupValues[2]
        TrackPoint(la, lo, tag(inner, "ele")?.toDoubleOrNull()?.takeIf { it.isFinite() }, parseTime(tag(inner, "time")))
    }.toList()

    /** A track or route name sits before its first segment or point. */
    private fun nameOf(body: String, firstPoint: String): String? =
        tag(body.substringBefore(firstPoint), "name")?.ifBlank { null }

    fun parse(xml: String): GpxFile {
        val clean = xml.replace(comment, "")
        val tracks = ArrayList<GpxTrack>()
        trk.findAll(clean).forEach { m ->
            val pts = points(trkpt, m.groupValues[1])
            if (pts.size >= 2) tracks.add(GpxTrack(nameOf(m.groupValues[1], "<trkseg") ?: "Track ${tracks.size + 1}", pts))
        }
        rte.findAll(clean).forEach { m ->
            val pts = points(rtept, m.groupValues[1])
            if (pts.size >= 2) tracks.add(GpxTrack(nameOf(m.groupValues[1], "<rtept") ?: "Route ${tracks.size + 1}", pts))
        }
        // Waypoints at the top level only: points inside tracks and routes are not stand-alone places.
        val outside = clean.replace(trk, "").replace(rte, "")
        val waypoints = wpt.findAll(outside).mapNotNull { m ->
            val la = lat.find(m.groupValues[1])?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lo = lon.find(m.groupValues[1])?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val p = LatLon(la, lo)
            if (!p.isValid) return@mapNotNull null
            val inner = m.groupValues[2]
            GpxWaypoint(tag(inner, "name")?.ifBlank { null } ?: "Waypoint", p, tag(inner, "desc") ?: tag(inner, "cmt").orEmpty())
        }.toList()
        return GpxFile(tracks, waypoints)
    }

    private fun n(v: Double) = String.format(Locale.US, "%.6f", v)

    /** A recorded track ([asRoute] false) or a planned route. */
    fun write(name: String, points: List<TrackPoint>, asRoute: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"RainRoute\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        val (outer, inner) = if (asRoute) "rte" to "rtept" else "trk" to "trkpt"
        sb.append("  <$outer>\n    <name>${escape(name)}</name>\n")
        if (!asRoute) sb.append("    <trkseg>\n")
        points.forEach { p ->
            sb.append("      <$inner lat=\"${n(p.lat)}\" lon=\"${n(p.lon)}\"")
            if (p.ele == null && p.timeMs == null) {
                sb.append("/>\n")
            } else {
                sb.append(">")
                p.ele?.let { sb.append("<ele>${String.format(Locale.US, "%.1f", it)}</ele>") }
                p.timeMs?.let { sb.append("<time>${Instant.ofEpochMilli(it)}</time>") }
                sb.append("</$inner>\n")
            }
        }
        if (!asRoute) sb.append("    </trkseg>\n")
        sb.append("  </$outer>\n</gpx>\n")
        return sb.toString()
    }
}
