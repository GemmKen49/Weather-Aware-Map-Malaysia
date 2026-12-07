package com.personal.rainroute.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.personal.rainroute.App
import com.personal.rainroute.trip.HazeAlert
import com.personal.rainroute.trip.RainChanceAlert
import com.personal.rainroute.R
import com.personal.rainroute.core.Geo
import com.personal.rainroute.core.WidgetGraph
import com.personal.rainroute.core.WidgetGraphs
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
                    if (!fresh.stale) app.settings.load().let { s -> RainChanceAlert.check(app, fresh.value.overview, fresh.value.area, s.rainChanceAlerts, s.rainChanceThreshold) }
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
                // The launcher reports a size for each orientation. Held upright, the widget is as narrow as its minimum
                // width and as tall as its maximum height; sideways it is the other way round.
                val portrait = app.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                fun size(key: String, fallbackKey: String, fallback: Int) =
                    options.getInt(key, 0).takeIf { it > 0 } ?: options.getInt(fallbackKey, 0).takeIf { it > 0 } ?: fallback
                val width = if (portrait) size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250)
                else size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                val height = if (portrait) size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
                else size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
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

            val style = app.widgetStyle.load()
            val infoParts = listOfNotNull("wind".takeIf { style.showWind }, "air".takeIf { style.showAir }, "uv".takeIf { style.showUv })
            val showDays = heightDp >= 90 && style.showDays
            val showInfo = heightDp >= 130 && infoParts.isNotEmpty()
            val showSoon = heightDp >= 170 && style.showOutlook
            val showHours = heightDp >= 230 && style.showHours
            val showExtra = heightDp >= 200 && style.showExtra
            val showGraph = heightDp >= 300 && style.graph != WidgetGraph.NONE
            // A very tall widget gets roomier text and spacing instead of empty space.
            val roomy = when {
                heightDp >= 560 -> 1.3f
                heightDp >= 420 -> 1.15f
                else -> 1f
            }
            val dayCount = ((widthDp - 28) / 62).coerceIn(3, style.maxDays)
            val hourCount = ((widthDp - 28) / 52).coerceIn(3, 6)
            val theme = style.theme
            views.setInt(R.id.widget_root, "setBackgroundResource", theme.background)
            val scale = style.textSize.factor * roomy
            val tempSize = if (heightDp < 90) 28f else if (heightDp < 170) 36f else 46f
            // Main text uses the theme's text colour and the small print its softer one.
            listOf(
                R.id.widget_temp to tempSize, R.id.widget_icon to 28f, R.id.widget_condition to 15f, R.id.widget_soon to 13f,
            ).forEach { (id, size) ->
                views.setTextColor(id, theme.text.toInt())
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size * scale)
            }
            listOf(R.id.widget_place to 12f, R.id.widget_detail to 12f, R.id.widget_info to 12f, R.id.widget_extra to 12f).forEach { (id, size) ->
                views.setTextColor(id, theme.subText.toInt())
                views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, size * scale)
            }
            (listOf(R.id.widget_day1, R.id.widget_day2, R.id.widget_day3, R.id.widget_day4, R.id.widget_day5, R.id.widget_day6, R.id.widget_day7) +
                listOf(R.id.widget_hour1, R.id.widget_hour2, R.id.widget_hour3, R.id.widget_hour4, R.id.widget_hour5, R.id.widget_hour6)).forEach {
                views.setTextColor(it, theme.text.toInt())
                views.setTextViewTextSize(it, TypedValue.COMPLEX_UNIT_SP, 12f * scale)
            }
            show(R.id.widget_place, style.showPlace)
            show(R.id.widget_days, showDays)
            show(R.id.widget_info, showInfo && data != null)
            show(R.id.widget_extra, showExtra && data != null)
            show(R.id.widget_graph, false)
            show(R.id.widget_soon, showSoon && data != null)
            // Spare height is shared between the sections that are showing, instead of piling up above and below them.
            show(R.id.spacer_info, showInfo && data != null)
            show(R.id.spacer_extra, showExtra && data != null)
            show(R.id.spacer_soon, showSoon && data != null)
            show(R.id.spacer_hours, showHours && data != null)
            show(R.id.spacer_graph, false)
            show(R.id.spacer_days, showDays)
            show(R.id.spacer_bottom, data != null)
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
                    ("Wind ${c.windKmh} km/h" + (c.windFrom?.let { " from ${Geo.cardinal(it.toDouble())}" } ?: "")).takeIf { style.showWind },
                    o.air?.let { "AQI ${it.aqi}" }.takeIf { style.showAir },
                    c.uvIndex?.let { "UV ${it.roundToInt()}" }.takeIf { style.showUv },
                ).joinToString(" · "),
            )
            views.setTextViewText(
                R.id.widget_extra,
                listOfNotNull(
                    c.humidity.let { "Humidity $it%" },
                    c.pressureHpa?.let { "$it hPa" },
                    c.visibilityKm?.let { "Visibility ${if (it >= 10) it.toInt().toString() else "%.1f".format(it)} km" },
                    c.cloudPercent?.let { "Cloud $it%" },
                ).joinToString(" · "),
            )
            if (showGraph) {
                val series = WidgetGraphs.series(style.graph, o)
                if (series != null) {
                    val density = app.resources.displayMetrics.density
                    // Keep the picture modest: RemoteViews bitmaps count against a size limit.
                    val widthPx = ((widthDp - 28) * density).toInt().coerceIn(200, 900)
                    // Taller widgets get a taller graph, so there is less spare space left to spread out.
                    val heightPx = (((heightDp - 300) / 2 + 100).coerceIn(100, 300) * density).toInt()
                    val bitmap = WidgetGraphBitmap.draw(series, widthPx, heightPx, density, scale, theme.text.toInt(), theme.subText.toInt())
                    views.setImageViewBitmap(R.id.widget_graph, bitmap)
                    show(R.id.widget_graph, true)
                    show(R.id.spacer_graph, true)
                }
            }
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
