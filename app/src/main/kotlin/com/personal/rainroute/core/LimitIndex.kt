package com.personal.rainroute.core

import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.InflaterInputStream

/**
 * Posted speed limits from an offline file built by the "Build offline speed limit data" workflow, which keeps the
 * OpenStreetMap roads that carry a `maxspeed` tag.
 *
 * File layout, all numbers big-endian: the 6 bytes `RRLIM1`, int32 cell size and int32 cell count, then per cell
 * int32 cell row, int32 cell column, int32 offset and int32 length of its data. Positions are whole units of 1e-5
 * degrees (about a metre) and a cell is [cellSize] units square. A cell is zlib-compressed: int32 way count, then per
 * way uint8 limit, uint16 point count, int32 first latitude, int32 first longitude and, for each further point, int16
 * latitude and int16 longitude steps. A road that crosses several cells is stored in each of them.
 */
class LimitIndex private constructor(
    private val file: File,
    private val cellSize: Int,
    private val index: Map<Long, Pair<Long, Int>>,
) {
    private val cache = object : LinkedHashMap<Long, List<LimitWay>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<LimitWay>>) = size > 64
    }

    /** The limited roads near any of [points], without repeats. */
    @Synchronized
    fun waysNear(points: List<LatLon>): List<LimitWay> {
        val cells = LinkedHashSet<Long>()
        val margin = (MARGIN_UNITS)
        for (p in points) {
            val lat = Math.round(p.lat * UNITS).toInt()
            val lon = Math.round(p.lon * UNITS).toInt()
            // A road close to a cell's edge may be stored only in the neighbouring cell.
            for (dLat in listOf(-margin, 0, margin).distinct()) for (dLon in listOf(-margin, 0, margin).distinct()) {
                cells.add(key(Math.floorDiv(lat + dLat, cellSize), Math.floorDiv(lon + dLon, cellSize)))
            }
        }
        val seen = HashSet<Triple<Int, LatLon, Int>>()
        val out = ArrayList<LimitWay>()
        for (cell in cells) {
            for (way in cell(cell)) if (seen.add(Triple(way.kmh, way.shape.first(), way.shape.size))) out.add(way)
        }
        return out
    }

    private fun cell(key: Long): List<LimitWay> {
        cache[key]?.let { return it }
        val (offset, length) = index[key] ?: return emptyList<LimitWay>().also { cache[key] = it }
        val ways = runCatching {
            val packed = ByteArray(length)
            RandomAccessFile(file, "r").use { it.seek(offset); it.readFully(packed) }
            DataInputStream(InflaterInputStream(packed.inputStream()).buffered()).use(::readWays)
        }.getOrDefault(emptyList())
        cache[key] = ways
        return ways
    }

    private fun readWays(input: DataInputStream): List<LimitWay> {
        val count = input.readInt()
        val ways = ArrayList<LimitWay>(count)
        repeat(count) {
            val kmh = input.readUnsignedByte()
            val n = input.readUnsignedShort()
            var lat = input.readInt()
            var lon = input.readInt()
            val shape = ArrayList<LatLon>(n)
            shape.add(LatLon(lat / UNITS, lon / UNITS))
            repeat(n - 1) {
                lat += input.readShort().toInt()
                lon += input.readShort().toInt()
                shape.add(LatLon(lat / UNITS, lon / UNITS))
            }
            ways.add(LimitWay(shape, kmh))
        }
        return ways
    }

    companion object {
        const val UNITS = 100_000.0
        private const val MAGIC = "RRLIM1"
        private const val MARGIN_UNITS = 50 // about 55 m

        private fun key(cellLat: Int, cellLon: Int) = (cellLat.toLong() shl 32) or (cellLon.toLong() and 0xFFFFFFFFL)

        fun isLimitFile(head: ByteArray) = head.size >= MAGIC.length && String(head, 0, MAGIC.length) == MAGIC

        fun open(file: File): LimitIndex? = runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val magic = ByteArray(MAGIC.length).also { input.readFully(it) }
                require(isLimitFile(magic))
                val cellSize = input.readInt()
                val count = input.readInt()
                require(cellSize in 100..100_000 && count in 0..5_000_000)
                val index = HashMap<Long, Pair<Long, Int>>(count * 2)
                repeat(count) {
                    val row = input.readInt()
                    val col = input.readInt()
                    val offset = input.readInt().toLong() and 0xFFFFFFFFL
                    val length = input.readInt()
                    index[key(row, col)] = offset to length
                }
                LimitIndex(file, cellSize, index)
            }
        }.getOrNull()
    }
}
