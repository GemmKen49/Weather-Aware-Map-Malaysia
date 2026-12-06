package com.personal.rainroute.core

import java.net.URLDecoder

data class ParsedLocation(val point: LatLon, val label: String?, val approximate: Boolean = false)

sealed interface ParseResult {
    data class Found(val location: ParsedLocation) : ParseResult
    /** A short link that must be expanded over the network. */
    data class NeedsNetwork(val url: String) : ParseResult
    data object NotFound : ParseResult
}

object LinkParser {
    private const val NUM = "([-+]?\\d{1,3}(?:\\.\\d+)?)"
    private const val DEC = "([-+]?\\d{1,3}\\.\\d+)"
    private val KUALA_LUMPUR = LatLon(3.139, 101.6869)

    private val PIN = Regex("!3d$DEC!4d$DEC")
    private val GEO = Regex("geo:$NUM,$NUM", RegexOption.IGNORE_CASE)
    private val PARAM = Regex("[?&](?:q|query|ll|destination|daddr|center)=(?:loc:)?$NUM,\\s*$NUM")
    private val PATH = Regex("/(?:search|place|dir)/$DEC,\\s*\\+?$DEC")
    private val OSM_MARK = Regex("[?&]mlat=$DEC&mlon=$DEC")
    private val OSM_VIEW = Regex("#map=\\d+/$DEC/$DEC")
    private val VIEW = Regex("/@$DEC,$DEC")
    private val PLAIN = Regex("(?<![\\d.])$DEC\\s*[,;]\\s*$DEC(?![\\d.])")
    private val DMS = Regex(
        "(\\d{1,2})°\\s*(\\d{1,2})['′]\\s*(\\d{1,2}(?:\\.\\d+)?)[\"″]\\s*([NS])[,\\s]+" +
            "(\\d{1,3})°\\s*(\\d{1,2})['′]\\s*(\\d{1,2}(?:\\.\\d+)?)[\"″]\\s*([EW])",
    )
    private val URL = Regex("https?://\\S+")
    private val PLACE_NAME = Regex("/place/([^/@?]+)")
    private val GEO_LABEL = Regex("\\(([^)]+)\\)\\s*$")

    fun parse(input: String, reference: LatLon = KUALA_LUMPUR): ParseResult {
        val raw = input.trim()
        if (raw.isEmpty()) return ParseResult.NotFound
        val text = decode(raw)
        val label = labelOf(raw, text)

        fun found(p: LatLon?, approximate: Boolean = false): ParseResult? =
            p?.takeIf { it.isValid && !(it.lat == 0.0 && it.lon == 0.0) }
                ?.let { ParseResult.Found(ParsedLocation(it, label, approximate)) }

        fun match(regex: Regex): LatLon? = regex.findAll(text)
            .mapNotNull { m -> pair(m.groupValues[1], m.groupValues[2]) }
            .firstOrNull { it.isValid && !(it.lat == 0.0 && it.lon == 0.0) }

        // Ordered from the most precise (the pin itself) to the least (the camera position).
        found(match(PIN))?.let { return it }
        found(match(PARAM))?.let { return it }
        found(match(GEO))?.let { return it }
        found(match(PATH))?.let { return it }
        found(match(OSM_MARK))?.let { return it }
        DMS.find(text)?.let { m -> found(dms(m.groupValues))?.let { return it } }
        found(match(VIEW), approximate = true)?.let { return it }
        found(match(OSM_VIEW), approximate = true)?.let { return it }
        if (!URL.containsMatchIn(text)) found(match(PLAIN))?.let { return it }
        PlusCode.find(text)?.let { code -> found(PlusCode.decode(code, reference))?.let { return it } }

        val link = URL.find(raw)?.value
        if (link != null && isExpandable(link)) return ParseResult.NeedsNetwork(link)
        return ParseResult.NotFound
    }

    /** Only Google Maps hosts are ever contacted. */
    fun isExpandable(url: String): Boolean {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "maps.app.goo.gl" || host == "goo.gl" || host == "g.co" ||
            Regex("(?:[a-z]+\\.)?google\\.com(?:\\.my)?").matches(host)
    }

    private fun pair(a: String, b: String): LatLon? {
        val lat = a.toDoubleOrNull() ?: return null
        val lon = b.toDoubleOrNull() ?: return null
        return LatLon(lat, lon)
    }

    private fun dms(g: List<String>): LatLon {
        fun value(d: String, m: String, s: String) = d.toDouble() + m.toDouble() / 60 + s.toDouble() / 3600
        val lat = value(g[1], g[2], g[3]) * if (g[4] == "S") -1 else 1
        val lon = value(g[5], g[6], g[7]) * if (g[8] == "W") -1 else 1
        return LatLon(lat, lon)
    }

    private fun decode(s: String): String = runCatching {
        // Keep literal '+' characters: they are meaningful in plus codes.
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(s)

    private fun labelOf(raw: String, text: String): String? {
        PLACE_NAME.find(raw)?.let { m ->
            val name = runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()
            if (name != null && !name.contains('°') && !PLAIN.containsMatchIn(name)) return name
        }
        if (text.startsWith("geo:", ignoreCase = true)) {
            GEO_LABEL.find(text)?.let { return it.groupValues[1].replace('+', ' ') }
        }
        // Shared messages often put the place name on the lines before the link.
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val first = lines.firstOrNull() ?: return null
        return first.takeIf {
            lines.size > 1 && !it.contains("://") && !it.startsWith("geo:") && !PLAIN.containsMatchIn(it)
        }?.take(80)
    }
}
