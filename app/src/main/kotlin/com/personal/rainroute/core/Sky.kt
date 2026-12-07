package com.personal.rainroute.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/** How hot it feels, from the NWS heat index equation. */
object Heat {
    /** Heat index in degrees Celsius, or null when it is too cool for the formula to mean anything. */
    fun index(celsius: Double, humidityPercent: Int): Double? {
        val t = celsius * 9 / 5 + 32
        if (t < 80.0) return null
        val r = humidityPercent.toDouble()
        val full = -42.379 + 2.04901523 * t + 10.14333127 * r - 0.22475541 * t * r - 0.00683783 * t.pow(2) -
            0.05481717 * r.pow(2) + 0.00122874 * t.pow(2) * r + 0.00085282 * t * r.pow(2) - 0.00000199 * t.pow(2) * r.pow(2)
        val f = when {
            r < 13 && t <= 112 -> full - ((13 - r) / 4) * kotlin.math.sqrt((17 - kotlin.math.abs(t - 95)) / 17)
            r > 85 && t <= 87 -> full + ((r - 85) / 10) * ((87 - t) / 5)
            else -> full
        }
        return (f - 32) * 5 / 9
    }

    fun label(index: Double): String = when {
        index < 27 -> "Comfortable"
        index < 32 -> "Caution"
        index < 41 -> "Extreme caution"
        index < 54 -> "Danger"
        else -> "Extreme danger"
    }
}

data class MoonPhase(val illumination: Double, val name: String, val ageDays: Double)

object Moon {
    private const val SYNODIC_DAYS = 29.530588853
    private const val NEW_MOON_JD = 2451550.1 // 2000-01-06 14:20 UTC

    fun at(epochSeconds: Long): MoonPhase {
        val jd = epochSeconds / 86400.0 + 2440587.5
        val age = (((jd - NEW_MOON_JD) % SYNODIC_DAYS) + SYNODIC_DAYS) % SYNODIC_DAYS
        val phase = age / SYNODIC_DAYS
        val name = when {
            phase < 0.0625 || phase >= 0.9375 -> "New moon"
            phase < 0.1875 -> "Waxing crescent"
            phase < 0.3125 -> "First quarter"
            phase < 0.4375 -> "Waxing gibbous"
            phase < 0.5625 -> "Full moon"
            phase < 0.6875 -> "Waning gibbous"
            phase < 0.8125 -> "Last quarter"
            else -> "Waning crescent"
        }
        return MoonPhase((1 - cos(2 * PI * phase)) / 2, name, age)
    }

    /** Epoch seconds of the next full moon (or new moon), found by stepping hourly for up to a month. */
    fun next(fromEpochSeconds: Long, full: Boolean): Long? {
        val target = if (full) SYNODIC_DAYS / 2 else 0.0
        fun signed(t: Long): Double = (((at(t).ageDays - target + SYNODIC_DAYS / 2) % SYNODIC_DAYS + SYNODIC_DAYS) % SYNODIC_DAYS) - SYNODIC_DAYS / 2
        var t = fromEpochSeconds
        repeat(32 * 24) {
            if (signed(t) < 0 && signed(t + 3600) >= 0) return t + 3600
            t += 3600
        }
        return null
    }
}

/** When to warn about haze: once per rise into unhealthy air (US AQI above 100), and again only if it gets worse. */
object Haze {
    const val UNHEALTHY_LEVEL = 2

    fun shouldAlert(level: Int, remembered: Int): Boolean = level >= UNHEALTHY_LEVEL && level > remembered

    /** Unhealthy levels are remembered; anything better resets, so the next rise alerts again. */
    fun nextRemembered(level: Int): Int = if (level < UNHEALTHY_LEVEL) 0 else level
}

object Sun {
    /** How far through the daylight the sun is, 0 at sunrise and 1 at sunset; null at night. */
    fun progress(sunrise: Long, sunset: Long, now: Long): Double? =
        if (sunset <= sunrise || now < sunrise || now > sunset) null else (now - sunrise).toDouble() / (sunset - sunrise)
}
