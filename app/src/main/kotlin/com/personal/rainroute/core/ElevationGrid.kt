package com.personal.rainroute.core

import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Heights from an offline file built by the "Build offline elevation data" workflow (SRTM, one tile per degree).
 *
 * File layout, all numbers big-endian: the 6 bytes `RRDEM1`, int32 tile count, int32 samples per tile side, then per
 * tile int16 latitude and int16 longitude of its south-west corner, int32 offset and int32 length of its data. A tile is
 * zlib-compressed int16 heights, north row first, each row stored as differences from the sample to its left.
 * A height of -32768 means "no data".
 */
class ElevationGrid private constructor(
    private val file: File,
    private val samples: Int,
    private val index: Map<Long, Pair<Long, Int>>,
) {
    private val cache = object : LinkedHashMap<Long, ShortArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ShortArray>) = size > 4
    }

    /** Height in metres above sea level at a point, or null when the file has no data there. */
    @Synchronized
    fun heightAt(lat: Double, lon: Double): Double? {
        val tileLat = floor(lat).toInt()
        val tileLon = floor(lon).toInt()
        val tile = tile(tileLat, tileLon) ?: return null
        val n = samples - 1
        val x = (lon - tileLon) * n
        val y = (1.0 - (lat - tileLat)) * n // row 0 is the north edge
        val x0 = x.toInt().coerceIn(0, n - 1)
        val y0 = y.toInt().coerceIn(0, n - 1)
        val fx = x - x0
        val fy = y - y0
        val v = intArrayOf(
            tile[y0 * samples + x0].toInt(), tile[y0 * samples + x0 + 1].toInt(),
            tile[(y0 + 1) * samples + x0].toInt(), tile[(y0 + 1) * samples + x0 + 1].toInt(),
        )
        if (v.any { it == VOID }) {
            // Next to a hole: take the closest sample that has data.
            val corners = listOf(0.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0)
            return v.indices.filter { v[it] != VOID }.minByOrNull { hypot(fx - corners[it].first, fy - corners[it].second) }
                ?.let { v[it].toDouble() }
        }
        val top = v[0] + (v[1] - v[0]) * fx
        val bottom = v[2] + (v[3] - v[2]) * fx
        return top + (bottom - top) * fy
    }

    /**
     * Heights for [points], with the odd gap filled from its neighbours. Null when more than one in ten has no data,
     * so the caller can fall back to the online service.
     */
    fun heights(points: List<LatLon>): List<Double>? {
        val raw = points.map { heightAt(it.lat, it.lon) }
        if (raw.isEmpty() || raw.count { it == null } > raw.size / 10) return null
        var last: Double? = null
        val forward = raw.map { h -> h?.also { last = it } ?: last }
        val first = forward.firstOrNull { it != null } ?: return null
        return forward.map { it ?: first }
    }

    private fun tile(lat: Int, lon: Int): ShortArray? {
        val key = key(lat, lon)
        cache[key]?.let { return it }
        val (offset, length) = index[key] ?: return null
        val data = runCatching {
            val packed = ByteArray(length)
            RandomAccessFile(file, "r").use { it.seek(offset); it.readFully(packed) }
            decode(packed)
        }.getOrNull() ?: return null
        cache[key] = data
        return data
    }

    private fun decode(packed: ByteArray): ShortArray {
        val raw = ByteArray(samples * samples * 2)
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            var filled = 0
            while (filled < raw.size) {
                val got = inflater.inflate(raw, filled, raw.size - filled)
                if (got == 0 && (inflater.finished() || inflater.needsInput())) break
                filled += got
            }
            require(filled == raw.size) { "Truncated tile" }
        } finally {
            inflater.end()
        }
        val out = ShortArray(samples * samples)
        for (row in 0 until samples) {
            var running = 0
            for (col in 0 until samples) {
                val i = (row * samples + col) * 2
                val delta = (((raw[i].toInt() and 0xFF) shl 8) or (raw[i + 1].toInt() and 0xFF)).toShort().toInt()
                running = (running + delta).toShort().toInt()
                out[row * samples + col] = running.toShort()
            }
        }
        return out
    }

    companion object {
        const val VOID = -32768
        private const val MAGIC = "RRDEM1"

        fun key(lat: Int, lon: Int) = (lat.toLong() shl 32) or (lon.toLong() and 0xFFFFFFFFL)

        /** True when the first bytes of a file say it is an elevation file. */
        fun isElevationFile(head: ByteArray) = head.size >= MAGIC.length && String(head, 0, MAGIC.length) == MAGIC

        fun open(file: File): ElevationGrid? = runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val magic = ByteArray(MAGIC.length).also { input.readFully(it) }
                require(isElevationFile(magic))
                val count = input.readInt()
                val samples = input.readInt()
                require(count in 1..2000 && samples in 100..3601)
                val index = HashMap<Long, Pair<Long, Int>>()
                repeat(count) {
                    val lat = input.readShort().toInt()
                    val lon = input.readShort().toInt()
                    val offset = input.readInt().toLong() and 0xFFFFFFFFL
                    val length = input.readInt()
                    index[key(lat, lon)] = offset to length
                }
                ElevationGrid(file, samples, index)
            }
        }.getOrNull()
    }
}
