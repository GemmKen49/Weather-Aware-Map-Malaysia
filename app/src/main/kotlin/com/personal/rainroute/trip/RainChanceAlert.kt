package com.personal.rainroute.trip

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.personal.rainroute.R
import com.personal.rainroute.core.Overview
import com.personal.rainroute.core.RainChance
import com.personal.rainroute.core.WeatherText
import com.personal.rainroute.ui.MainActivity

/**
 * Tells the user when the chance of rain in the next three hours at the weather location reaches their limit.
 * It speaks once, and again only after the chance has dropped below the limit.
 */
object RainChanceAlert {
    private const val CHANNEL = "rainchance"
    private const val ID = 7301

    fun check(context: Context, overview: Overview, area: String, enabled: Boolean, threshold: Int) {
        if (!enabled) return
        val now = System.currentTimeMillis() / 1000
        val peak = RainChance.peak(overview, now) ?: return
        val prefs = context.getSharedPreferences("rainchance", Context.MODE_PRIVATE)
        val (notify, remember) = RainChance.decide(peak.rainChance, threshold, prefs.getBoolean("alerted", false))
        prefs.edit().putBoolean("alerted", remember).apply()
        if (!notify) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rain chance alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.OPEN_WEATHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val text = "$area: ${peak.rainChance}% chance of rain around ${WeatherText.hour(peak.time)}."
        manager.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Rain likely soon")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(context, 12, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .build(),
        )
    }
}
