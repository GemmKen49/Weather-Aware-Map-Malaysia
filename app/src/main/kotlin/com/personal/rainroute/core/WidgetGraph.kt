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
    /** The data for [kind], or null when there is none to draw (no graph chosen, or no air quality saved yet). */
    fun series(kind: WidgetGraph, o: Overview, hourText: (Long) -> String = WeatherText::hour): GraphSeries? {
        val hours = o.hours.take(24)
        if (kind == WidgetGraph.NONE || hours.size < 2) return null
        val labels = hours.map { hourText(it.time) }
        return when (kind) {
            WidgetGraph.NONE -> null
            WidgetGraph.TEMPERATURE -> GraphSeries(
                "Temperature, next 24 h", "°", hours.map { it.temperature.toDouble() }, hours.map { it.feelsLike?.toDouble() },
                labels, null, null,
            )
            WidgetGraph.RAIN -> GraphSeries(
                "Chance of rain, next 24 h", "%", hours.map { it.rainChance.toDouble() }, null, labels, 0.0, 100.0,
            )
            WidgetGraph.WIND -> GraphSeries(
                "Wind and gusts, next 24 h", " km/h", hours.map { it.windKmh?.toDouble() }, hours.map { it.gustKmh?.toDouble() },
                labels, 0.0, null,
            ).takeIf { s -> s.values.any { it != null } }
            WidgetGraph.UV -> GraphSeries(
                "UV index, next 24 h", "", hours.map { it.uvIndex }, null, labels, 0.0, null,
            ).takeIf { s -> s.values.any { it != null } }
            WidgetGraph.AIR -> o.air?.hourly?.take(24)?.takeIf { it.size >= 2 }?.let { air ->
                GraphSeries("Air quality (US AQI), next 24 h", "", air.map { it.aqi.toDouble() }, null, air.map { hourText(it.time) }, 0.0, null)
            }
        }
    }
}
