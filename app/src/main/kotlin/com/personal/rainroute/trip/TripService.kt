package com.personal.rainroute.trip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.personal.rainroute.App
import com.personal.rainroute.R
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LimitWay
import com.personal.rainroute.core.Route
import com.personal.rainroute.core.SpeedLimit
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.NavTracker
import com.personal.rainroute.core.OffRouteAction
import com.personal.rainroute.core.OffRouteMonitor
import com.personal.rainroute.core.RainLevel
import com.personal.rainroute.core.TravelMode
import com.personal.rainroute.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Keeps navigation and rain checks running with the screen off. */
class TripService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val app get() = application as App
    private var feed: LocationFeed? = null
    private var rainJob: Job? = null
    private var rerouteJob: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val offRoute = OffRouteMonitor()
    private var turnBackShown = false
    private var lastReroute = 0L
    private var announced: String? = null
    private var alertedLevel = RainLevel.DRY
    private var alertedAt = 0L

    // Posted speed limits on the road ahead, fetched in stretches of about 4 km.
    private var limitWays: List<LimitWay> = emptyList()
    private var limitsUntil = -1.0
    private var limitsRetryAt = 0L
    private var limitJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(TRIP, "Active trip", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(RAIN, "Rain alerts", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || Trip.state.value.route == null) {
            finish("Trip stopped")
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, TRIP_ID, tripNotification("Waiting for GPS"), type)
        if (feed != null) return START_NOT_STICKY

        Trip.state.update { it.copy(active = true, message = null, progress = null) }
        if (app.settings.load().voice) {
            tts = TextToSpeech(this) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.US
                    ttsReady = true
                }
            }
        }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rainroute:trip")
            .apply { acquire(8 * 60 * 60 * 1000L) }
        feed = LocationFeed(this, ::onFix)
        if (feed?.start() != true) {
            finish("Location permission or GPS is missing")
            return START_NOT_STICKY
        }
        startRainChecks()
        return START_NOT_STICKY
    }

    private fun onFix(location: Location) {
        val state = Trip.state.value
        val route = state.route ?: return
        val position = LatLon(location.latitude, location.longitude)
        val progress = NavTracker.progress(route, position, if (location.hasAccuracy()) location.accuracy else 0f)
        // A stop counts as reached once you are within 60 m of it.
        val stopsLeft = state.stops.filter { Geo.distance(position, it) > 60 }
        val speed = if (location.hasSpeed()) location.speed * 3.6 else null
        val limit = if (route.mode == TravelMode.CAR || route.mode == TravelMode.MOTORCYCLE) limitAt(route, position, progress.alongMeters) else null
        Trip.state.update { it.copy(position = position, progress = progress, stops = stopsLeft, speedKmh = speed, speedLimit = limit) }
        if (stopsLeft.size < state.stops.size) say("Stop reached")

        if (progress.arrived) {
            say("You have arrived")
            finish("Arrived at ${state.destinationName}")
            return
        }
        getSystemService(NotificationManager::class.java)
            .notify(TRIP_ID, tripNotification("${distanceText(progress.metersToNext)}: ${progress.nextInstruction}"))

        val stage = if (progress.offRoute) null else if (progress.metersToNext < 60) "now" else if (progress.metersToNext < 300) "soon" else null
        if (stage != null && announced != "$stage ${progress.nextInstruction}") {
            announced = "$stage ${progress.nextInstruction}"
            say(if (stage == "soon") "In ${distanceText(progress.metersToNext)}, ${progress.nextInstruction}" else progress.nextInstruction)
        }

        // Rail positions drift underground, so rail trips are never rerouted.
        if (route.rail) return
        val nowMs = System.currentTimeMillis()
        when (offRoute.update(progress.offRoute, progress.awayMeters, nowMs)) {
            OffRouteAction.TURN_BACK -> {
                turnBackShown = true
                Trip.state.update { it.copy(message = "Off route. Turn back to rejoin it") }
                say("You are off the route. Please turn back")
            }
            OffRouteAction.REROUTE -> if (nowMs - lastReroute > 20_000 && rerouteJob?.isActive != true) {
                lastReroute = nowMs
                reroute(position)
            }
            OffRouteAction.NONE -> if (turnBackShown && !progress.offRoute) {
                turnBackShown = false
                Trip.state.update { if (it.message?.startsWith("Off route. Turn back") == true) it.copy(message = null) else it }
            }
        }
    }

    private fun limitAt(route: Route, position: LatLon, along: Double): Int? {
        if (route.rail || !app.settings.load().speedLimits) return null
        fetchLimits(route, along)
        return SpeedLimit.at(limitWays, position)
    }

    /** Fetches the limits for the next few km when the ones already known are about to run out. */
    private fun fetchLimits(route: Route, along: Double) {
        val nowMs = System.currentTimeMillis()
        if (limitJob?.isActive == true || along < limitsUntil - 1000 || nowMs < limitsRetryAt) return
        val from = along.coerceAtLeast(0.0)
        val to = minOf(route.cumulative.last(), from + 4000.0)
        if (to - from < 50) return
        val n = Math.ceil((to - from) / 250.0).toInt().coerceAtLeast(1)
        val points = (0..n).map { Geo.pointAt(route.shape, route.cumulative, from + (to - from) * it / n) }
        val offline = app.offline.limits()
        limitJob = scope.launch {
            try {
                // With the offline file installed no internet is used for limits at all.
                val found = if (offline != null) withContext(Dispatchers.IO) { offline.waysNear(points) } else app.weather.speedLimits(points)
                limitWays = (limitWays + found).distinctBy { it.shape.first() to it.kmh }.takeLast(400)
                limitsUntil = to
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                limitsRetryAt = System.currentTimeMillis() + 60_000 // offline or busy: try again in a minute
            }
        }
    }

    private fun reroute(from: LatLon) {
        val state = Trip.state.value
        val destination = state.destination ?: return
        val mode = state.route?.mode ?: return
        rerouteJob = scope.launch {
            try {
                val route = app.settings.load().let { app.planner.plan(from, destination, mode, it.avoidTolls, state.stops, preferMainRoads = it.preferMainRoads) }
                limitsUntil = -1.0
                offRoute.reset()
                turnBackShown = false
                Trip.state.update { st ->
                    // Keep what was already driven, joined to the new route at the spot where the reroute began.
                    val old = st.route
                    val along = st.progress?.alongMeters
                    val gone = if (old != null && along != null) Geo.slice(old.shape, old.cumulative, 0.0, along.coerceAtMost(old.cumulative.last())) else emptyList()
                    st.copy(route = route, rain = null, progress = null, message = "Rerouted", driven = st.driven + gone + listOfNotNull(st.position))
                }
                say("Route updated")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Trip.state.update { it.copy(message = "Off route. Reroute failed: ${e.message}") }
            }
        }
    }

    private fun startRainChecks() {
        rainJob = scope.launch {
            while (isActive) {
                val settings = app.settings.load()
                val state = Trip.state.value
                val route = state.route
                if (!settings.rainAlerts) {
                    delay(60_000)
                    continue
                }
                if (route == null || state.progress == null) {
                    delay(5_000)
                    continue
                }
                try {
                    val rain = app.weather.routeRain(route, state.progress.alongMeters)
                    Trip.state.update { it.copy(rain = rain) }
                    maybeAlert(route.mode, rain.samples.maxOfOrNull { it.level(rain.checkedAt) } ?: RainLevel.DRY, rain.summary)
                    checkWarnings(settings.states)
                    state.position?.let { here ->
                        runCatching { app.weather.local(here) }.getOrNull()?.let {
                            HazeAlert.check(app, it.value.overview.air, it.value.area, settings.hazeAlerts)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Trip.state.update { it.copy(message = "Rain check failed: ${e.message}") }
                }
                delay(settings.checkMinutes.coerceAtLeast(5) * 60_000L)
            }
        }
    }

    /** Announces each official MET Malaysia warning for the user's chosen states once. */
    private suspend fun checkWarnings(states: Set<String>) {
        val active = try {
            app.weather.warnings().value
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return
        }
        val fresh = WarningAlert.fresh(app, active, states)
        if (app.settings.load().warningAlerts) WarningAlert.notify(app, fresh)
        fresh.forEach { say("Weather warning. ${it.title}") }
    }

    private fun maybeAlert(mode: TravelMode, level: RainLevel, summary: String) {
        // Riders and walkers get wet, so they hear about light rain too.
        val threshold = if (mode == TravelMode.CAR) RainLevel.MODERATE else RainLevel.LIGHT
        if (level < threshold) {
            if (level == RainLevel.DRY) alertedLevel = RainLevel.DRY
            return
        }
        val nowMs = System.currentTimeMillis()
        if (level <= alertedLevel && nowMs - alertedAt < 20 * 60_000) return
        alertedLevel = level
        alertedAt = nowMs
        getSystemService(NotificationManager::class.java).notify(
            RAIN_ID,
            builder(RAIN, "Rain ahead", summary).setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build(),
        )
        say(summary)
    }

    private fun say(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_ADD, null, text.hashCode().toString())
    }

    private fun builder(channel: String, title: String, text: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )

    private fun tripNotification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TripService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return builder(TRIP, "To ${Trip.state.value.destinationName}", text)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(0, "Stop", stop).build()
    }

    private fun finish(message: String) {
        Trip.state.update { it.copy(active = false, progress = null, message = message) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        feed?.stop()
        rainJob?.cancel()
        scope.cancel()
        tts?.shutdown()
        wakeLock?.takeIf { it.isHeld }?.release()
        Trip.state.update { it.copy(active = false) }
        super.onDestroy()
    }

    companion object {
        private const val TRIP = "trip"
        private const val RAIN = "rain"
        private const val TRIP_ID = 1
        private const val RAIN_ID = 2
        private const val STOP = "com.personal.rainroute.STOP"

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TripService::class.java))

        fun stop(context: Context) {
            context.startService(Intent(context, TripService::class.java).setAction(STOP))
        }

        fun distanceText(meters: Double): String =
            if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000) else "${(meters / 10).toInt() * 10} m"
    }
}
