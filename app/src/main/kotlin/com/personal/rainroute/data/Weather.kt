package com.personal.rainroute.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.personal.rainroute.core.DayForecast
import com.personal.rainroute.core.Elevation
import com.personal.rainroute.core.HourForecast
import com.personal.rainroute.core.LimitWay
import com.personal.rainroute.core.RadarSet
import com.personal.rainroute.core.RoutePoint
import com.personal.rainroute.core.SpeedLimit
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.Overview
import com.personal.rainroute.core.PlaceSearch
import com.personal.rainroute.core.SearchHit
import com.personal.rainroute.core.WeatherText
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.RainLevel
import com.personal.rainroute.core.RainSample
import com.personal.rainroute.core.Route
import com.personal.rainroute.core.Warning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

data class Cached<T>(val value: T, val fetchedAt: Long, val stale: Boolean)

data class LocalWeather(val area: String, val point: LatLon, val overview: Overview)

data class RadarFrame(val host: String, val path: String, val time: Long) {
    val tileTemplate: String get() = "$host$path/256/{z}/{x}/{y}/2/1_0.png"
}

data class RouteRain(
    val samples: List<RainSample>, val summary: String, val checkedAt: Long, val problems: List<String>,
    /** Minutes after [checkedAt] that this check assumes you set off. */
    val leaveInMinutes: Int = 0,
)

data class RouteForecast(val points: List<RoutePoint>, val hours: List<List<HourForecast>>, val at: Long)

private fun now() = System.currentTimeMillis() / 1000

private const val OVERVIEW_TTL = 30 * 60L
private const val UNKNOWN_AREA = "My location"
private const val MAX_PLACES = 5

class WeatherRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(context.filesDir, "weather").apply { mkdirs() }
    private val tiles = HashMap<String, Bitmap>()
    private val radarLock = Mutex()

    /** Serves the saved copy while it is fresh, and falls back to it when offline. */
    private fun cachedText(name: String, url: String, ttl: Long, force: Boolean): Cached<String> {
        val file = File(dir, name)
        val savedAt = file.lastModified() / 1000
        if (!force && file.exists() && now() - savedAt < ttl) return Cached(file.readText(), savedAt, false)
        return try {
            val body = Net.text(url)
            file.writeText(body)
            Cached(body, now(), false)
        } catch (e: java.io.IOException) {
            if (!file.exists()) throw e
            Cached(file.readText(), savedAt, true)
        }
    }

    suspend fun warnings(force: Boolean = false): Cached<List<Warning>> = withContext(Dispatchers.IO) {
        val raw = cachedText("warnings.json", MetMalaysia.WARNING_URL, 20 * 60, force)
        Cached(MetMalaysia.parseWarnings(raw.value, now()), raw.fetchedAt, raw.stale)
    }

    suspend fun forecast(force: Boolean = false): Cached<List<DayForecast>> = withContext(Dispatchers.IO) {
        val raw = cachedText("forecast.json", MetMalaysia.FORECAST_URL, 6 * 3600, force)
        val today = LocalDate.now(ZoneOffset.ofHours(8)).toString()
        Cached(MetMalaysia.parseForecast(raw.value, today), raw.fetchedAt, raw.stale)
    }

    /** The last few places looked at, newest first, so recent places still work with no data. */
    private val overviewsFile get() = File(dir, "overviews.json")
    private val legacyFile get() = File(dir, "overview.json")

    private fun savedEntries(): List<JSONObject> {
        runCatching {
            val array = org.json.JSONArray(overviewsFile.readText())
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        return runCatching { listOf(JSONObject(legacyFile.readText())) }.getOrDefault(emptyList())
    }

    private fun entryPoint(e: JSONObject) = LatLon(e.optDouble("lat"), e.optDouble("lon"))

    private fun savedOverview(): JSONObject? = savedEntries().firstOrNull()

    private fun storeEntry(fresh: JSONObject) {
        val point = entryPoint(fresh)
        val others = savedEntries().filter { Geo.distance(entryPoint(it), point) >= 3000 }
        val array = org.json.JSONArray()
        (listOf(fresh) + others).take(MAX_PLACES).forEach { array.put(it) }
        val temp = File.createTempFile("overviews", ".tmp", dir)
        temp.writeText(array.toString())
        if (!temp.renameTo(overviewsFile)) temp.delete()
    }

    // The saved body is parsed into an Overview on every read (the widget, the app and the home screen all read it), and
    // parsing a week of hourly data is the most expensive part. The result depends on the clock only through "the next
    // 24 hours", so a copy is reused for the same save within the same half hour.
    @Volatile private var parsed: Pair<String, Overview>? = null

    private fun read(saved: JSONObject, stale: Boolean): Cached<LocalWeather> {
        val point = LatLon(saved.getDouble("lat"), saved.getDouble("lon"))
        val fetched = saved.getLong("at")
        val body = saved.getString("body")
        val air = saved.optString("air").ifEmpty { null }
        val key = "$fetched|${now() / 1800}|${body.length}|${air?.length}|${saved.optString("area")}"
        val overview = parsed?.takeIf { it.first == key }?.second
            ?: WeatherText.parse(body, now(), air).also { parsed = key to it }
        return Cached(LocalWeather(saved.getString("area"), point, overview), fetched, stale)
    }

    /** The saved copy only, for showing something instantly without using data. */
    fun savedLocal(): Cached<LocalWeather>? =
        savedOverview()?.let { runCatching { read(it, now() - it.getLong("at") > OVERVIEW_TTL) }.getOrNull() }

    /** [label] names a place the user picked; without it the area name is looked up from the position. */
    suspend fun local(point: LatLon, force: Boolean = false, label: String? = null): Cached<LocalWeather> = withContext(Dispatchers.IO) {
        val saved = savedEntries().filter { Geo.distance(entryPoint(it), point) < 3000 }.minByOrNull { Geo.distance(entryPoint(it), point) }
        val near = saved != null
        val custom = label != null
        val reusable = saved != null && near && saved.optBoolean("custom") == custom &&
            (label == null || saved.optString("area") == label)
        if (!force && saved != null && reusable && now() - saved.optLong("at") < OVERVIEW_TTL) return@withContext read(saved, false)
        try {
            val body = Net.text(WeatherText.url(point))
            WeatherText.parse(body, now()) // Only keep responses that can be read.
            // Air quality is a second, optional request: on failure keep the last copy for this place, or show none.
            val air = runCatching { Net.text(WeatherText.airUrl(point)).takeIf { WeatherText.parseAir(it) != null } }.getOrNull()
                ?: if (reusable) saved?.optString("air")?.ifEmpty { null } else null
            val knownArea = if (reusable) saved?.optString("area").orEmpty() else ""
            val area = label?.takeIf { it.isNotBlank() }
                ?: knownArea.takeIf { it.isNotBlank() && it != UNKNOWN_AREA }
                ?: runCatching { PlaceSearch.parseAreaName(Net.text(PlaceSearch.reverseUrl(point))) }.getOrNull()
                ?: UNKNOWN_AREA
            val fresh = JSONObject().put("lat", point.lat).put("lon", point.lon).put("at", now()).put("area", area).put("custom", custom).put("body", body).put("air", air ?: "")
            storeEntry(fresh)
            com.personal.rainroute.ipc.WeatherProvider.notifyChanged(appContext)
            read(fresh, false)
        } catch (e: java.io.IOException) {
            // A saved copy of a different place would be misleading, so only reuse one for this place.
            if (saved == null || !near) throw e
            read(saved, true)
        }
    }

    /** Active warnings from the saved copy, without going online. */
    fun savedWarnings(): List<Warning> =
        runCatching { MetMalaysia.parseWarnings(File(dir, "warnings.json").readText(), now()) }.getOrDefault(emptyList())

    suspend fun searchOnline(query: String, near: LatLon): List<SearchHit> = withContext(Dispatchers.IO) {
        PlaceSearch.parseOnline(Net.text(PlaceSearch.onlineUrl(query, near)))
    }

    suspend fun radarFrame(): RadarFrame = withContext(Dispatchers.IO) { radarLock.withLock { frame() } }

    private var radarSet: Pair<Long, RadarSet>? = null

    /** All radar pictures on offer, for the animated map layer. Kept for five minutes. */
    suspend fun radarImages(): RadarSet = withContext(Dispatchers.IO) { radarLock.withLock { images() } }

    private fun images(): RadarSet {
        radarSet?.let { if (now() - it.first < 5 * 60) return it.second }
        val set = RadarSet.parse(Net.text("https://api.rainviewer.com/public/weather-maps.json")) ?: throw java.io.IOException("No radar pictures")
        val newest = set.images[set.latest].path
        if (radarSet?.second?.let { it.images[it.latest].path } != newest) tiles.clear()
        radarSet = now() to set
        return set
    }

    private fun frame(): RadarFrame {
        val set = images()
        val last = set.images[set.latest]
        return RadarFrame(set.host, last.path, last.time)
    }

    private fun radarAt(frame: RadarFrame, p: LatLon): RainLevel {
        val t = Geo.tilePixel(p, 7)
        val url = frame.tileTemplate.replace("{z}", "7").replace("{x}", "${t.x}").replace("{y}", "${t.y}")
        val bitmap = tiles[url] ?: Net.bytes(url).let {
            BitmapFactory.decodeByteArray(it, 0, it.size) ?: throw java.io.IOException("Bad radar tile")
        }.also { tiles[url] = it }
        var worst = RainLevel.DRY
        for (dx in -1..1) for (dy in -1..1) {
            val x = (t.px + dx).coerceIn(0, bitmap.width - 1)
            val y = (t.py + dy).coerceIn(0, bitmap.height - 1)
            worst = maxOf(worst, Rain.radarLevel(bitmap.getPixel(x, y)))
        }
        return worst
    }

    /** The hourly forecast at points along the rest of the route, for planning a later departure. Needs no radar. */
    suspend fun routeForecast(route: Route, fromMeters: Double): RouteForecast = withContext(Dispatchers.IO) {
        val points = Rain.sample(route, fromMeters, now())
        RouteForecast(points, Rain.parseForecast(Net.text(Rain.forecastUrl(points.map { it.point }))), now())
    }

    /** Heights for [points] (up to 100 per request), in the same order. */
    suspend fun elevations(points: List<LatLon>): List<Double> = withContext(Dispatchers.IO) {
        points.chunked(Elevation.MAX_POINTS).flatMap { Elevation.parse(Net.text(Elevation.url(it))) }
    }

    /** Roads with a posted limit near [points], for the stretch of route ahead. */
    suspend fun speedLimits(points: List<LatLon>): List<LimitWay> = withContext(Dispatchers.IO) {
        SpeedLimit.parse(Net.text(SpeedLimit.url(points)))
    }

    /** Combines the latest radar picture with the hourly forecast at each arrival time. */
    suspend fun routeRain(route: Route, fromMeters: Double): RouteRain = withContext(Dispatchers.IO) {
        val time = now()
        val points = Rain.sample(route, fromMeters, time)
        val problems = ArrayList<String>()

        val forecast = runCatching { Rain.parseForecast(Net.text(Rain.forecastUrl(points.map { it.point }))) }
            .onFailure { problems.add("Forecast unavailable") }.getOrNull()

        val levels: List<RainLevel>? = radarLock.withLock {
            runCatching {
                val f = frame()
                check(time - f.time < 40 * 60) { "Radar picture is old" }
                points.map { radarAt(f, it.point) }
            }.onFailure { problems.add("Radar unavailable") }.getOrNull()
        }
        if (forecast == null && levels == null) throw java.io.IOException("No weather data. Check your connection.")

        val samples = points.mapIndexed { i, p ->
            RainSample(p, levels?.get(i), forecast?.getOrNull(i)?.let { Rain.hourFor(it, p.etaEpochSeconds) })
        }
        RouteRain(samples, Rain.summary(samples, time), time, problems)
    }
}
