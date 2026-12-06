package com.personal.rainroute.data

import com.personal.rainroute.core.LatLon
import com.personal.rainroute.core.LinkParser
import com.personal.rainroute.core.ParseResult
import com.personal.rainroute.core.ParsedLocation
import com.personal.rainroute.data.Net.readBounded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Expands Google Maps short links. Called only when the text itself holds no coordinates. */
object LinkResolver {
    private val BODY_PIN = Regex("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)")
    private val BODY_CENTER = Regex("center=(-?\\d+\\.\\d+)(?:%2C|,)(-?\\d+\\.\\d+)")

    suspend fun expand(link: String, label: String?, reference: LatLon): ParsedLocation? = withContext(Dispatchers.IO) {
        var url = link
        repeat(6) {
            if (!LinkParser.isExpandable(url)) return@withContext null
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 10_000
                c.readTimeout = 15_000
                c.setRequestProperty("User-Agent", Net.USER_AGENT)
                val code = c.responseCode
                if (code in 300..399) {
                    val next = c.getHeaderField("Location") ?: return@withContext null
                    url = URI(url).resolve(next).toString()
                    val parsed = LinkParser.parse(url, reference)
                    if (parsed is ParseResult.Found) {
                        return@withContext parsed.location.copy(label = parsed.location.label ?: label)
                    }
                } else if (code == 200) {
                    val body = c.inputStream.use { it.readBounded(1_500_000) }
                    Net.received.addAndGet(body.size.toLong())
                    val html = String(body, Charsets.UTF_8)
                    val m = BODY_PIN.find(html) ?: BODY_CENTER.find(html) ?: return@withContext null
                    val point = LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
                    // Scraped from the page, so the user is asked to check it on the map.
                    return@withContext if (point.isValid) ParsedLocation(point, label, approximate = true) else null
                } else {
                    return@withContext null
                }
            } finally {
                c.disconnect()
            }
        }
        null
    }
}
