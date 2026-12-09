package com.apexdash.core.road

import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.road.RoadMemory.Companion.NONE
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/** A stretch of remembered road: its heading (radians, running on) every [BendFinder.STEP_M] from [fromM]. */
class Stretch(val fromM: Double, val heading: FloatArray, val endM: Double, val toFork: Boolean)

/**
 * Keeps the car's place on a [RoadMemory]. It looks for a road going the car's way, and once two
 * fixes running agree it follows that road, measuring along it. A crossing or a road alongside
 * never agrees for long enough.
 */
class RoadTracker(private val road: RoadMemory) {
    private var at = NONE
    private var atM = 0.0
    private var agreed = 0

    /** The points just passed, oldest first, with their distances: the road behind, for a bend you're already in. */
    private val passed = ArrayDeque<Pair<Int, Double>>()

    /** Goes up each time it finds its place afresh; distances only compare within one of these. */
    var lock = 0
        private set

    /** Where the car is along the road, in metres from where it was found. */
    var carM = 0.0
        private set

    val located: Boolean get() = at != NONE && agreed >= SURE

    fun lose() {
        at = NONE
        agreed = 0
        passed.clear()
    }

    /** [before]: see [RoadMemory.find]. */
    fun onFix(lat: Double, lon: Double, headingDeg: Double, movedM: Double, before: Int = road.size) {
        val la = (lat * 1e7).roundToInt()
        val lo = (lon * 1e7).roundToInt()
        if (at != NONE) {
            val on = road.follow(at, la, lo, headingDeg, 40.0 + 2.2 * movedM, KEEP_CROSS_M, KEEP_TURN)
            if (on != null) {
                advance(on)
                agreed++
                return
            }
            lose()
        }
        val found = road.find(la, lo, headingDeg, FIND_CROSS_M, FIND_TURN, before) ?: return
        lock++
        at = found.id
        atM = 0.0
        carM = found.alongM
        agreed = 1
        // Until it has driven some of it, take the road behind from the memory.
        var id = at
        var m = 0.0
        while (m > -BEHIND_M) {
            val p = road.prev(id)
            if (p == NONE) break
            m -= road.gapM(p, id)
            passed.addFirst(p to m)
            id = p
        }
    }

    private fun advance(to: Place) {
        while (at != to.id) {
            passed.addLast(at to atM)
            val n = road.next(at)
            atM += road.gapM(at, n)
            at = n
        }
        while (passed.isNotEmpty() && atM - passed.first().second > BEHIND_M) passed.removeFirst()
        carM = atM + to.alongM
    }

    /**
     * The road from a little behind the car to [lookM] ahead of it, or until the memory ends or
     * forks: past a fork there's no telling which way you'll go.
     */
    fun stretch(lookM: Double): Stretch? {
        if (!located) return null
        val ids = ArrayList<Int>()
        val m = ArrayList<Double>()
        for ((id, d) in passed) {
            ids += id
            m += d
        }
        ids += at
        m += atM
        var id = at
        var d = atM
        var toFork = false
        while (d - carM < lookM && ids.size < RoadMemory.MAX_STEPS) {
            if (road.isFork(id) && d - carM > PAST_FORK_M) {
                toFork = true
                break
            }
            val n = road.next(id)
            if (n == NONE) break
            d += road.gapM(id, n)
            ids += n
            m += d
            id = n
        }
        if (ids.size < 3) return null
        val turn = DoubleArray(ids.size)
        turn[0] = road.headingDeg(ids[0]).toDouble()
        for (i in 1 until ids.size) turn[i] = turn[i - 1] + angleDiffDeg(road.headingDeg(ids[i - 1]).toDouble(), road.headingDeg(ids[i]).toDouble())

        // Every few metres, at distances that don't move with the car, so a bend never changes its grade as you near it.
        val step = BendFinder.STEP_M
        val first = ceil(m.first() / step) * step
        val count = (floor((m.last() - first) / step)).toInt() + 1
        if (count < 4) return null
        val raw = DoubleArray(count)
        var j = 0
        for (i in 0 until count) {
            val x = first + i * step
            while (j < m.size - 2 && m[j + 1] < x) j++
            val span = m[j + 1] - m[j]
            raw[i] = turn[j] + (turn[j + 1] - turn[j]) * (if (span > 1e-6) ((x - m[j]) / span).coerceIn(0.0, 1.0) else 0.0)
        }
        // GPS headings wobble by a degree or so: smooth over 10 m either way.
        val heading = FloatArray(count) { i ->
            val r = min(SMOOTH, min(i, count - 1 - i))
            var sum = 0.0
            var weight = 0.0
            for (o in -r..r) {
                val w = (r + 1 - kotlin.math.abs(o)).toDouble()
                sum += raw[i + o] * w
                weight += w
            }
            Math.toRadians(sum / weight).toFloat()
        }
        return Stretch(first, heading, m.last(), toFork)
    }

    private companion object {
        const val SURE = 2
        const val FIND_CROSS_M = 14.0
        const val FIND_TURN = 22.0
        const val KEEP_CROSS_M = 20.0
        const val KEEP_TURN = 42.0
        const val BEHIND_M = 160.0

        /** This far past a fork it's plain which way you went. */
        const val PAST_FORK_M = 12.0
        const val SMOOTH = 2
    }
}
