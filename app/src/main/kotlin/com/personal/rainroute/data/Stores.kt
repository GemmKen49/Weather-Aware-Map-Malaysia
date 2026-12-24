package com.personal.rainroute.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.personal.rainroute.core.ElevationGrid
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.LimitIndex
import com.personal.rainroute.core.Place
import com.personal.rainroute.core.PlaceSearch
import com.personal.rainroute.core.Places
import com.personal.rainroute.core.SearchHit
import com.personal.rainroute.core.RailNetwork
import com.personal.rainroute.core.TravelMode
import java.io.File

data class AppSettings(
    val mode: TravelMode = TravelMode.MOTORCYCLE,
    val avoidTolls: Boolean = false,
    val preferMainRoads: Boolean = true,
    val useRail: Boolean = false,
    val rainAlerts: Boolean = true,
    val hazeAlerts: Boolean = true,
    /** A notification for each new official MET Malaysia warning for [states], also outside trips. */
    val warningAlerts: Boolean = true,
    /** A notification when the chance of rain at the weather location reaches [rainChanceThreshold] percent. */
    val rainChanceAlerts: Boolean = true,
    val rainChanceThreshold: Int = 50,
    val checkMinutes: Int = 10,
    val voice: Boolean = true,
    val radarOverlay: Boolean = false,
    /** Looks up posted speed limits on the road ahead during a trip (online, a few KB). */
    val speedLimits: Boolean = true,
    val weatherAnimation: Boolean = true,
    /** How solid the cards on the weather page are, 0 to 100 percent. */
    val cardOpacity: Int = 30,
    val states: Set<String> = setOf("Selangor", "Kuala Lumpur"),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            mode = TravelMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: d.mode,
            avoidTolls = prefs.getBoolean("avoidTolls", d.avoidTolls),
            preferMainRoads = prefs.getBoolean("preferMainRoads", d.preferMainRoads),
            useRail = prefs.getBoolean("useRail", d.useRail),
            rainAlerts = prefs.getBoolean("rainAlerts", d.rainAlerts),
            hazeAlerts = prefs.getBoolean("hazeAlerts", d.hazeAlerts),
            warningAlerts = prefs.getBoolean("warningAlerts", d.warningAlerts),
            rainChanceAlerts = prefs.getBoolean("rainChanceAlerts", d.rainChanceAlerts),
            rainChanceThreshold = prefs.getInt("rainChanceThreshold", d.rainChanceThreshold).coerceIn(10, 100),
            checkMinutes = prefs.getInt("checkMinutes", d.checkMinutes),
            voice = prefs.getBoolean("voice", d.voice),
            radarOverlay = prefs.getBoolean("radarOverlay", d.radarOverlay),
            speedLimits = prefs.getBoolean("speedLimits", d.speedLimits),
            weatherAnimation = prefs.getBoolean("weatherAnimation", d.weatherAnimation),
            cardOpacity = prefs.getInt("cardOpacity", d.cardOpacity).coerceIn(0, 100),
            states = prefs.getStringSet("states", null)?.toSet() ?: d.states,
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("mode", s.mode.name)
            .putBoolean("avoidTolls", s.avoidTolls)
            .putBoolean("preferMainRoads", s.preferMainRoads)
            .putBoolean("useRail", s.useRail)
            .putBoolean("rainAlerts", s.rainAlerts)
            .putBoolean("hazeAlerts", s.hazeAlerts)
            .putBoolean("warningAlerts", s.warningAlerts)
            .putBoolean("rainChanceAlerts", s.rainChanceAlerts)
            .putInt("rainChanceThreshold", s.rainChanceThreshold.coerceIn(10, 100))
            .putInt("checkMinutes", s.checkMinutes)
            .putBoolean("voice", s.voice)
            .putBoolean("radarOverlay", s.radarOverlay)
            .putBoolean("speedLimits", s.speedLimits)
            .putBoolean("weatherAnimation", s.weatherAnimation)
            .putInt("cardOpacity", s.cardOpacity.coerceIn(0, 100))
            .putStringSet("states", s.states)
            .apply()
    }
}

/** A place the user chose to show weather for, instead of following GPS. */
data class WeatherSpot(val name: String?, val point: LatLon, val placeId: String?)

data class CameraMemory(val point: LatLon, val zoom: Double, val bearing: Double = 0.0)

/** Remembers where the map was left and the last GPS position, across app restarts. */
class MapMemory(context: Context) {
    private val prefs = context.getSharedPreferences("map", Context.MODE_PRIVATE)

    private fun point(prefix: String): LatLon? {
        val lat = prefs.getString("${prefix}Lat", null)?.toDoubleOrNull() ?: return null
        val lon = prefs.getString("${prefix}Lon", null)?.toDoubleOrNull() ?: return null
        return LatLon(lat, lon).takeIf { it.isValid }
    }

    fun camera(): CameraMemory? = point("camera")?.let {
        CameraMemory(it, prefs.getFloat("zoom", 10f).toDouble(), prefs.getFloat("bearing", 0f).toDouble())
    }

    fun saveCamera(c: CameraMemory) {
        prefs.edit()
            .putString("cameraLat", c.point.lat.toString())
            .putString("cameraLon", c.point.lon.toString())
            .putFloat("zoom", c.zoom.toFloat())
            .putFloat("bearing", c.bearing.toFloat())
            .apply()
    }

    fun lastPosition(): LatLon? = point("me")

    fun savePosition(p: LatLon) {
        prefs.edit().putString("meLat", p.lat.toString()).putString("meLon", p.lon.toString()).apply()
    }

    fun weatherSpot(): WeatherSpot? {
        val point = point("weather") ?: return null
        return WeatherSpot(prefs.getString("weatherName", null), point, prefs.getString("weatherPlace", null))
    }

