package com.personal.rainroute.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.trip.LocationFeed
import com.personal.rainroute.trip.TripService

class MainActivity : ComponentActivity() {
    companion object {
        const val OPEN_WEATHER = "com.personal.rainroute.OPEN_WEATHER"
    }

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF80CBC4))
            else lightColorScheme(primary = Color(0xFF00695C))
            MaterialTheme(colorScheme = colors) { Root(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Receives text shared from WhatsApp or Google Maps, and geo: links. */
    private fun handle(intent: Intent?) {
        if (intent?.action == OPEN_WEATHER) {
            vm.tab = Tab.WEATHER
            return
        }
        // A GPX file opened from a file manager or shared from another app.
        val shared = if (intent?.action == Intent.ACTION_SEND) intent.getParcelableExtra(Intent.EXTRA_STREAM) as? android.net.Uri else intent?.data
        val type = intent?.type.orEmpty()
        if (shared != null && (type.contains("gpx") || shared.lastPathSegment.orEmpty().endsWith(".gpx", ignoreCase = true))) {
            vm.tab = Tab.PLACES
            vm.expanded["places:tracks"] = true
            vm.importGpx(shared)
            return
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
        if (!text.isNullOrBlank()) vm.importText(text.take(4000))
    }
}

@Composable
private fun Root(vm: AppViewModel) {
    val context = LocalContext.current
    var permissionRound by remember { mutableStateOf(0) }
    val feed = remember { LocationFeed(context.applicationContext) {
            vm.position = LatLon(it.latitude, it.longitude)
            // The GPS course is only trustworthy while moving; standing still it jumps around.
            vm.course = if (it.hasBearing() && it.hasSpeed() && it.speed > 1.5f) it.bearing.toDouble() else null
            vm.courseAt = System.currentTimeMillis()
            vm.fixAt = vm.courseAt
        } }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissionRound++ }
    val wanted = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, permissionRound) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) feed.start()
            if (event == Lifecycle.Event.ON_PAUSE) feed.stop()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            feed.stop()
        }
    }
    DisposableEffect(Unit) {
        if (!feed.hasPermission()) permissions.launch(wanted)
        onDispose { }
    }

    LaunchedEffect(vm.position) { vm.rememberPosition() }
    BackHandler(enabled = vm.picking != null) { vm.cancelPick() }
    if (vm.panel) RoutePanel(vm)
    vm.quick?.let { QuickPickDialog(vm, it) }
    vm.shareFor?.let { ShareDialog(vm, it) }
    ElevationDialog(vm)

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = vm.tab == tab,
                        onClick = { vm.tab = tab; vm.message = null },
                        icon = { GlyphIcon(tab.glyph) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (vm.tab) {
                Tab.COMPASS -> CompassScreen(vm)
                Tab.MAP -> MapScreen(vm) {
                    if (!feed.hasPermission()) permissions.launch(wanted)
                    else if (vm.prepareTrip()) TripService.start(context)
                }
                Tab.PLACES -> PlacesScreen(vm)
                Tab.WEATHER -> WeatherScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm)
            }
        }
    }
}
