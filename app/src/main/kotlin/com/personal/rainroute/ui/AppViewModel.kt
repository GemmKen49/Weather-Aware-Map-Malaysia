package com.personal.rainroute.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.rainroute.App
import com.personal.rainroute.trip.HazeAlert
import com.personal.rainroute.trip.RainChanceAlert
import com.personal.rainroute.core.DayForecast
import com.personal.rainroute.core.Departure
import com.personal.rainroute.core.DepartureOption
import com.personal.rainroute.core.Elevation
import com.personal.rainroute.core.ElevationProfile
import com.personal.rainroute.core.Gpx
import com.personal.rainroute.core.RadarSet
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.TrackPoint
import com.personal.rainroute.data.RouteForecast
import com.personal.rainroute.data.TrackInfo
import com.personal.rainroute.trip.Recorder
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
import com.personal.rainroute.data.WidgetStyle
import com.personal.rainroute.widget.WeatherWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Tab(val label: String, val glyph: Glyph) {
    COMPASS("Compass", Glyph.COMPASS), PLACES("Places", Glyph.PIN), MAP("Map", Glyph.MAP), WEATHER("Weather", Glyph.CLOUD), SETTINGS("Settings", Glyph.GEAR)
}

data class Target(
    val name: String,
    val point: LatLon,
    val approximate: Boolean = false,
    val note: String = "",
    val placeId: String? = null,
    val category: String? = null,
)

/** What a long-press on the map is currently choosing. */
enum class Pick(val label: String) {
    FROM("the start"), TO("the destination"), STOP("a stop"), WEATHER("the weather location")
}

