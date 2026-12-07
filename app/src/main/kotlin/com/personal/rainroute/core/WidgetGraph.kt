package com.personal.rainroute.core

/** Which 24 hour graph the home screen widget can show. */
enum class WidgetGraph(val label: String) {
    NONE("No graph"),
    TEMPERATURE("Temperature"),
    RAIN("Rain chance"),
    WIND("Wind and gusts"),
    AIR("Air quality"),
    UV("UV index"),
}

/** What the widget draws: one or two lines against hour labels. */
data class GraphSeries(
    val title: String,
    val unit: String,
    val values: List<Double?>,
    val second: List<Double?>?,
    val labels: List<String>,
    val min: Double?,
    val max: Double?,
)

object WidgetGraphs {
    /** Today's data (midnight to midnight) for [kind], or null when there is none to draw. */
    fun series(
        kind: WidgetGraph, o: Overview,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000,
        hourText: (Long) -> String = WeatherText::hour,
    ): GraphSeries? {
        if (kind == WidgetGraph.NONE) return null
        val start = Days.startOf(nowEpochSeconds)
        val hours = Days.hoursOn(o.allHours.ifEmpty { o.hours }, start)
        if (hours.size < 2) return null
        val labels = hours.map { hourText(it.time) }
        return when (kind) {
            WidgetGraph.NONE -> null
            WidgetGraph.TEMPERATURE -> GraphSeries(
                "Temperature, today", "°", hours.map { it.temperature.toDouble() }, hours.map { it.feelsLike?.toDouble() },
                labels, null, null,
            )
            WidgetGraph.RAIN -> GraphSeries(
                "Chance of rain, today", "%", hours.map { it.rainChance.toDouble() }, null, labels, 0.0, 100.0,
            )
            WidgetGraph.WIND -> GraphSeries(
                "Wind and gusts, today", " km/h", hours.map { it.windKmh?.toDouble() }, hours.map { it.gustKmh?.toDouble() },
                labels, 0.0, null,
            ).takeIf { s -> s.values.any { it != null } }
            WidgetGraph.UV -> GraphSeries(
                "UV index, today", "", hours.map { it.uvIndex }, null, labels, 0.0, null,
            ).takeIf { s -> s.values.any { it != null } }
            WidgetGraph.AIR -> o.air?.let { air -> Days.airOn(air.all.ifEmpty { air.hourly }, start) }?.takeIf { it.size >= 2 }?.let { air ->
                GraphSeries("Air quality (US AQI), today", "", air.map { it.aqi.toDouble() }, null, air.map { hourText(it.time) }, 0.0, null)
            }
        }
    }
}
