package com.personal.rainroute.trip

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.personal.rainroute.R
import com.personal.rainroute.core.AirQuality
import com.personal.rainroute.core.Haze
import com.personal.rainroute.ui.MainActivity

/**
 * Tells the user when the air quality gets unhealthy (US AQI above 100). It speaks once per rise:
 * a worse level alerts again, and it resets when the air drops back to moderate or better.
 */
object HazeAlert {
    private const val CHANNEL = "haze"
    private const val ID = 7300

    fun check(context: Context, air: AirQuality?, area: String, enabled: Boolean) {
        if (!enabled || air == null) return
        val prefs = context.getSharedPreferences("haze", Context.MODE_PRIVATE)
        val remembered = prefs.getInt("level", 0)
        val alert = Haze.shouldAlert(air.level, remembered)
        prefs.edit().putInt("level", Haze.nextRemembered(air.level)).apply()
        if (!alert) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Haze alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.OPEN_WEATHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val text = "$area: air quality ${air.aqi} (${air.label}). ${air.advice}"
        manager.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Air quality alert")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, 11, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .build(),
        )
    }
}
