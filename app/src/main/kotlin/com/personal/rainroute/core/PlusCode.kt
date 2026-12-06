package com.personal.rainroute.core

import kotlin.math.floor
import kotlin.math.pow

/** Open Location Code ("plus code") decoding, including short codes resolved near a reference. */
object PlusCode {
    private const val ALPHABET = "23456789CFGHJMPQRVWX"
    private val PATTERN = Regex("(?<![0-9A-Z+])([$ALPHABET]{4,8}\\+[$ALPHABET]{2,3})(?![0-9A-Z+])", RegexOption.IGNORE_CASE)

    fun find(text: String): String? =
        PATTERN.findAll(text).map { it.groupValues[1].uppercase() }
            .firstOrNull { it.indexOf('+').let { plus -> plus % 2 == 0 } }

    fun decode(code: String, reference: LatLon): LatLon? {
        val clean = code.uppercase()
        val plus = clean.indexOf('+')
        if (plus !in 2..8 || plus % 2 != 0) return null
        if (plus == 8) return decodeFull(clean)
        val missing = 8 - plus
        val prefix = encodePairs(reference).substring(0, missing)
        val candidate = decodeFull(prefix + clean) ?: return null
        val resolution = 20.0.pow(2 - missing / 2)
        val half = resolution / 2
        var lat = candidate.lat
        var lon = candidate.lon
        if (reference.lat + half < lat) lat -= resolution else if (reference.lat - half > lat) lat += resolution
        if (reference.lon + half < lon) lon -= resolution else if (reference.lon - half > lon) lon += resolution
        return LatLon(lat, lon)
    }

    private fun encodePairs(p: LatLon): String {
        var lat = p.lat + 90.0
        var lon = p.lon + 180.0
        var res = 20.0
        val out = StringBuilder()
        repeat(4) {
            val a = floor(lat / res).toInt().coerceIn(0, 19)
            val b = floor(lon / res).toInt().coerceIn(0, 19)
            out.append(ALPHABET[a]).append(ALPHABET[b])
            lat -= a * res
            lon -= b * res
            res /= 20.0
        }
        return out.toString()
    }

    private fun decodeFull(code: String): LatLon? {
        val digits = code.replace("+", "")
        if (digits.length < 10) return null
        val values = digits.map { ALPHABET.indexOf(it) }
        if (values.any { it < 0 }) return null
        var lat = -90.0
        var lon = -180.0
        var latRes = 20.0
        var lonRes = 20.0
        for (i in 0 until 5) {
            if (i > 0) { latRes /= 20.0; lonRes /= 20.0 }
            lat += values[2 * i] * latRes
            lon += values[2 * i + 1] * lonRes
        }
        for (i in 10 until digits.length) {
            latRes /= 5.0
            lonRes /= 4.0
            lat += (values[i] / 4) * latRes
            lon += (values[i] % 4) * lonRes
        }
        return LatLon(lat + latRes / 2, lon + lonRes / 2)
    }
}
