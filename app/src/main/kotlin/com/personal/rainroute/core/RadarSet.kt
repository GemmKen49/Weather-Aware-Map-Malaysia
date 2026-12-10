package com.personal.rainroute.core

import org.json.JSONObject
import kotlin.math.abs

/** One radar picture: [time] in epoch seconds, [forecast] true for the short nowcast after the present. */
data class RadarImage(val time: Long, val path: String, val forecast: Boolean)

/** The pictures RainViewer offers: about two hours of the past, then a short forecast when it has one. */
data class RadarSet(val host: String, val images: List<RadarImage>) {
    fun template(i: Int) = "$host${images[i].path}/256/{z}/{x}/{y}/2/1_0.png"

    /** The newest picture that is not a forecast. */
    val latest: Int get() = images.indexOfLast { !it.forecast }.coerceAtLeast(0)

    fun label(i: Int, nowEpochSeconds: Long): String {
        val image = images.getOrNull(i) ?: return ""
        val minutes = ((image.time - nowEpochSeconds) / 60).toInt()
        val text = when {
            abs(minutes) < 5 -> "Now"
            minutes < 0 -> "${duration(-minutes)} ago"
            else -> "in ${duration(minutes)}"
        }
        return if (image.forecast) "$text (forecast)" else text
    }

    private fun duration(minutes: Int) = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min".replace(" 0 min", "") else "$minutes min"

    companion object {
        fun parse(json: String): RadarSet? {
            val root = JSONObject(json)
            val radar = root.optJSONObject("radar") ?: return null
            val images = ArrayList<RadarImage>()
            for ((key, forecast) in listOf("past" to false, "nowcast" to true)) {
                val a = radar.optJSONArray(key) ?: continue
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    images.add(RadarImage(o.getLong("time"), o.getString("path"), forecast))
                }
            }
            if (images.none { !it.forecast }) return null
            return RadarSet(root.getString("host"), images.sortedBy { it.time })
        }
    }
}