fun Place.asTarget() = Target(name, point, note = note, placeId = id, category = category)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val camera0 = app.memory.camera()

    var tab by mutableStateOf(Tab.MAP)
    var settings by mutableStateOf(app.settings.load())
        private set
    var places by mutableStateOf(app.places.load())
        private set
    var position by mutableStateOf<LatLon?>(null)
    var routeFrom by mutableStateOf<Target?>(null) // null means "my GPS position"
    var routeTo by mutableStateOf<Target?>(null)
    var stops by mutableStateOf<List<Target>>(emptyList())
        private set
    var panel by mutableStateOf(false)
    var picking by mutableStateOf<Pick?>(null)
        private set
    var quick by mutableStateOf<Pick?>(null)
    var shareFor by mutableStateOf<Target?>(null)
    var infoMinimized by mutableStateOf(false)
    var routeMinimized by mutableStateOf(false)
    /** The best route and its alternates, and which one is showing. Empty unless the router found alternates. */
    var alternatives by mutableStateOf<List<Route>>(emptyList())
    var altIndex by mutableStateOf(0)
    /** The weather detail whose full page is open, if any. */
    var detail by mutableStateOf<DetailKind?>(null)
    var widgetStyle by mutableStateOf(app.widgetStyle.load())
    var searchOpen by mutableStateOf(false)
    /** The search box text. Kept here (with the results) so it survives switching tabs, until the app is closed. */
    var searchQuery by mutableStateOf("")
    var placesQuery by mutableStateOf("")
    /** Scroll positions and open/closed sections, kept per session: they reset when the app is closed. */
    val weatherScroll = androidx.compose.foundation.ScrollState(0)
    val settingsScroll = androidx.compose.foundation.ScrollState(0)
    val placesList = androidx.compose.foundation.lazy.LazyListState()
    val expanded = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    /** The day shown in graphs and the hourly strip: -1 yesterday, 0 today, 1 tomorrow and so on. */
    var dayOffset by mutableStateOf(0)
    var weatherSpot by mutableStateOf(app.memory.weatherSpot())
        private set
    var mapZoom by mutableStateOf(camera0?.zoom ?: 10.0)
    var mapLat by mutableStateOf(camera0?.point?.lat ?: 3.139)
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
    var camera: CameraMemory? = camera0
        private set
    var mapBearing by mutableStateOf(camera?.bearing ?: 0.0)
    var resetNorth by mutableStateOf(false)
    /** FREE leaves the camera alone. HEADING keeps it on "me", turned the way the phone or vehicle faces. */
    var camMode by mutableStateOf(CamMode.FREE)
    /** Direction of travel from the GPS (true north, degrees) while moving, and when it was measured. */
    var course by mutableStateOf<Double?>(null)
    var courseAt = 0L
    /** When the last GPS fix arrived, for showing things only while the GPS is working. */
    var fixAt by mutableLongStateOf(0L)
    /** The map's current tilt, and a tilt chosen by tapping the scale bar (null: tilted only while navigating). */
    var mapTilt by mutableStateOf(0.0)
    var tiltOverride by mutableStateOf<Boolean?>(null)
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
    /** The radar pictures on offer, the one showing, and whether they are playing as an animation. */
    var radarSet by mutableStateOf<RadarSet?>(null)
        private set
    var radarIndex by mutableStateOf(0)
    var radarPlaying by mutableStateOf(false)

    var tracks by mutableStateOf(app.tracks.list())
        private set
    /** A saved track drawn on the map, if any. */
    var shownTrack by mutableStateOf<String?>(null)
        private set
    var shownShape by mutableStateOf<List<LatLon>>(emptyList())
        private set
    /** A height profile being shown in a dialog, with what it is for. */
    var elevation by mutableStateOf<ElevationProfile?>(null)
    var elevationTitle by mutableStateOf("")
    /** Departure times for the planned route, and which one the rain check assumes. */
    var leaveOptions by mutableStateOf<List<DepartureOption>>(emptyList())
        private set
    private var routeForecast: RouteForecast? = null

    private var work: Job? = null

    private companion object {
        const val SAME_SPOT_M = 15.0
        val GENERIC_NAMES = setOf("Pinned location", "Dropped pin", "Shared location")
    }

    init {
        if (settings.radarOverlay) refreshRadar()
        viewModelScope.launch(Dispatchers.IO) {
            Recorder.recover(app)?.let { name ->
                message = "Recovered an unfinished recording as \"$name\""
                tracks = app.tracks.list()
            }
        }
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

    fun updateWidget(new: WidgetStyle) {
        widgetStyle = new
        app.widgetStyle.save(new)
        WeatherWidget.refreshAll(app)
    }

    fun update(new: AppSettings) {
        val radarChanged = new.radarOverlay != settings.radarOverlay
        settings = new
        app.settings.save(new)
        if (radarChanged) {
            if (new.radarOverlay) refreshRadar() else { radarSet = null; radarPlaying = false }
        }
    }

    fun refreshRadar() {
        viewModelScope.launch {
            runCatching { app.weather.radarImages() }
                .onSuccess {
                    if (!settings.radarOverlay) return@onSuccess
                    // Stay on the newest real picture unless the person is looking at another one.
                    val wasLatest = radarSet?.let { old -> radarIndex == old.latest } != false
                    radarSet = it
                    if (wasLatest || radarIndex >= it.images.size) radarIndex = it.latest
                }
                .onFailure { message = "Radar needs an internet connection" }
        }
    }

    fun select(newTarget: Target?) {
        work?.cancel()
        busy = null
        target = newTarget
        message = null
        infoMinimized = false
        searchOpen = false
        if (newTarget != null) {
            focus = newTarget.point
            tab = Tab.MAP
        }
    }

    /** Shows details for a tapped pin without moving the map. */
    fun inspect(newTarget: Target) {
        target = newTarget
        message = null
        infoMinimized = false
    }

    fun visiblePlaces(): List<Place> {
        val spot = weatherSpot ?: return places
        return places.filter { it.id != spot.placeId && Geo.distance(it.point, spot.point) > SAME_SPOT_M }
    }

    private fun spotTarget(spot: com.personal.rainroute.data.WeatherSpot): Target {
        val place = places.firstOrNull { it.id == spot.placeId } ?: places.firstOrNull { Geo.distance(it.point, spot.point) <= SAME_SPOT_M }
        return Target(
            place?.name ?: spot.name ?: "Weather location", spot.point,
            note = place?.note.orEmpty(), placeId = place?.id, category = place?.category,
        )
    }

    /** Everything on the map that can be tapped. The weather pin comes first so it wins an overlap. */
    fun pins(): List<Target> = listOfNotNull(weatherSpot?.let(::spotTarget)) + visiblePlaces().map { it.asTarget() }

    fun isWeatherSpot(t: Target) = weatherSpot?.let { Geo.distance(it.point, t.point) <= SAME_SPOT_M } == true

    // ---- Route planning ----

    fun openRoute(to: Target? = null) {
        if (to != null) routeTo = to else if (routeTo == null) routeTo = target
        panel = true
    }

    fun startPick(slot: Pick) {
        picking = slot
        quick = null
        panel = false
        tab = Tab.MAP
    }

    fun cancelPick() {
        val slot = picking
        picking = null
        quick = null
        if (slot == Pick.WEATHER) tab = Tab.WEATHER else if (slot != null) panel = true
    }

    /** Fills a route slot, or the weather location, and returns to where the user was. */
    fun assign(slot: Pick, t: Target) {
        picking = null
        quick = null
        when (slot) {
            Pick.FROM -> routeFrom = t
            Pick.TO -> routeTo = t
            Pick.STOP -> stops = stops + t
            Pick.WEATHER -> weatherHere(t)
        }
        if (slot == Pick.WEATHER) {
            tab = Tab.WEATHER
        } else {
            route = null
            routeRain = null
            resetDeparture()
            panel = true
        }
    }

    fun useGpsAsStart() {
        routeFrom = null
        route = null
        routeRain = null
        resetDeparture()
        routeMinimized = false
        alternatives = emptyList()
        altIndex = 0
    }

    fun chooseRoute(index: Int) {
        val picked = alternatives.getOrNull(index) ?: return
        altIndex = index
        route = picked
        routeRain = null // the rain check belongs to the route it was made for
        resetDeparture()
    }

    private fun resetDeparture() {
        leaveOptions = emptyList()
        routeForecast = null
    }

    fun removeStop(index: Int) {
        stops = stops.filterIndexed { i, _ -> i != index }
    }

    fun swapEnds() {
        val to = routeTo
        val from = routeFrom ?: position?.let { Target("My location", it) }
        routeTo = from
        routeFrom = to
    }

    fun clearRoute() {
        work?.cancel()
        busy = null
        route = null
        routeRain = null
        resetDeparture()
        alternatives = emptyList()
        altIndex = 0
    }

    // ---- Weather location ----

    fun weatherHere(t: Target) {
        val generic = t.placeId == null && t.name in GENERIC_NAMES
        setWeatherSpot(t.point, if (generic) null else t.name, t.placeId)
    }

    fun setWeatherSpot(point: LatLon?, name: String?, placeId: String?) {
        val spot = point?.let { com.personal.rainroute.data.WeatherSpot(name, it, placeId) }
        weatherSpot = spot
        app.memory.saveWeatherSpot(spot)
        local = null
        loadWeather(force = true)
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
        val to = routeTo
        if (to == null) {
            message = "Choose a destination first"
            return
        }
        val from = routeFrom?.point ?: position
        if (from == null) {
            message = "Waiting for GPS. Pick a start on the map instead."
            return
        }
        val s = settings
        val via = stops.map { it.point }
        panel = false
        route = null
        routeRain = null
        resetDeparture()
        alternatives = emptyList()
        altIndex = 0
        task("Routing offline") {
            val all = app.planner.planAll(from, to.point, s.mode, s.avoidTolls, via, s.useRail, s.preferMainRoads)
            alternatives = if (all.size > 1) all else emptyList()
            route = all.first()
        }
    }

    fun checkRain() {
        val r = route ?: return
        task("Checking rain") { routeRain = app.weather.routeRain(r, 0.0) }
    }

    /** Compares setting off now with setting off up to three hours later, from the hourly forecast. */
    fun planDeparture() {
        val r = route ?: return
        task("Comparing departure times") {
            val forecast = app.weather.routeForecast(r, 0.0)
            routeForecast = forecast
            leaveOptions = Departure.options(forecast.points, forecast.hours)
            val best = Departure.best(leaveOptions)
            if (best != null) {
                if (best.offsetMinutes == 0) routeRain = app.weather.routeRain(r, 0.0) else applyDeparture(best.offsetMinutes, forecast)
            }
        }
    }

    /** Colours the route for a departure [offsetMinutes] from now. Leaving now uses the radar as well. */
    fun chooseDeparture(offsetMinutes: Int) {
        val data = routeForecast ?: return
        if (offsetMinutes == 0) checkRain() else applyDeparture(offsetMinutes, data)
    }

    private fun applyDeparture(offsetMinutes: Int, data: RouteForecast) {
        val samples = Departure.samples(data.points, data.hours, offsetMinutes)
        val label = leaveOptions.firstOrNull { it.offsetMinutes == offsetMinutes }?.label ?: "+$offsetMinutes min"
        routeRain = RouteRain(
            samples,
            "Leaving $label: " + Rain.summary(samples, data.at + offsetMinutes * 60L),
            data.at, listOf("Forecast only"), offsetMinutes,
        )
    }

    // ---- Elevation ----

    /** Heights from the offline file when it is installed and covers the points, otherwise from the online service. */
    private suspend fun heightsFor(points: List<LatLon>): List<Double> {
        withContext(Dispatchers.IO) { app.offline.elevation()?.heights(points) }?.let { return it }
        try {
            return app.weather.elevations(points).also { check(it.size == points.size) { "The elevation service gave an incomplete answer" } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error("No internet and no offline elevation file. Build one with \"Build offline elevation data\" and import it in Settings. (${e.message})")
        }
    }

    fun showRouteElevation() {
        val r = route ?: return
        task("Getting heights") {
            val spots = Elevation.sample(r.shape, r.cumulative)
            val heights = heightsFor(spots.map { it.first })
            elevationTitle = "Route to ${routeTo?.name ?: "destination"}"
            elevation = ElevationProfile(spots.map { it.second }, heights)
        }
    }

    fun showTrackElevation(id: String) {
        val info = tracks.firstOrNull { it.id == id } ?: return
        task("Getting heights") {
            val points = withContext(Dispatchers.IO) { app.tracks.points(id) }
            // Recorded altitude needs no internet; a track without it asks the elevation service.
            val own = Elevation.fromTrack(points)
            val profile = own ?: run {
                val shape = points.map { it.point }
                val spots = Elevation.sample(shape)
                ElevationProfile(spots.map { it.second }, heightsFor(spots.map { it.first }))
            }
            elevationTitle = info.name
            elevation = profile
        }
    }

    // ---- Tracks and GPX ----

    fun refreshTracks() {
        tracks = app.tracks.list()
    }

    fun showTrack(id: String) {
        val points = runCatching { app.tracks.points(id) }.getOrDefault(emptyList())
        if (points.size < 2) {
            message = "Could not read that track"
            return
        }
        shownTrack = id
        shownShape = points.map { it.point }
        tab = Tab.MAP
        trackBounds = shownShape
    }

    /** Set when a track has just been shown, so the map can zoom to it once. */
    var trackBounds by mutableStateOf<List<LatLon>?>(null)

    fun hideTrack() {
        shownTrack = null
        shownShape = emptyList()
    }

    fun renameTrack(id: String, name: String) {
        runCatching { app.tracks.rename(id, name) }.onFailure { message = it.message }
        refreshTracks()
    }

    fun deleteTrack(id: String) {
        app.tracks.delete(id)
        if (shownTrack == id) hideTrack()
        refreshTracks()
    }

    fun exportTrack(uri: Uri, id: String) = task("Exporting") {
        val text = withContext(Dispatchers.IO) { app.tracks.gpx(id) }
        write(uri, text)
        message = "Exported the track as GPX"
    }

    fun exportRoute(uri: Uri) {
        val r = route ?: return
        task("Exporting") {
            val points = r.shape.map { TrackPoint(it.lat, it.lon) }
            write(uri, Gpx.write("To ${routeTo?.name ?: "destination"}", points, asRoute = true))
            message = "Exported the route as GPX"
        }
    }

    private suspend fun write(uri: Uri, text: String) = withContext(Dispatchers.IO) {
        app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("Cannot write file")
    }

    /** Reads a GPX file: tracks and routes become saved tracks, stand-alone waypoints become saved places. */
    fun importGpx(uri: Uri) = task("Importing GPX") {
        val xml = withContext(Dispatchers.IO) {
            val input = app.contentResolver.openInputStream(uri) ?: error("Cannot read file")
            input.use { it.readBytes().also { bytes -> require(bytes.size <= 20 * 1024 * 1024) { "That GPX file is too large" } } }
                .decodeToString()
        }
        val file = Gpx.parse(xml)
        if (file.tracks.isEmpty() && file.waypoints.isEmpty()) error("No tracks or waypoints found in that file")
        val saved = withContext(Dispatchers.IO) { file.tracks.map { app.tracks.save(it.name, it.points) } }
        val known = places
        val fresh = file.waypoints.filter { w -> known.none { it.name == w.name && Geo.distance(it.point, w.point) < SAME_SPOT_M } }
        if (fresh.isNotEmpty()) {
            persist(places + fresh.map { Place(UUID.randomUUID().toString(), it.name, "Other", it.point, it.note) })
        }
        refreshTracks()
        message = listOfNotNull(
            saved.size.takeIf { it > 0 }?.let { "$it track(s)" },
            fresh.size.takeIf { it > 0 }?.let { "$it place(s)" },
        ).joinToString(" and ").ifEmpty { "Nothing new in that file" }.let { "Imported $it" }
        if (saved.size == 1) showTrack(saved.first().id)
    }

    fun prepareTrip(): Boolean {
        val r = route ?: return false
        val to = routeTo ?: return false
        Trip.state.value = TripState(
            destinationName = to.name, destination = to.point, stops = if (r.rail) emptyList() else stops.map { it.point },
            route = r, rain = routeRain,
        )
        alternatives = emptyList() // the trip follows the chosen route only
        return true
    }

    fun clearTripMessage() = Trip.state.update { it.copy(message = null) }

    fun savePlace(name: String, category: String, point: LatLon, note: String, id: String? = null) {
        val place = Place(id ?: UUID.randomUUID().toString(), name.trim().ifEmpty { "Unnamed" }, category, point, note.trim())
        persist(places.filter { it.id != place.id } + place)
        // Keep the weather pin in step when its saved place is renamed or moved.
        weatherSpot?.takeIf { it.placeId == place.id && (it.point != place.point || it.name != place.name) }
            ?.let { setWeatherSpot(place.point, place.name, place.id) }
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
        val spot = weatherSpot
        val point = spot?.point ?: position ?: app.memory.weatherPoint()
        if (local == null) local = app.weather.savedLocal()?.takeIf { Geo.distance(it.value.point, point) < 3000 }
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
            attempt("Local weather", { app.weather.local(point, force, spot?.name) }) {
                local = it
                HazeAlert.check(app, it.value.overview.air, it.value.area, app.settings.load().hazeAlerts)
                // A saved copy from before going offline is old news, so only fresh forecasts can alert.
                if (!it.stale) app.settings.load().let { s -> RainChanceAlert.check(app, it.value.overview, it.value.area, s.rainChanceAlerts, s.rainChanceThreshold) }
            }
            attempt("Warnings", { app.weather.warnings(force) }) { warnings = it }
            attempt("State forecast", { app.weather.forecast(force) }) { forecast = it }
            WeatherWidget.refreshAll(app)
        }
    }
}

enum class CamMode { FREE, HEADING }
