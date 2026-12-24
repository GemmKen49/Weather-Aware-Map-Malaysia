package com.personal.rainroute.trip

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.personal.rainroute.R
import com.personal.rainroute.core.MetMalaysia
import com.personal.rainroute.core.Warning
import com.personal.rainroute.ui.MainActivity

/**
 * Official MET Malaysia warnings for the user's chosen states. Each warning is announced once, whether it turns up
 * during a trip or in the hourly background refresh, because the announced keys are kept on disk.
 */
object WarningAlert {
    private const val CHANNEL = "met"
    private const val ID = 7400

    /** The warnings not announced before. Remembers them, so asking again returns only newer ones. */
    @Synchronized
    fun fresh(context: Context, warnings: List<Warning>, states: Set<String>): List<Warning> {
        val prefs = context.getSharedPreferences("met_warnings", Context.MODE_PRIVATE)
        val (fresh, remembered) = MetMalaysia.unannounced(warnings, states, prefs.getStringSet("keys", emptySet()).orEmpty())
        prefs.edit().putStringSet("keys", remembered).apply()
        return fresh
    }

    fun notify(context: Context, warnings: List<Warning>) {
        if (warnings.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "MET Malaysia warnings", NotificationManager.IMPORTANCE_HIGH))
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.OPEN_WEATHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(context, 12, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        warnings.forEach { w ->
            val text = listOf(w.states.joinToString(", "), w.text.take(200)).filter { it.isNotBlank() }.joinToString("\n")
            manager.notify(
                ID + (w.key.hashCode() and 0xFFFF),
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(w.title)
                    .setContentText(w.states.joinToString(", "))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(tap)
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }
}
