package com.personal.rainroute.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.personal.rainroute.App
import com.personal.rainroute.R
import com.personal.rainroute.core.WeatherText
import com.personal.rainroute.data.Cached
import com.personal.rainroute.data.LocalWeather
import com.personal.rainroute.ui.MainActivity
import com.personal.rainroute.ui.clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Home screen weather. Refreshes about hourly, using the last position the app saw. */
class WeatherWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as App
        draw(app, manager, ids, app.weather.savedLocal())
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val fetch = scope.async {
                    runCatching { app.weather.warnings() }
                    runCatching { app.weather.local(app.memory.weatherPoint(), label = app.memory.weatherSpot()?.name) }.getOrNull()
                }
                // Broadcasts must finish quickly; a slow connection is retried at the next update.
                val fresh = withTimeoutOrNull(8_000) { fetch.await() }
                if (fresh != null) draw(app, manager, ids, fresh)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Redraws every placed widget from the saved data, without going online. */
        fun refreshAll(context: Context) {
            val app = context.applicationContext as App
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, WeatherWidget::class.java))
            if (ids.isNotEmpty()) draw(app, manager, ids, app.weather.savedLocal())
        }

        private fun draw(app: App, manager: AppWidgetManager, ids: IntArray, data: Cached<LocalWeather>?) {
            val views = RemoteViews(app.packageName, R.layout.widget_weather)
            val open = Intent(app, MainActivity::class.java)
                .setAction(MainActivity.OPEN_WEATHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(app, 10, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            val dayViews = listOf(R.id.widget_day1, R.id.widget_day2, R.id.widget_day3, R.id.widget_day4)
            if (data == null) {
                views.setTextViewText(R.id.widget_place, "RainRoute weather")
                views.setTextViewText(R.id.widget_condition, "Tap to load")
            } else {
                val now = System.currentTimeMillis() / 1000
                val o = data.value.overview
                val c = o.current
                val states = app.settings.load().states
                val warning = app.weather.savedWarnings().firstOrNull { w -> w.states.any { it in states } }
                val rainSoon = o.hours.take(6).maxOfOrNull { it.rainChance } ?: 0
                views.setTextViewText(R.id.widget_place, "${data.value.area} · ${clock(data.fetchedAt)}")
                views.setTextViewText(R.id.widget_icon, WeatherText.icon(c.code, c.isDay))
                views.setTextViewText(R.id.widget_temp, "${c.temperature}°")
                views.setTextViewText(R.id.widget_condition, WeatherText.label(c.code))
                views.setTextViewText(
                    R.id.widget_detail,
                    if (warning != null) "⚠️ ${warning.title}" else "Feels ${c.feelsLike}° · rain $rainSoon% next 6 h",
                )
                dayViews.forEachIndexed { i, id ->
                    val d = o.days.getOrNull(i)
                    views.setTextViewText(
                        id,
                        if (d == null) "" else "${WeatherText.day(d.time, now)}\n${WeatherText.icon(d.code)}\n${d.max}° ${d.min}°",
                    )
                }
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
