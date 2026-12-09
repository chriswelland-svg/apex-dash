package com.apexdash.core.road

import com.apexdash.core.geo.EARTH_RADIUS_M
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.geo.normalizeDeg
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where something is against a remembered point: metres past it along the road, and to the side of it. */
class Place(val id: Int, val alongM: Double, val crossM: Double, val score: Double, val goneM: Double = 0.0)

/**
 * The roads you've driven, as a web of points a few metres apart: where each one is, which way the
 * car was heading there, and which point comes next. A road driven a hundred times is kept once
 * (each direction counts as a road of its own), so it stays small however often you drive to work.
 * [RoadLearner] adds to it and [RoadTracker] finds the car on it.
 */
class RoadMemory {
    private var lat = IntArray(FIRST_SIZE)
    private var lon = IntArray(FIRST_SIZE)
    private var heading = FloatArray(FIRST_SIZE)
    private var next = IntArray(FIRST_SIZE)
    private var prev = IntArray(FIRST_SIZE)
    private var fork = BooleanArray(FIRST_SIZE)

    /** Points sharing a grid square, newest first: [squares] has the newest and this the one before it. */
    private var chain = IntArray(FIRST_SIZE)
    private val squares = HashMap<Long, Int>()

    var size = 0
        private set

    /** Metres of road remembered. */
    var lengthM = 0.0
        private set

    fun headingDeg(id: Int): Float = heading[id]

    /** The point after this one, or [NONE] where the memory ends. */
    fun next(id: Int): Int = next[id]

    /** The point before this one, or [NONE]. */
    fun prev(id: Int): Int = prev[id]

    /** True where you've gone more than one way, so there's no telling which comes next. */
    fun isFork(id: Int): Boolean = fork[id]

    /** A point can't lead to itself: going along the road would never end. */
    fun setNext(id: Int, to: Int) {
        next[id] = if (to == id) NONE else to
    }

    fun setFork(id: Int, on: Boolean) {
        fork[id] = on
    }

    /** Remembers a point that follows [after] (or starts a road of its own, with [NONE]). Doesn't change [after]. */
    fun add(latE7: Int, lonE7: Int, headingDeg: Float, after: Int): Int {
        if (size == lat.size) grow()
        val id = size++
        lat[id] = latE7
        lon[id] = lonE7
        heading[id] = headingDeg
        next[id] = NONE
        prev[id] = after
        fork[id] = false
        file(id)
        if (after != NONE) lengthM += gapM(after, id)
        return id
    }

    /** Forgets the newest points, back to and including [from]. Nothing older may lead to them. */
    fun dropFrom(from: Int) {
        while (size > from) {
            val id = size - 1
            val key = key(lat[id], lon[id])
            if (chain[id] == NONE) squares.remove(key) else squares[key] = chain[id]
            if (prev[id] != NONE) lengthM -= gapM(prev[id], id)
            size--
        }
    }

    /** Metres between two points. */
    fun gapM(a: Int, b: Int): Double =
        hypot(eastM(lon[b] - lon[a], cosLat(lat[a])), northM(lat[b] - lat[a]))

    /**
     * The remembered point that best fits a car at ([latE7], [lonE7]) heading [headingDeg]: no more
     * than [maxCross] metres to its side and [maxTurn] degrees off its direction. Only points
     * older than [before] count, so a car never finds itself on the trail it's just left.
     */
    fun find(latE7: Int, lonE7: Int, headingDeg: Double, maxCross: Double, maxTurn: Double, before: Int = size): Place? {
        val row = Math.floorDiv(latE7, SQUARE_LAT)
        val col = Math.floorDiv(lonE7, SQUARE_LON)
        val cos = cosLat(latE7)
        var best: Place? = null
        for (r in row - 1..row + 1) for (c in col - 1..col + 1) {
            var id = squares[square(r, c)] ?: NONE
            while (id != NONE) {
                if (id < before) {
                    val p = place(id, latE7, lonE7, headingDeg, cos, maxCross, maxTurn, MAX_ALONG_M, 0.0)
                    if (p != null && p.score < (best?.score ?: Double.MAX_VALUE)) best = p
                }
                id = chain[id]
            }
        }
        return best
    }

    /** Like [find], but only along the road leading on from [from], up to [reachM] metres of it. */
    fun follow(from: Int, latE7: Int, lonE7: Int, headingDeg: Double, reachM: Double, maxCross: Double, maxTurn: Double): Place? {
        val cos = cosLat(latE7)
        var best: Place? = null
        var id = from
        var gone = 0.0
        // Roads can lead round in a circle, however small: the count is there so nothing can keep it going round.
        for (step in 0 until MAX_STEPS) {
            val n = next[id]
            // Points can be further apart than usual where they were driven fast: allow for the gap to the next.
            val toNext = if (n == NONE) MAX_ALONG_M else gapM(id, n)
            val p = place(id, latE7, lonE7, headingDeg, cos, maxCross, maxTurn, maxOf(MAX_ALONG_M, toNext * 0.75), gone)
            if (p != null && p.score < (best?.score ?: Double.MAX_VALUE)) best = p
            if (n == NONE || n == from) break
            gone += toNext
            if (gone > reachM) break
            id = n
        }
        return best
    }

