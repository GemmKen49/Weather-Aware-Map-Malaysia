package com.personal.rainroute.core

import org.json.JSONArray
import java.time.LocalDateTime
import java.time.ZoneOffset

enum class WarningKind(val label: String) { FLOOD("Flood"), HEAT("Heat"), RAIN("Rain and storms"), SEA("Wind and sea"), OTHER("Weather") }

data class Warning(val title: String, val text: String, val validFrom: Long?, val validTo: Long?) {
    /** Judged from the title first, since the body often mentions several hazards. */
    val kind: WarningKind get() = MetMalaysia.kindOf(title).takeIf { it != WarningKind.OTHER } ?: MetMalaysia.kindOf(text)

    val states: List<String> get() = MetMalaysia.statesIn("$title $text")

    /** Stable identity, so a warning is announced only once. */
    val key: String get() = "$title|${validTo ?: 0}|${text.hashCode()}"
}

data class DayForecast(
    val place: String,
    val date: String,
    val morning: String,
    val afternoon: String,
    val night: String,
    val minTemp: Int,
    val maxTemp: Int,
)

object MetMalaysia {
    const val WARNING_URL = "https://api.data.gov.my/weather/warning?limit=60&sort=-warning_issue__issued"
    const val FORECAST_URL = "https://api.data.gov.my/weather/forecast?contains=St@location__location_id&limit=200&sort=date"
    private val MALAYSIA = ZoneOffset.ofHours(8)

    val PENINSULA_STATES = listOf(
        "Perlis", "Kedah", "Pulau Pinang", "Perak", "Selangor", "Kuala Lumpur", "Putrajaya",
        "Negeri Sembilan", "Melaka", "Johor", "Pahang", "Terengganu", "Kelantan",
    )
    private val ALIASES = mapOf("Pulau Pinang" to listOf("Penang"), "Melaka" to listOf("Malacca"))

    fun kindOf(text: String): WarningKind {
        val t = text.lowercase()
        fun has(vararg words: String) = words.any { it in t }
        return when {
            has("flood", "banjir") -> WarningKind.FLOOD
            has("heat", "panas", "hot weather") -> WarningKind.HEAT
            has("rain", "hujan", "thunderstorm", "ribut") -> WarningKind.RAIN
            has("wind", "angin", "sea", "laut", "gelora", "wave", "ombak") -> WarningKind.SEA
            else -> WarningKind.OTHER
        }
    }

    fun statesIn(text: String): List<String> = PENINSULA_STATES.filter { state ->
        (listOf(state) + ALIASES[state].orEmpty()).any { text.contains(it, ignoreCase = true) }
    }

    fun relevant(warnings: List<Warning>, states: Set<String>): List<Warning> =
        warnings.filter { w -> w.states.any { it in states } }

    /**
     * The warnings for [states] that have not been announced yet, and the keys to remember afterwards. Only warnings
     * still active are remembered, so one that ends and later comes back is announced again.
     */
    fun unannounced(warnings: List<Warning>, states: Set<String>, announced: Set<String>): Pair<List<Warning>, Set<String>> {
        val current = relevant(warnings, states)
        val fresh = current.filter { it.key !in announced }.distinctBy { it.key }
        return fresh to current.map { it.key }.toSet()
    }

    fun parseTime(value: String): Long? =
        runCatching { LocalDateTime.parse(value.take(19)).toEpochSecond(MALAYSIA) }.getOrNull()

    /** Active warnings that name at least one Peninsular state. */
    fun parseWarnings(json: String, nowEpochSeconds: Long): List<Warning> {
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            fun text(key: String) = if (o.isNull(key)) "" else o.optString(key)
            val issue = o.optJSONObject("warning_issue")
            val title = text("heading_en").ifBlank {
                issue?.optString("title_en").orEmpty().ifBlank { issue?.optString("title_bm").orEmpty() }
            }
            Warning(
                title,
                text("text_en").ifBlank { text("text_bm") },
                parseTime(text("valid_from")),
                parseTime(text("valid_to")),
            )
        }.filter { (it.validTo == null || it.validTo >= nowEpochSeconds) && it.states.isNotEmpty() }
            .distinctBy { it.title to it.text }
    }

    fun parseForecast(json: String, today: String): List<DayForecast> {
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            DayForecast(
                o.getJSONObject("location").getString("location_name"),
                o.getString("date"),
                english(o.optString("morning_forecast")),
                english(o.optString("afternoon_forecast")),
                english(o.optString("night_forecast")),
                o.optInt("min_temp"),
                o.optInt("max_temp"),
            )
        }.filter { it.date >= today }.sortedWith(compareBy({ it.place }, { it.date }))
    }

    fun english(bm: String): String {
        val base = when {
            bm.startsWith("Tiada hujan") -> return "No rain"
            bm.startsWith("Berjerebu") -> return "Hazy"
            bm.startsWith("Ribut petir") -> "Thunderstorms"
            bm.startsWith("Hujan") -> "Rain"
            else -> return bm
        }
        val spread = when {
            bm.contains("satu dua tempat") -> "Isolated "
            bm.contains("beberapa tempat") -> "Scattered "
            else -> ""
        }
        val area = when {
            bm.contains("pantai") -> " (coast)"
            bm.contains("pedalaman") -> " (inland)"
            else -> ""
        }
        return if (spread.isEmpty()) base + area else spread + base.lowercase() + area
    }
}
