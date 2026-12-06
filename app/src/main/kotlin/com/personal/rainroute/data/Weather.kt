package com.personal.rainroute.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.personal.rainroute.core.DayForecast
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.MetMalaysia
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

data class RadarFrame(val host: String, val path: String, val time: Long) {
    val tileTemplate: String get() = "$host$path/256/{z}/{x}/{y}/2/1_0.png"
}

data class RouteRain(val samples: List<RainSample>, val summary: String, val checkedAt: Long, val problems: List<String>)

private fun now() = System.currentTimeMillis() / 1000

class WeatherRepository(context: Context) {
    private val dir = File(context.filesDir, "weather").apply { mkdirs() }
    private var radar: Pair<Long, RadarFrame>? = null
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

    suspend fun radarFrame(): RadarFrame = withContext(Dispatchers.IO) { radarLock.withLock { frame() } }

    private fun frame(): RadarFrame {
        radar?.let { if (now() - it.first < 5 * 60) return it.second }
        val root = JSONObject(Net.text("https://api.rainviewer.com/public/weather-maps.json"))
        val past = root.getJSONObject("radar").getJSONArray("past")
        val last = past.getJSONObject(past.length() - 1)
        val result = RadarFrame(root.getString("host"), last.getString("path"), last.getLong("time"))
        if (radar?.second?.path != result.path) tiles.clear()
        radar = now() to result
        return result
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
