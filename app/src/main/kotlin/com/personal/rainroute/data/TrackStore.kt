package com.personal.rainroute.data

import android.content.Context
import com.personal.rainroute.core.Gpx
import com.personal.rainroute.core.TrackMath
import com.personal.rainroute.core.TrackPoint
import com.personal.rainroute.core.TrackStats
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class TrackInfo(val id: String, val name: String, val startMs: Long?, val stats: TrackStats, val pointCount: Int)

/** Saved tracks, one GPX file each, so they can be copied off the phone as they are. */
class TrackStore(context: Context) {
    private val dir = File(context.filesDir, "tracks").apply { mkdirs() }
    private val recording = File(dir, "recording.csv")
    private val cache = HashMap<String, Pair<Long, TrackInfo>>()

    private fun file(id: String) = File(dir, "$id.gpx")

    private fun uniqueId(): String {
        val base = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.of("Asia/Kuala_Lumpur")).format(Instant.now())
        var id = base
        var n = 2
        while (file(id).exists()) id = "$base-${n++}"
        return id
    }

    fun defaultName(startMs: Long = System.currentTimeMillis()): String =
        "Ride " + DateTimeFormatter.ofPattern("d MMM HH:mm").withZone(ZoneId.of("Asia/Kuala_Lumpur")).format(Instant.ofEpochMilli(startMs))

    private fun describe(id: String): TrackInfo? {
        val f = file(id)
        cache[id]?.takeIf { it.first == f.lastModified() }?.let { return it.second }
        val track = runCatching { Gpx.parse(f.readText()).tracks.firstOrNull() }.getOrNull() ?: return null
        val info = TrackInfo(id, track.name, track.points.firstNotNullOfOrNull { it.timeMs }, TrackMath.stats(track.points), track.points.size)
        cache[id] = f.lastModified() to info
        return info
    }

    /** Newest first. */
    fun list(): List<TrackInfo> = (dir.listFiles { f -> f.extension == "gpx" } ?: emptyArray())
        .mapNotNull { describe(it.nameWithoutExtension) }
        .sortedByDescending { it.startMs ?: file(it.id).lastModified() }

    fun points(id: String): List<TrackPoint> =
        Gpx.parse(file(id).readText()).tracks.firstOrNull()?.points.orEmpty()

    fun gpx(id: String): String = file(id).readText()

    fun save(name: String, points: List<TrackPoint>): TrackInfo {
        require(points.size >= 2) { "A track needs at least two points" }
        val id = uniqueId()
        val temp = File(dir, "$id.gpx.tmp")
        temp.writeText(Gpx.write(name, points))
        check(temp.renameTo(file(id))) { "Could not save the track" }
        return checkNotNull(describe(id))
    }

    fun rename(id: String, name: String) {
        val pts = points(id)
        val temp = File(dir, "$id.gpx.tmp")
        temp.writeText(Gpx.write(name.trim().ifEmpty { "Track" }, pts))
        check(temp.renameTo(file(id))) { "Could not rename the track" }
    }

    fun delete(id: String) {
        file(id).delete()
        cache.remove(id)
    }

    // ---- The recording in progress: one line per point, so a crash loses nothing but the last fix ----

    fun append(p: TrackPoint) {
        recording.appendText("${p.lat},${p.lon},${p.ele ?: ""},${p.timeMs ?: ""}\n")
    }

    fun recordingPoints(): List<TrackPoint> {
        if (!recording.exists()) return emptyList()
        return recording.readLines().mapNotNull { line ->
            val f = line.split(',')
            if (f.size < 4) return@mapNotNull null
            val lat = f[0].toDoubleOrNull() ?: return@mapNotNull null
            val lon = f[1].toDoubleOrNull() ?: return@mapNotNull null
            TrackPoint(lat, lon, f[2].toDoubleOrNull(), f[3].toLongOrNull())
        }
    }

    fun clearRecording() {
        recording.delete()
    }

    fun hasRecording() = recording.exists() && recording.length() > 0
}