    fun saveWeatherSpot(spot: WeatherSpot?) {
        val e = prefs.edit()
        if (spot == null) {
            e.remove("weatherLat").remove("weatherLon").remove("weatherName").remove("weatherPlace")
        } else {
            e.putString("weatherLat", spot.point.lat.toString()).putString("weatherLon", spot.point.lon.toString())
                .putString("weatherName", spot.name).putString("weatherPlace", spot.placeId)
        }
        e.apply()
    }

    /** Where weather should be shown: the chosen spot, else the last GPS fix. */
    fun weatherPoint(): LatLon = weatherSpot()?.point ?: lastPosition() ?: camera()?.point ?: LatLon(3.139, 101.6869)
}

private fun File.replaceWith(temp: File) {
    if (!temp.renameTo(this)) {
        delete()
        check(temp.renameTo(this)) { "Could not save $name" }
    }
}

class PlacesStore(context: Context) {
    private val file = File(context.filesDir, "places.json")

    fun load(): List<Place> {
        if (!file.exists()) return emptyList()
        return runCatching { Places.decode(file.readText()) }.getOrElse {
            // Keep the unreadable file so nothing is silently lost on the next save.
            file.copyTo(File(file.parentFile, "places.broken.json"), overwrite = true)
            emptyList()
        }
    }

    fun save(places: List<Place>) {
        val temp = File(file.path + ".tmp")
        temp.writeText(Places.encode(places))
        file.replaceWith(temp)
    }
}

enum class OfflineKind(val fileName: String, val label: String) {
    MAP("peninsula.pmtiles", "Offline map"),
    ROUTING("valhalla_tiles.tar", "Offline routing"),
    RAIL("rail.json", "LRT/MRT network"),
    SEARCH("places.tsv", "Place search index"),
    ELEVATION("elevation.dem", "Offline elevation"),
    LIMITS("limits.lim", "Offline speed limits"),
}

class OfflineFiles(private val context: Context) {
    private val dir = File(context.filesDir, "offline").apply { mkdirs() }

    fun file(kind: OfflineKind) = File(dir, kind.fileName)

    fun has(kind: OfflineKind) = file(kind).length() > 0

    private var grid: ElevationGrid? = null
    private var gridStamp = -1L
    private var limitIndex: LimitIndex? = null
    private var limitStamp = -1L

    /** The offline heights, or null when no elevation file is installed. Reopened when the file is replaced. */
    @Synchronized
    fun elevation(): ElevationGrid? {
        val f = file(OfflineKind.ELEVATION)
        if (f.length() == 0L) {
            grid = null
            gridStamp = -1L
            return null
        }
        val stamp = f.lastModified() xor f.length()
        if (stamp != gridStamp) {
            grid = ElevationGrid.open(f)
            gridStamp = stamp
        }
        return grid
    }

    /** The offline speed limits, or null when no limit file is installed. */
    @Synchronized
    fun limits(): LimitIndex? {
        val f = file(OfflineKind.LIMITS)
        if (f.length() == 0L) {
            limitIndex = null
            limitStamp = -1L
            return null
        }
        val stamp = f.lastModified() xor f.length()
        if (stamp != limitStamp) {
            limitIndex = LimitIndex.open(f)
            limitStamp = stamp
        }
        return limitIndex
    }

    fun rail(): RailNetwork? =
        if (!has(OfflineKind.RAIL)) null else runCatching { RailNetwork.parse(file(OfflineKind.RAIL).readText()) }.getOrNull()

    fun search(query: String, near: LatLon): List<SearchHit> =
        if (!has(OfflineKind.SEARCH)) emptyList()
        else file(OfflineKind.SEARCH).useLines { PlaceSearch.searchIndex(it, query, near) }

    /** Copies a file picked by the user into app storage, recognised by its extension. */
    fun import(uri: Uri): OfflineKind {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
        val kind = when (name.substringAfterLast('.').lowercase()) {
            "pmtiles" -> OfflineKind.MAP
            "tar" -> OfflineKind.ROUTING
            "json" -> OfflineKind.RAIL
            "tsv" -> OfflineKind.SEARCH
            "dem" -> OfflineKind.ELEVATION
            "lim" -> OfflineKind.LIMITS
            else -> error("Pick a .pmtiles, .tar, rail .json, places .tsv, elevation .dem or speed limit .lim file")
        }
        val temp = File(dir, kind.fileName + ".part")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open file")
            input.use { source -> temp.outputStream().use { source.copyTo(it, 1 shl 20) } }
            require(temp.length() > 0) { "The file is empty" }
            if (kind == OfflineKind.MAP) {
                val magic = ByteArray(7)
                temp.inputStream().use { it.read(magic) }
                require(String(magic) == "PMTiles") { "Not a PMTiles map file" }
            }
            if (kind == OfflineKind.ELEVATION || kind == OfflineKind.LIMITS) {
                val head = ByteArray(6)
                temp.inputStream().use { it.read(head) }
                if (kind == OfflineKind.ELEVATION) require(ElevationGrid.isElevationFile(head)) { "Not an elevation file" }
                else require(LimitIndex.isLimitFile(head)) { "Not a speed limit file" }
            }
            if (kind == OfflineKind.RAIL) require(RailNetwork.parse(temp.readText()).stations.isNotEmpty()) { "No stations found" }
            if (kind == OfflineKind.SEARCH) {
                val first = temp.useLines { it.firstOrNull() }
                require(first != null && first.split('\t').size >= 4) { "Not a place search index" }
            }
            file(kind).replaceWith(temp)
        } finally {
            temp.delete()
        }
        return kind
    }
}
