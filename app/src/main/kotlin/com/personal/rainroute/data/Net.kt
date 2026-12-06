package com.personal.rainroute.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

object Net {
    /** Bytes received by the app's own requests in this session (map radar tiles are not included). */
    val received = AtomicLong()
    private const val MAX_BYTES = 4 * 1024 * 1024
    const val USER_AGENT = "RainRoute/1.0 (personal project)"

    fun bytes(url: String): ByteArray {
        require(url.startsWith("https://")) { "Only HTTPS is allowed" }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", USER_AGENT)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val data = c.inputStream.use { it.readBounded(MAX_BYTES) }
            received.addAndGet(data.size.toLong())
            return data
        } finally {
            c.disconnect()
        }
    }

    fun text(url: String): String = String(bytes(url), Charsets.UTF_8)

    fun java.io.InputStream.readBounded(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
