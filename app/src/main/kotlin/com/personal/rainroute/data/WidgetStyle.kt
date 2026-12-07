package com.personal.rainroute.data

import android.content.Context
import androidx.annotation.DrawableRes
import com.personal.rainroute.R
import com.personal.rainroute.core.WidgetGraph

/** Colour schemes for the home screen widget. Colours are ARGB; [top] and [bottom] draw the preview in Settings. */
enum class WidgetTheme(
    val label: String,
    @DrawableRes val background: Int,
    val text: Long,
    val subText: Long,
    val top: Long,
    val bottom: Long,
) {
    TEAL("Teal", R.drawable.widget_background, 0xFFFFFFFF, 0xFFE0F2F1, 0xFF006064, 0xFF00363A),
    NIGHT("Night", R.drawable.widget_bg_night, 0xFFFFFFFF, 0xFFC5CAE9, 0xFF1A237E, 0xFF0D1240),
    SUNSET("Sunset", R.drawable.widget_bg_sunset, 0xFFFFFFFF, 0xFFFFE0B2, 0xFFE65100, 0xFF8E2A12),
    FOREST("Forest", R.drawable.widget_bg_forest, 0xFFFFFFFF, 0xFFDCEDC8, 0xFF2E7D32, 0xFF12401A),
    LIGHT("Light", R.drawable.widget_bg_light, 0xFF1B2B2C, 0xFF455A5C, 0xFFF4FAFA, 0xFFDCEBEB),
    GLASS("Glass", R.drawable.widget_bg_glass, 0xFFFFFFFF, 0xFFE0E0E0, 0xB3202428, 0xB3202428),
}

enum class WidgetTextSize(val label: String, val factor: Float) {
    SMALL("Small", 0.85f), NORMAL("Normal", 1f), LARGE("Large", 1.2f),
}

data class WidgetStyle(
    val theme: WidgetTheme = WidgetTheme.TEAL,
    val textSize: WidgetTextSize = WidgetTextSize.NORMAL,
    val showPlace: Boolean = true,
    val showWind: Boolean = true,
    val showAir: Boolean = true,
    val showUv: Boolean = true,
    val showOutlook: Boolean = true,
    val showHours: Boolean = true,
    val showDays: Boolean = true,
    /** Humidity, pressure and visibility, when the widget is tall enough. */
    val showExtra: Boolean = true,
    val graph: WidgetGraph = WidgetGraph.TEMPERATURE,
    /** Most days the widget may show when it is wide enough, 3 to 7. */
    val maxDays: Int = 7,
)

class WidgetStyleStore(context: Context) {
    private val prefs = context.getSharedPreferences("widget_style", Context.MODE_PRIVATE)

    fun load(): WidgetStyle {
        val d = WidgetStyle()
        return WidgetStyle(
            theme = WidgetTheme.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: d.theme,
            textSize = WidgetTextSize.entries.firstOrNull { it.name == prefs.getString("textSize", null) } ?: d.textSize,
            showPlace = prefs.getBoolean("showPlace", d.showPlace),
            showWind = prefs.getBoolean("showWind", d.showWind),
            showAir = prefs.getBoolean("showAir", d.showAir),
            showUv = prefs.getBoolean("showUv", d.showUv),
            showOutlook = prefs.getBoolean("showOutlook", d.showOutlook),
            showHours = prefs.getBoolean("showHours", d.showHours),
            showDays = prefs.getBoolean("showDays", d.showDays),
            showExtra = prefs.getBoolean("showExtra", d.showExtra),
            graph = WidgetGraph.entries.firstOrNull { it.name == prefs.getString("graph", null) } ?: d.graph,
            maxDays = prefs.getInt("maxDays", d.maxDays).coerceIn(3, 7),
        )
    }

    fun save(s: WidgetStyle) {
        prefs.edit()
            .putString("theme", s.theme.name)
            .putString("textSize", s.textSize.name)
            .putBoolean("showPlace", s.showPlace)
            .putBoolean("showWind", s.showWind)
            .putBoolean("showAir", s.showAir)
            .putBoolean("showUv", s.showUv)
            .putBoolean("showOutlook", s.showOutlook)
            .putBoolean("showHours", s.showHours)
            .putBoolean("showDays", s.showDays)
            .putBoolean("showExtra", s.showExtra)
            .putString("graph", s.graph.name)
            .putInt("maxDays", s.maxDays.coerceIn(3, 7))
            .apply()
    }
}
