package com.personal.rainroute.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.Route
import com.personal.rainroute.data.CameraMemory
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource

private fun saveView(vm: AppViewModel, map: MapLibreMap) {
    val c = map.cameraPosition
    val target = c.target ?: return
    vm.saveCamera(CameraMemory(LatLon(target.latitude, target.longitude), c.zoom, c.bearing))
}

@Composable
fun OfflineMap(vm: AppViewModel, route: Route?, me: LatLon?, follow: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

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
            ready.addOnCameraMoveListener { vm.mapBearing = ready.cameraPosition.bearing }
            ready.addOnCameraIdleListener { saveView(vm, ready) }
            ready.addOnMapLongClickListener {
                vm.select(Target("Dropped pin", LatLon(it.latitude, it.longitude)))
                true
            }
            map = ready
        }
    }

    val styleJson = remember(vm.offlineVersion, vm.radarTemplate) { MapStyle.build(vm.mapPath(), vm.radarTemplate) }
    LaunchedEffect(map, styleJson) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(Style.Builder().fromJson(styleJson)) { style = it }
    }

    fun set(source: String, json: String) {
        style?.getSourceAs<GeoJsonSource>(source)?.setGeoJson(json)
    }
    LaunchedEffect(style, route) { set("route", MapStyle.line(route?.shape)) }
    LaunchedEffect(style, vm.places) { set("places", MapStyle.points(vm.places.map { it.point to it.name })) }
    LaunchedEffect(style, vm.target) { set("target", MapStyle.points(listOfNotNull(vm.target?.let { it.point to "" }))) }
    LaunchedEffect(style, me) { set("me", MapStyle.points(listOfNotNull(me?.let { it to "" }))) }

    LaunchedEffect(map, vm.resetNorth) {
        val m = map ?: return@LaunchedEffect
        if (!vm.resetNorth) return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.bearingTo(0.0))
        vm.resetNorth = false
    }

    LaunchedEffect(map, vm.focus) {
        val m = map ?: return@LaunchedEffect
        val p = vm.focus ?: return@LaunchedEffect
        m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.0))
        vm.focus = null
    }
    LaunchedEffect(map, route) {
        val m = map ?: return@LaunchedEffect
        val shape = route?.shape ?: return@LaunchedEffect
        if (follow || shape.distinct().size < 2) return@LaunchedEffect
        val bounds = LatLngBounds.Builder().apply { shape.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120))
    }
    LaunchedEffect(map, me, follow) {
        val m = map ?: return@LaunchedEffect
        if (follow && me != null) m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(me.lat, me.lon), 16.0))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
