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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.personal.rainroute.App
import com.personal.rainroute.R
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.TrackMath
import com.personal.rainroute.core.TrackPoint
import com.personal.rainroute.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** What the screens show while a track is being recorded. */
data class RecState(
    val active: Boolean = false,
    val startMs: Long = 0L,
    val points: Int = 0,
    val distanceMeters: Double = 0.0,
    val speedKmh: Double? = null,
    /** The line drawn on the map. */
    val shape: List<LatLon> = emptyList(),
    val message: String? = null,
)

object Recorder {
    val state = MutableStateFlow(RecState())

    /**
     * Finishes a recording that was cut off (the phone died or the app was killed) as a normal saved track.
     * Returns the saved track's name, or null if there was nothing worth keeping.
     */
    fun recover(app: App): String? {
        if (state.value.active || !app.tracks.hasRecording()) return null
        return finish(app, "Recovered ")
    }

    internal fun finish(app: App, prefix: String = ""): String? {
        val points = app.tracks.recordingPoints()
        app.tracks.clearRecording()
        if (points.size < 2 || TrackMath.distance(points) < 20) return null
        return runCatching {
            app.tracks.save(prefix + app.tracks.defaultName(points.first().timeMs ?: System.currentTimeMillis()), points).name
        }.getOrNull()
    }
}

/** Records a GPS track with the screen off. Points are saved as they arrive, so a crash loses almost nothing. */
class TrackService : Service() {
    private val app get() = application as App
    private var feed: LocationFeed? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val shape = ArrayList<LatLon>()
    private var last: Location? = null
    private var distance = 0.0
    private var startMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Track recording", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            finish()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, ID, notification("Waiting for GPS"), type)
        if (feed != null) return START_NOT_STICKY

        Recorder.recover(app) // a leftover from an earlier crash becomes its own track first
        startMs = System.currentTimeMillis()
        Recorder.state.value = RecState(active = true, startMs = startMs)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rainroute:record")
            .apply { acquire(12 * 60 * 60 * 1000L) }
        feed = LocationFeed(this, ::onFix)
        if (feed?.start() != true) {
            Recorder.state.value = RecState(message = "Location permission or GPS is missing")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun onFix(location: Location) {
        if (location.hasAccuracy() && location.accuracy > MAX_ACCURACY_M) return
        val previous = last
        val here = LatLon(location.latitude, location.longitude)
        val speed = if (location.hasSpeed()) location.speed * 3.6 else null
        if (previous != null) {
            val step = Geo.distance(LatLon(previous.latitude, previous.longitude), here)
            if (step < MIN_STEP_M) {
                Recorder.state.update { it.copy(speedKmh = speed) }
                return
            }
            distance += step
        }
        last = location
        app.tracks.append(
            TrackPoint(here.lat, here.lon, if (location.hasAltitude()) location.altitude else null, location.time.takeIf { it > 0 } ?: System.currentTimeMillis()),
        )
        shape.add(here)
        Recorder.state.update { it.copy(points = shape.size, distanceMeters = distance, speedKmh = speed, shape = ArrayList(shape)) }
        getSystemService(NotificationManager::class.java)
            .notify(ID, notification("${TripService.distanceText(distance)} recorded"))
    }

    private fun finish() {
        feed?.stop()
        feed = null
        val name = Recorder.finish(app)
        Recorder.state.value = RecState(message = if (name != null) "Saved \"$name\"" else "Track too short to keep")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 3, Intent(this, TrackService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Recording track")
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).setOnlyAlertOnce(true).addAction(0, "Stop", stop).build()
    }

    override fun onDestroy() {
        feed?.stop()
        wakeLock?.takeIf { it.isHeld }?.release()
        // If the system stopped us, what was recorded stays on disk and is recovered at the next start.
        Recorder.state.update { it.copy(active = false) }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "track"
        private const val ID = 4
        private const val STOP = "com.personal.rainroute.STOP_RECORDING"
        private const val MAX_ACCURACY_M = 35f
        private const val MIN_STEP_M = 4.0

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, TrackService::class.java))

        fun stop(context: Context) {
            context.startService(Intent(context, TrackService::class.java).setAction(STOP))
        }
    }
}
