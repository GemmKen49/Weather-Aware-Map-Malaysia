package com.personal.rainroute.ui

import android.hardware.GeomagneticField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.Rain
import com.personal.rainroute.core.Route
import com.personal.rainroute.core.Turns
import com.personal.rainroute.data.RouteRain
import com.personal.rainroute.trip.Trip
import com.personal.rainroute.data.CameraMemory
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/** The tappable pin whose screen position is closest to a tap, within [limitPx]. */
private fun nearestPin(map: MapLibreMap, pins: List<Target>, at: LatLng, limitPx: Float): Target? {
    val tap = map.projection.toScreenLocation(at)
    var best: Target? = null
    var bestDistance = limitPx
    for (pin in pins) {
        val p = map.projection.toScreenLocation(LatLng(pin.point.lat, pin.point.lon))
        val d = kotlin.math.hypot(p.x - tap.x, p.y - tap.y)
        if (d < bestDistance) {
            best = pin
            bestDistance = d
        }
    }
    return best
}

private fun saveView(vm: AppViewModel, map: MapLibreMap) {
    val c = map.cameraPosition
    val target = c.target ?: return
    vm.saveCamera(CameraMemory(LatLon(target.latitude, target.longitude), c.zoom, c.bearing))
}

@Composable
fun OfflineMap(
    vm: AppViewModel, route: Route?, rain: RouteRain?, me: LatLon?, follow: Boolean,
    recording: List<LatLon>, alongMeters: Double?, driven: List<LatLon>, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = context.resources.displayMetrics.density
    val headingState = rememberHeading(uprightAware = true).second
    val declination = remember(me != null) {
        (me ?: vm.camera?.point)?.let {
            GeomagneticField(it.lat.toFloat(), it.lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble()
        } ?: 0.0
    }
    // Which way "me" faces: the GPS course while moving, otherwise the phone's compass. Read it inside effects only.
    fun facing(): Double? {
        vm.course?.let { if (System.currentTimeMillis() - vm.courseAt < 4000) return it }
        return headingState.value.magnetic?.let { Geo.normalize(it + declination) }
    }
    fun sameFacing(a: Double?, b: Double?) = (a == null && b == null) || (a != null && b != null && abs(Geo.turn(a, b)) < 3.0)

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> {
                    map?.let { saveView(vm, it) }
                    mapView.onPause()
                }
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            map?.let { saveView(vm, it) }
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { ready ->
            val start = vm.camera ?: CameraMemory(LatLon(3.139, 101.6869), 10.0)
            ready.cameraPosition = CameraPosition.Builder()
                .target(LatLng(start.point.lat, start.point.lon)).zoom(start.zoom).bearing(start.bearing).build()
            ready.uiSettings.isCompassEnabled = false // Replaced by the app's own compass button.
            vm.mapBearing = start.bearing
            ready.addOnCameraMoveListener {
                val c = ready.cameraPosition
                vm.mapBearing = c.bearing
                vm.mapZoom = c.zoom
                vm.mapTilt = c.tilt
                c.target?.let { vm.mapLat = it.latitude }
            }
            ready.addOnCameraIdleListener { saveView(vm, ready) }
            // Dragging, pinching or rotating the map by hand stops it following "me"; the compass button resumes.
            ready.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) vm.camMode = CamMode.FREE
            }
            ready.addOnMapClickListener { at ->
                if (Trip.state.value.active) return@addOnMapClickListener false
                val hit = nearestPin(ready, vm.pins(), at, 28f * density)
                if (hit != null) vm.inspect(hit)
                hit != null
            }
            ready.addOnMapLongClickListener {
                if (Trip.state.value.active) return@addOnMapLongClickListener false
                val point = LatLon(it.latitude, it.longitude)
                val slot = vm.picking
                if (slot != null) vm.assign(slot, Target("Pinned location", point)) else vm.select(Target("Dropped pin", point))
                true
            }
            map = ready
        }
    }

    val styleJson = remember(vm.offlineVersion, vm.radarSet) { MapStyle.build(vm.mapPath(), vm.radarSet) }
    LaunchedEffect(map, styleJson) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(styleJson)) {
            MapIcons.install(it, density)
            style = it
        }
    }

    fun set(source: String, json: String) {
        style?.getSourceAs<GeoJsonSource>(source)?.setGeoJson(json)
    }
    LaunchedEffect(style, route, rain) {
        set(
            "route",
            if (route == null) MapStyle.line(null)
            else MapStyle.routeLine(Rain.colourSegments(route, rain?.samples.orEmpty(), rain?.checkedAt ?: 0L)),
        )
    }
    val alongBucket = alongMeters?.let { (it / 10).toInt() }
    LaunchedEffect(style, route, alongBucket, driven) {
        val onRoute = if (route == null || alongMeters == null || alongMeters < 5) emptyList()
        else Geo.slice(route.shape, route.cumulative, 0.0, alongMeters.coerceAtMost(route.cumulative.last()))
        // Road driven before a reroute, then the driven part of the new route.
        val passed = driven + onRoute
        set("passed", MapStyle.line(passed.takeIf { it.size >= 2 }))
    }
    val turns = remember(route) { route?.let { Turns.of(it) }.orEmpty() }
    LaunchedEffect(style, turns, alongBucket) {
        val from = (alongMeters ?: 0.0) - 15.0
        set("turns", MapStyle.turns(turns.filter { it.atMeters >= from }))
    }
    LaunchedEffect(style, vm.alternatives, vm.altIndex, route) {
        val others = if (route == null) emptyList() else vm.alternatives.filterIndexed { i, _ -> i != vm.altIndex }.map { it.shape }
        set("alts", MapStyle.lines(others))
    }
    LaunchedEffect(style, vm.radarSet, vm.radarIndex) {
        val set = vm.radarSet ?: return@LaunchedEffect
        val st = style ?: return@LaunchedEffect
        set.images.indices.forEach { i ->
            st.getLayer(MapStyle.radarLayer(i))?.setProperties(PropertyFactory.visibility(if (i == vm.radarIndex) Property.VISIBLE else Property.NONE))
        }
    }
    LaunchedEffect(style, recording.size) { set("rec", MapStyle.line(recording.takeIf { it.size >= 2 })) }
    LaunchedEffect(style, vm.shownShape) { set("shown", MapStyle.line(vm.shownShape.takeIf { it.size >= 2 })) }
    LaunchedEffect(map, vm.trackBounds) {
        val m = map ?: return@LaunchedEffect
        val shape = vm.trackBounds ?: return@LaunchedEffect
        vm.trackBounds = null
        vm.camMode = CamMode.FREE
        if (shape.distinct().size < 2) return@LaunchedEffect
        val bounds = LatLngBounds.Builder().apply { shape.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120))
    }
    LaunchedEffect(style, vm.places, vm.weatherSpot) { set("places", MapStyle.points(vm.visiblePlaces().map { it.point to it.name })) }
    LaunchedEffect(style, vm.weatherSpot) {
        set("weather", MapStyle.points(listOfNotNull(vm.weatherSpot?.let { it.point to (it.name ?: "Weather") })))
    }
    LaunchedEffect(style, vm.routeFrom, vm.routeTo, vm.stops, vm.panel, vm.picking, route) {
        val show = route != null || vm.panel || vm.picking != null
        val items = if (!show) emptyList() else
            listOfNotNull(vm.routeFrom?.let { it.point to "Start" }) +
                vm.stops.mapIndexed { i, s -> s.point to "Stop ${i + 1}" } +
                listOfNotNull(vm.routeTo?.let { it.point to "Destination" })
        set("plan", MapStyle.points(items))
    }
    LaunchedEffect(style, vm.target) { set("target", MapStyle.points(listOfNotNull(vm.target?.let { it.point to "" }))) }
    LaunchedEffect(style, me) {
        snapshotFlow { facing() }.distinctUntilChanged { a, b -> sameFacing(a, b) }.collect { set("me", MapStyle.me(me, it)) }
    }

    LaunchedEffect(map, vm.resetNorth) {
        val m = map ?: return@LaunchedEffect
        if (!vm.resetNorth) return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).tilt(0.0).build()))
        vm.resetNorth = false
    }

    LaunchedEffect(map, vm.focus) {
        val m = map ?: return@LaunchedEffect
        val p = vm.focus ?: return@LaunchedEffect
        vm.camMode = CamMode.FREE
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.0))
        vm.focus = null
    }
    LaunchedEffect(map, route) {
        val m = map ?: return@LaunchedEffect
        val shape = route?.shape ?: return@LaunchedEffect
        if (follow || shape.distinct().size < 2) return@LaunchedEffect
        vm.camMode = CamMode.FREE
        val bounds = LatLngBounds.Builder().apply { shape.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120))
    }
    // A trip starts following "me"; when it ends the map is levelled out again.
    LaunchedEffect(map, follow) {
        val m = map ?: return@LaunchedEffect
        vm.tiltOverride = null // each trip starts from the default: tilted while navigating
        if (follow) {
            vm.camMode = CamMode.HEADING
        } else if (m.cameraPosition.tilt > 0.5) {
            vm.camMode = CamMode.FREE
            m.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).bearing(0.0).tilt(0.0).build()), 600)
        }
    }
    // Keep "me" in the middle with the map turned the way I face, like a navigation view.
    // Following only turns the map, except while navigating, where it also tilts. Tapping the scale bar flips that.
    var following by remember { mutableStateOf(false) }
    LaunchedEffect(map, vm.camMode, me, vm.tiltOverride) {
        val m = map ?: return@LaunchedEffect
        if (vm.camMode != CamMode.HEADING) {
            following = false
            return@LaunchedEffect
        }
        val here = me ?: return@LaunchedEffect
        var zoomIn = !following // zoom in once when following starts, then leave the zoom to me
        following = true
        val tilt = if (vm.tiltOverride ?: follow) 45.0 else 0.0
        snapshotFlow { facing() }.distinctUntilChanged { a, b -> sameFacing(a, b) }.collect { face ->
            val now = m.cameraPosition
            val next = CameraPosition.Builder()
                .target(LatLng(here.lat, here.lon)).zoom(if (zoomIn) 17.0 else now.zoom).bearing(face ?: now.bearing).tilt(tilt).build()
            zoomIn = false
            m.easeCamera(CameraUpdateFactory.newCameraPosition(next), 500)
        }
    }
    // Not following: the scale bar just tilts or levels the map where it is.
    LaunchedEffect(map, vm.tiltOverride) {
        val m = map ?: return@LaunchedEffect
        val want = vm.tiltOverride ?: return@LaunchedEffect
        if (vm.camMode == CamMode.HEADING) return@LaunchedEffect
        m.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition).tilt(if (want) 45.0 else 0.0).build()), 400)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
