package com.personal.rainroute.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.personal.rainroute.App
import com.personal.rainroute.trip.HazeAlert
import com.personal.rainroute.R
import com.personal.rainroute.core.Geo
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
import kotlin.math.roundToInt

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
                if (fresh != null) {
                    draw(app, manager, ids, fresh)
                    HazeAlert.check(app, fresh.value.overview.air, fresh.value.area, app.settings.load().hazeAlerts)
                }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle?) {
        val app = context.applicationContext as App
        draw(app, manager, intArrayOf(id), app.weather.savedLocal())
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
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).takeIf { it > 0 } ?: 250
                val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180).takeIf { it > 0 } ?: 180
                manager.updateAppWidget(id, build(app, data, width, height))
            }
        }

        /** Shows more as the widget grows: days first, then wind and air, the rain outlook, and finally hours. */
        private fun build(app: App, data: Cached<LocalWeather>?, widthDp: Int, heightDp: Int): RemoteViews {
            val views = RemoteViews(app.packageName, R.layout.widget_weather)
            val open = Intent(app, MainActivity::class.java)
                .setAction(MainActivity.OPEN_WEATHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(app, 10, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            fun show(id: Int, visible: Boolean) = views.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

            val showDays = heightDp >= 90
            val showInfo = heightDp >= 130
            val showSoon = heightDp >= 170
            val showHours = heightDp >= 230
            val dayCount = ((widthDp - 28) / 62).coerceIn(3, 7)
            val hourCount = ((widthDp - 28) / 52).coerceIn(3, 6)
            views.setTextViewTextSize(R.id.widget_temp, TypedValue.COMPLEX_UNIT_SP, if (heightDp < 90) 28f else if (heightDp < 170) 36f else 46f)
            show(R.id.widget_days, showDays)
            show(R.id.widget_info, showInfo && data != null)
            show(R.id.widget_soon, showSoon && data != null)
            show(R.id.widget_hours, showHours && data != null)

            val dayIds = listOf(R.id.widget_day1, R.id.widget_day2, R.id.widget_day3, R.id.widget_day4, R.id.widget_day5, R.id.widget_day6, R.id.widget_day7)
            val hourIds = listOf(R.id.widget_hour1, R.id.widget_hour2, R.id.widget_hour3, R.id.widget_hour4, R.id.widget_hour5, R.id.widget_hour6)
            dayIds.forEachIndexed { i, id -> show(id, i < dayCount) }
            hourIds.forEachIndexed { i, id -> show(id, i < hourCount) }

            if (data == null) {
                views.setTextViewText(R.id.widget_place, "RainRoute weather")
                views.setTextViewText(R.id.widget_condition, "Tap to load")
                return views
            }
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
                if (warning != null) "Warning: ${warning.title}" else "Feels ${c.feelsLike}° · rain $rainSoon% next 6 h",
            )
            views.setTextViewText(
                R.id.widget_info,
                listOfNotNull(
                    "Wind ${c.windKmh} km/h" + (c.windFrom?.let { " from ${Geo.cardinal(it.toDouble())}" } ?: ""),
                    o.air?.let { "AQI ${it.aqi}" },
                    c.uvIndex?.let { "UV ${it.roundToInt()}" },
                ).joinToString(" · "),
            )
            views.setTextViewText(R.id.widget_soon, WeatherText.rainSoon(o, now))
            hourIds.forEachIndexed { i, id ->
                val h = o.hours.getOrNull(i)
                views.setTextViewText(
                    id,
                    if (h == null) "" else "${WeatherText.hour(h.time)}\n${WeatherText.icon(h.code)}\n${h.temperature}°\n${h.rainChance}%",
                )
            }
            dayIds.forEachIndexed { i, id ->
                val d = o.days.getOrNull(i)
                views.setTextViewText(
                    id,
                    if (d == null) "" else "${WeatherText.day(d.time, now)}\n${WeatherText.icon(d.code)}\n${d.max}° ${d.min}°",
                )
            }
            return views
        }
    }
}
