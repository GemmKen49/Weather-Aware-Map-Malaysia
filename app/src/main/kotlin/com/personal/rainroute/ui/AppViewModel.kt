package com.personal.rainroute.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.rainroute.App
import com.personal.rainroute.core.DayForecast
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.ParsedLocation
import com.personal.rainroute.core.Place
import com.personal.rainroute.core.PlaceSearch
import com.personal.rainroute.core.Places
import com.personal.rainroute.core.Route
import com.personal.rainroute.core.SearchHit
import com.personal.rainroute.core.Warning
import com.personal.rainroute.data.AppSettings
import com.personal.rainroute.data.Cached
import com.personal.rainroute.data.CameraMemory
import com.personal.rainroute.data.LocalWeather
import com.personal.rainroute.data.LinkResolver
import com.personal.rainroute.data.OfflineKind
import com.personal.rainroute.data.RouteRain
import com.personal.rainroute.trip.Trip
import com.personal.rainroute.trip.TripState
import com.personal.rainroute.widget.WeatherWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Tab(val label: String, val icon: String) {
    COMPASS("Compass", "🧭"), MAP("Map", "🗺"), PLACES("Places", "📍"), WEATHER("Weather", "🌧"), SETTINGS("Settings", "⚙")
}

data class Target(val name: String, val point: LatLon, val approximate: Boolean = false)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App

    var tab by mutableStateOf(Tab.MAP)
    var settings by mutableStateOf(app.settings.load())
        private set
    var places by mutableStateOf(app.places.load())
        private set
    var position by mutableStateOf<LatLon?>(null)
    var customStart by mutableStateOf<Target?>(null)
    var target by mutableStateOf<Target?>(null)
        private set
    var route by mutableStateOf<Route?>(null)
        private set
    var routeRain by mutableStateOf<RouteRain?>(null)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var focus by mutableStateOf<LatLon?>(null)
    var camera: CameraMemory? = app.memory.camera()
        private set
    var mapBearing by mutableStateOf(camera?.bearing ?: 0.0)
    var resetNorth by mutableStateOf(false)
    var local by mutableStateOf<Cached<LocalWeather>?>(null)
        private set
    var weatherError by mutableStateOf<String?>(null)
        private set
    var offlineHits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var onlineHits by mutableStateOf<List<SearchHit>?>(null)
        private set
    var searchNote by mutableStateOf<String?>(null)
        private set
    private var searchJob: Job? = null
    private var onlineJob: Job? = null
    private var weatherJob: Job? = null
    private var savedPosition = app.memory.lastPosition()
    var warnings by mutableStateOf<Cached<List<Warning>>?>(null)
        private set
    var forecast by mutableStateOf<Cached<List<DayForecast>>?>(null)
        private set
    var offlineVersion by mutableStateOf(0)
        private set
    var radarTemplate by mutableStateOf<String?>(null)
        private set

    private var work: Job? = null

    init {
        if (settings.radarOverlay) refreshRadar()
    }

    fun hasOffline(kind: OfflineKind) = app.offline.has(kind)
    fun offlineSize(kind: OfflineKind) = app.offline.file(kind).length()
    fun mapPath(): String? = app.offline.file(OfflineKind.MAP).takeIf { it.length() > 0 }?.absolutePath

    private fun task(label: String, block: suspend () -> Unit) {
        work?.cancel()
        busy = label
        message = null
        work = viewModelScope.launch {
            try {
                block()
                busy = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Native routing errors can surface as Errors, not only Exceptions.
                busy = null
                message = e.message ?: e.javaClass.simpleName
            }
        }
    }

    fun update(new: AppSettings) {
        val radarChanged = new.radarOverlay != settings.radarOverlay
        settings = new
        app.settings.save(new)
        if (radarChanged) {
            if (new.radarOverlay) refreshRadar() else radarTemplate = null
        }
    }

    fun refreshRadar() {
        viewModelScope.launch {
            runCatching { app.weather.radarFrame() }
                .onSuccess { if (settings.radarOverlay) radarTemplate = it.tileTemplate }
                .onFailure { message = "Radar needs an internet connection" }
        }
    }

    fun select(newTarget: Target?) {
        work?.cancel()
        busy = null
        target = newTarget
        route = null
        routeRain = null
        message = null
        if (newTarget != null) {
            focus = newTarget.point
            tab = Tab.MAP
        }
    }

    /** Accepts coordinates, plus codes and shared map links. Goes online only for short links. */
    fun importText(text: String) {
        tab = Tab.MAP
        val reference = position ?: LatLon(3.139, 101.6869)
        when (val result = LinkParser.parse(text, reference)) {
            is ParseResult.Found -> accept(result.location)
            is ParseResult.NeedsNetwork -> task("Opening short link") {
                val label = text.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() && "://" !in it }
                val location = LinkResolver.expand(result.url, label, reference)
                    ?: error("No coordinates in that link. Open it, long-press the pin and share the numbers instead.")
                busy = null
                accept(location)
            }
            ParseResult.NotFound -> message = "No coordinates found in that text"
        }
    }

    private fun accept(location: ParsedLocation) {
        select(Target(location.label ?: "Shared location", location.point, location.approximate))
        if (location.approximate) message = "Approximate position. Check the pin before saving or routing."
    }

    fun plan() {
        val to = target ?: return
        val from = customStart?.point ?: position
        if (from == null) {
            message = "Waiting for GPS. You can also long-press the map and choose \"Start here\"."
            return
        }
        route = null
        routeRain = null
        task("Routing offline") { route = app.planner.plan(from, to.point, settings.mode, settings.avoidTolls) }
    }

    fun checkRain() {
        val r = route ?: return
        task("Checking rain") { routeRain = app.weather.routeRain(r, 0.0) }
    }

    fun prepareTrip(): Boolean {
        val r = route ?: return false
        val to = target ?: return false
        Trip.state.value = TripState(destinationName = to.name, destination = to.point, route = r, rain = routeRain)
        return true
    }

    fun clearTripMessage() = Trip.state.update { it.copy(message = null) }

    fun savePlace(name: String, category: String, point: LatLon, note: String, id: String? = null) {
        val place = Place(id ?: UUID.randomUUID().toString(), name.trim().ifEmpty { "Unnamed" }, category, point, note.trim())
        persist(places.filter { it.id != place.id } + place)
    }

    fun deletePlace(place: Place) = persist(places.filter { it.id != place.id })

    private fun persist(list: List<Place>) {
        runCatching { app.places.save(list) }
            .onSuccess { places = list }
            .onFailure { message = "Could not save places: ${it.message}" }
    }

    fun exportPlaces(uri: Uri) = task("Exporting") {
        val json = Places.encode(places)
        withContext(Dispatchers.IO) {
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) } ?: error("Cannot write file")
        }
        message = "Exported ${places.size} places"
    }

    fun importPlaces(uri: Uri) = task("Importing") {
        val incoming = withContext(Dispatchers.IO) {
            val input = app.contentResolver.openInputStream(uri) ?: error("Cannot read file")
            Places.decode(input.use { it.readBytes().decodeToString() })
        }
        val ids = incoming.map { it.id }.toSet()
        persist(places.filter { it.id !in ids } + incoming)
        message = "Imported ${incoming.size} places"
    }

    fun importOffline(uri: Uri) = task("Copying offline data. Keep the app open") {
        check(!Trip.state.value.active) { "Stop the trip before replacing offline data" }
        app.planner.reset()
        val kind = withContext(Dispatchers.IO) { app.offline.import(uri) }
        offlineVersion++
        message = "${kind.label} imported"
    }

    fun saveCamera(new: CameraMemory) {
        camera = new
        app.memory.saveCamera(new)
    }

    fun rememberPosition() {
        val p = position ?: return
        val last = savedPosition
        if (last == null || Geo.distance(last, p) > 200) {
            savedPosition = p
            app.memory.savePosition(p)
        }
    }

    private fun searchCentre() = position ?: camera?.point ?: app.memory.weatherPoint()

    /** Searches the on-device index as the user types. Never uses the network. */
    fun searchOffline(query: String) {
        searchJob?.cancel()
        onlineJob?.cancel()
        onlineHits = null
        searchNote = null
        if (query.trim().length < PlaceSearch.MIN_QUERY || "://" in query) {
            offlineHits = emptyList()
            return
        }
        val near = searchCentre()
        searchJob = viewModelScope.launch {
            delay(350)
            offlineHits = withContext(Dispatchers.IO) { runCatching { app.offline.search(query, near) }.getOrDefault(emptyList()) }
        }
    }

    fun searchOnline(query: String) {
        onlineJob?.cancel()
        searchNote = "Searching online…"
        val near = searchCentre()
        onlineJob = viewModelScope.launch {
            try {
                val hits = app.weather.searchOnline(query, near)
                onlineHits = hits
                searchNote = if (hits.isEmpty()) "No online results" else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                searchNote = "Online search failed. Check your connection."
            }
        }
    }

    fun loadWeather(force: Boolean = false) {
        weatherJob?.cancel()
        weatherError = null
        if (local == null) local = app.weather.savedLocal()
        val point = position ?: app.memory.weatherPoint()
        weatherJob = viewModelScope.launch {
            suspend fun <T> attempt(label: String, block: suspend () -> T, use: (T) -> Unit) {
                try {
                    use(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    weatherError = "$label unavailable. Check your connection."
                }
            }
            attempt("Local weather", { app.weather.local(point, force) }) { local = it }
            attempt("Warnings", { app.weather.warnings(force) }) { warnings = it }
            attempt("State forecast", { app.weather.forecast(force) }) { forecast = it }
            WeatherWidget.refreshAll(app)
        }
    }
}
