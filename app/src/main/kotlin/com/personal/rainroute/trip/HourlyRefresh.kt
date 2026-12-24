package com.personal.rainroute.trip

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.personal.rainroute.App
import com.personal.rainroute.core.HourSchedule
import com.personal.rainroute.widget.WeatherWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Refreshes the weather in the background on the hour: 0:00, 1:00, 2:00 and so on. Each refresh also updates the widget,
 * tells the home screen app (through the content provider) and checks the alerts.
 *
 * Without internet the refresh simply fails and the next one an hour later tries again. After the phone restarts the missed
 * hours are skipped: one refresh a few minutes after boot, then back to the hour.
 *
 * Exact alarms need "Alarms & reminders" to be allowed for RainRoute in the phone's settings (Android 12 and newer, off by
 * default on newer versions). Without it the alarm is inexact and can come a few minutes late.
 */
object HourlyRefresh {
    const val ACTION_HOUR = "com.personal.rainroute.HOURLY_REFRESH"
    const val ACTION_BOOT = "com.personal.rainroute.BOOT_REFRESH"
    private const val CODE_HOUR = 41
    private const val CODE_BOOT = 42

    private fun pending(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        context, code,
        Intent(context, HourlyRefreshReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun set(context: Context, atMs: Long, intent: PendingIntent) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        } catch (e: SecurityException) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, intent)
        }
    }

    /** Sets the next on-the-hour alarm. Calling it again just moves the same alarm, so it is safe at every app start. */
    fun schedule(context: Context, nowMs: Long = System.currentTimeMillis()) {
        set(context, HourSchedule.nextHour(nowMs), pending(context, ACTION_HOUR, CODE_HOUR))
    }

    /** After boot: the on-the-hour alarm, plus one refresh a few minutes from now. */
    fun scheduleAfterBoot(context: Context, nowMs: Long = System.currentTimeMillis()) {
        schedule(context, nowMs)
        set(context, HourSchedule.afterBoot(nowMs), pending(context, ACTION_BOOT, CODE_BOOT))
    }

    /** One refresh. Only for people who have used the weather (so nothing is fetched for a place never chosen). */
    suspend fun run(app: App, force: Boolean) {
        if (app.weather.savedLocal() == null) return
        val warnings = runCatching { app.weather.warnings(force) }.getOrNull()?.value
        val s = app.settings.load()
        if (warnings != null && s.warningAlerts) WarningAlert.notify(app, WarningAlert.fresh(app, warnings, s.states))
        val fresh = runCatching {
            app.weather.local(app.memory.weatherPoint(), force = force, label = app.memory.weatherSpot()?.name)
        }.getOrNull() ?: return
        WeatherWidget.refreshAll(app)
        HazeAlert.check(app, fresh.value.overview.air, fresh.value.area, s.hazeAlerts)
        // A saved copy kept because there was no internet is old news, so only fresh forecasts can alert.
        if (!fresh.stale) RainChanceAlert.check(app, fresh.value.overview, fresh.value.area, s.rainChanceAlerts, s.rainChanceThreshold)
    }
}

class HourlyRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val action = intent.action
        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> HourlyRefresh.scheduleAfterBoot(app)
            Intent.ACTION_MY_PACKAGE_REPLACED -> HourlyRefresh.schedule(app)
            HourlyRefresh.ACTION_HOUR, HourlyRefresh.ACTION_BOOT -> {
                // Line up the next hour first, so a failure below never breaks the chain.
                if (action == HourlyRefresh.ACTION_HOUR) HourlyRefresh.schedule(app)
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        // Receivers must finish quickly; a slow connection is retried at the next hour.
                        withTimeoutOrNull(9_000) { HourlyRefresh.run(app, force = action == HourlyRefresh.ACTION_HOUR) }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
