package com.personal.rainroute.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.personal.rainroute.core.Place
import com.personal.rainroute.core.Places
import com.personal.rainroute.core.RailNetwork
import com.personal.rainroute.core.TravelMode
import java.io.File

data class AppSettings(
    val mode: TravelMode = TravelMode.MOTORCYCLE,
    val avoidTolls: Boolean = false,
    val rainAlerts: Boolean = true,
    val checkMinutes: Int = 10,
    val voice: Boolean = true,
    val radarOverlay: Boolean = false,
    val states: Set<String> = setOf("Selangor", "Kuala Lumpur"),
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            mode = TravelMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: d.mode,
            avoidTolls = prefs.getBoolean("avoidTolls", d.avoidTolls),
            rainAlerts = prefs.getBoolean("rainAlerts", d.rainAlerts),
            checkMinutes = prefs.getInt("checkMinutes", d.checkMinutes),
            voice = prefs.getBoolean("voice", d.voice),
            radarOverlay = prefs.getBoolean("radarOverlay", d.radarOverlay),
            states = prefs.getStringSet("states", null)?.toSet() ?: d.states,
        )
    }

    fun save(s: AppSettings) {
        prefs.edit()
            .putString("mode", s.mode.name)
            .putBoolean("avoidTolls", s.avoidTolls)
            .putBoolean("rainAlerts", s.rainAlerts)
            .putInt("checkMinutes", s.checkMinutes)
            .putBoolean("voice", s.voice)
            .putBoolean("radarOverlay", s.radarOverlay)
            .putStringSet("states", s.states)
            .apply()
    }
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
}

class OfflineFiles(private val context: Context) {
    private val dir = File(context.filesDir, "offline").apply { mkdirs() }

    fun file(kind: OfflineKind) = File(dir, kind.fileName)

    fun has(kind: OfflineKind) = file(kind).length() > 0

    fun rail(): RailNetwork? =
        if (!has(OfflineKind.RAIL)) null else runCatching { RailNetwork.parse(file(OfflineKind.RAIL).readText()) }.getOrNull()

    /** Copies a file picked by the user into app storage, recognised by its extension. */
    fun import(uri: Uri): OfflineKind {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
        val kind = when (name.substringAfterLast('.').lowercase()) {
            "pmtiles" -> OfflineKind.MAP
            "tar" -> OfflineKind.ROUTING
            "json" -> OfflineKind.RAIL
            else -> error("Pick a .pmtiles, .tar or rail .json file")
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
            if (kind == OfflineKind.RAIL) require(RailNetwork.parse(temp.readText()).stations.isNotEmpty()) { "No stations found" }
            file(kind).replaceWith(temp)
        } finally {
            temp.delete()
        }
        return kind
    }
}