    private fun place(
        id: Int, latE7: Int, lonE7: Int, headingDeg: Double, cos: Double, maxCross: Double, maxTurn: Double, maxAlong: Double, gone: Double,
    ): Place? {
        val turn = abs(angleDiffDeg(heading[id].toDouble(), headingDeg))
        if (turn > maxTurn) return null
        val e = eastM(lonE7 - lon[id], cos)
        val n = northM(latE7 - lat[id])
        val h = Math.toRadians(heading[id].toDouble())
        val along = e * sin(h) + n * cos(h)
        val cross = e * cos(h) - n * sin(h)
        if (abs(along) > maxAlong || abs(cross) > maxCross) return null
        return Place(id, along, cross, abs(cross) + 0.2 * abs(along) + 0.25 * turn, gone)
    }

    /** A copy that can learn more without disturbing anyone reading this one. */
    fun copy(): RoadMemory {
        val m = RoadMemory()
        m.lat = lat.copyOf()
        m.lon = lon.copyOf()
        m.heading = heading.copyOf()
        m.next = next.copyOf()
        m.prev = prev.copyOf()
        m.fork = fork.copyOf()
        m.chain = chain.copyOf()
        m.squares.putAll(squares)
        m.size = size
        m.lengthM = lengthM
        return m
    }

    /** About 11 bytes a point: most follow the one before, so only the links that don't are written. */
    fun write(out: DataOutputStream) {
        out.writeInt(size)
        for (i in 0 until size) {
            val flags = (if (fork[i]) FORK else 0) or (if (next[i] == i + 1) NEXT_RUNS_ON else 0) or (if (i > 0 && prev[i] == i - 1) PREV_RUNS_ON else 0)
            out.writeByte(flags)
            out.writeInt(lat[i])
            out.writeInt(lon[i])
            out.writeShort(((normalizeDeg(heading[i].toDouble()) * 100).roundToInt() % 36_000))
            if (flags and NEXT_RUNS_ON == 0) out.writeInt(next[i])
            if (flags and PREV_RUNS_ON == 0) out.writeInt(prev[i])
        }
    }

    private fun grow() {
        val n = size * 2
        lat = lat.copyOf(n)
        lon = lon.copyOf(n)
        heading = heading.copyOf(n)
        next = next.copyOf(n)
        prev = prev.copyOf(n)
        fork = fork.copyOf(n)
        chain = chain.copyOf(n)
    }

    private fun file(id: Int) {
        val key = key(lat[id], lon[id])
        chain[id] = squares[key] ?: NONE
        squares[key] = id
    }

    private fun key(latE7: Int, lonE7: Int) = square(Math.floorDiv(latE7, SQUARE_LAT), Math.floorDiv(lonE7, SQUARE_LON))
    private fun square(row: Int, col: Int): Long = (row.toLong() shl 32) or (col.toLong() and 0xFFFFFFFFL)
    private fun cosLat(latE7: Int) = cos(latE7 * E7_RAD)
    private fun eastM(dLonE7: Int, cos: Double) = dLonE7 * E7_RAD * EARTH_RADIUS_M * cos
    private fun northM(dLatE7: Int) = dLatE7 * E7_RAD * EARTH_RADIUS_M

    companion object {
        const val NONE = -1

        /** Far more points than any look along a road should pass. */
        const val MAX_STEPS = 600

        /** How far before or after a point still counts as being at it. */
        private const val MAX_ALONG_M = 24.0

        private const val FIRST_SIZE = 1024
        private const val E7_RAD = 1e-7 * Math.PI / 180.0

        /** Grid squares about 55 m across, so anything near enough to matter is in one of nine. */
        private const val SQUARE_LAT = 5_000
        private const val SQUARE_LON = 6_000

        private const val FORK = 1
        private const val NEXT_RUNS_ON = 2
        private const val PREV_RUNS_ON = 4

        fun read(input: DataInputStream): RoadMemory {
            val m = RoadMemory()
            val n = input.readInt()
            if (n < 0 || n > 20_000_000) throw IOException("Not a road memory")
            for (i in 0 until n) {
                val flags = input.readUnsignedByte()
                if (m.size == m.lat.size) m.grow()
                m.size++
                m.lat[i] = input.readInt()
                m.lon[i] = input.readInt()
                m.heading[i] = input.readUnsignedShort() / 100f
                m.next[i] = if (flags and NEXT_RUNS_ON != 0) i + 1 else input.readInt()
                m.prev[i] = if (flags and PREV_RUNS_ON != 0) i - 1 else input.readInt()
                m.fork[i] = flags and FORK != 0
                // Each point is added after the one it follows, so a link back to a later one means the file is broken.
                if (m.next[i] !in NONE until n || m.prev[i] !in NONE until i) throw IOException("Broken link")
                // One that leads to itself is cut, so nothing can go round it forever.
                if (m.next[i] == i) m.next[i] = NONE
                m.file(i)
            }
            for (i in 0 until n) if (m.prev[i] != NONE) m.lengthM += m.gapM(m.prev[i], i)
            return m
        }
    }
}
