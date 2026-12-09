package com.apexdash.core.road

import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.geo.haversineM
import com.apexdash.core.model.Fix
import com.apexdash.core.road.RoadMemory.Companion.NONE
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Adds a drive to a [RoadMemory] a fix at a time, keeping only the stretches it doesn't know yet:
 *  - On a road it knows, it just follows along.
 *  - Leaving one, it starts a new stretch from there and marks the spot as a fork.
 *  - Coming back to one (or round to the start of a lap), it joins the new stretch on and stops adding.
 * A wander to the side and back (another lane, poor GPS in a canyon) isn't a new road, so it's dropped.
 */
class RoadLearner(private val road: RoadMemory) {
    private class Spot(val latE7: Int, val lonE7: Int, val heading: Double)

    private var last: Fix? = null
    private var travelled = 0.0

    /** On a road it knows: the last point passed. */
    private var at = NONE

    /** On a new one: the last point added, the first, and where it left the road it knew. */
    private var tail = NONE
    private var first = NONE
    private var leftAt = NONE
    private var madeFork = false
    private var strayed = false

    /** On a new road, but the last few points look like one it knows: how many, and where that began. */
    private var familiar = 0
    private var familiarFrom = NONE
    private var familiarAt: Place? = null

    /** Off the known road, but not yet for long enough to be sure. */
    private val unsure = ArrayList<Spot>(SURE)

    /** Points added lately, with how far the car had gone, so it doesn't recognise its own fresh trail. */
    private val fresh = ArrayDeque<Pair<Int, Double>>()

    /** Points older than this are roads the car has driven before, not the trail it's just left. */
    var settled = road.size
        private set

    fun onFix(fix: Fix) {
        val heading = fix.bearingDeg ?: return
        if ((fix.speedMps ?: 0.0) < MIN_SPEED_MPS || (fix.accuracyM ?: 0.0) > MAX_ERROR_M) return
        val prev = last
        if (prev != null) {
            val gone = haversineM(prev.lat, prev.lon, fix.lat, fix.lon)
            if (gone < SPACING_M) return
            if (gone > MAX_GAP_M) breakOff() else if (turnedRound(prev.bearingDeg, heading)) loseRoad()
            travelled += gone
        }
        last = fix
        while (fresh.isNotEmpty() && travelled - fresh.first().second > FRESH_M) fresh.removeFirst()
        settled = fresh.firstOrNull()?.first ?: road.size
        step(Spot((fix.lat * 1e7).roundToInt(), (fix.lon * 1e7).roundToInt(), heading))
    }

    /** The end of a drive, or a gap with no telling what was in it. */
    fun breakOff() {
        loseRoad()
        last = null
    }

    /**
     * Whatever comes next doesn't follow on from the road so far. After turning round, the way back is a road
     * of its own: joined on, it would be a hairpin that isn't there the next time you drive on past.
     */
    private fun loseRoad() {
        at = NONE
        tail = NONE
        leftAt = NONE
        familiar = 0
        unsure.clear()
    }

    private fun turnedRound(from: Double?, to: Double) = from != null && abs(angleDiffDeg(from, to)) > TURNED_ROUND_DEG

    private fun step(s: Spot) {
        if (at == NONE) addTo(s) else keepTo(s)
    }

    /** Following a road it knows. */
    private fun keepTo(s: Spot) {
        val on = road.follow(at, s.latE7, s.lonE7, s.heading, REACH_M, MAX_CROSS_M, MAX_TURN)
        if (on != null) {
            at = on.id
            unsure.clear()
            return
        }
        if (turnedRound(road.headingDeg(at).toDouble(), s.heading)) {
            // Turned round on it, even slowly enough to see it happen: going back isn't a fork in it.
            loseRoad()
            addTo(s)
            return
        }
        val other = road.find(s.latE7, s.lonE7, s.heading, MAX_CROSS_M, MAX_TURN, settled)
        if (other != null && unsure.isNotEmpty()) {
            // From one road it knows straight on to another: that's a junction too, unless the first simply ended here.
            if (road.next(at) == NONE) road.setNext(at, if (other.alongM <= 0) other.id else road.next(other.id)) else road.setFork(at, true)
            at = other.id
            unsure.clear()
            return
        }
        unsure += s
        if (unsure.size < SURE) return
        leftAt = at
        tail = at
        first = road.size
        strayed = false
        familiar = 0
        // If the memory simply ended here, the new stretch carries it on. Otherwise this is a fork.
        madeFork = road.next(at) != NONE && !road.isFork(at)
        if (road.next(at) != NONE) road.setFork(at, true)
        at = NONE
        for (u in unsure) append(u)
        unsure.clear()
    }

    /** On a new road. */
    private fun addTo(s: Spot) {
        val on = road.find(s.latE7, s.lonE7, s.heading, MAX_CROSS_M, MAX_TURN, settled)
        append(s)
        if (on == null) {
            familiar = 0
            return
        }
        if (familiar == 0) {
            familiarFrom = tail
            familiarAt = on
        }
        if (++familiar < SURE) return
        if (leftAt != NONE && !strayed && leads(leftAt, on.id)) {
            // It never really left: forget the whole stretch.
            if (madeFork) road.setFork(leftAt, false)
            forget(first)
        } else {
            join(familiarFrom, familiarAt!!)
        }
        at = on.id
        tail = NONE
        leftAt = NONE
        familiar = 0
    }

    /** Back on a road it knows since [from]: the stretch up to there leads on to it, and the rest is already known. */
    private fun join(from: Int, on: Place) {
        val end = road.prev(from)
        val gap = if (end == NONE) 0.0 else road.gapM(end, from)
        forget(from)
        // A road it turned off keeps the way on it already had.
        if (end == NONE || road.next(end) in 0 until road.size) return
        // The known point just behind the car may still be ahead of the stretch's last.
        road.setNext(end, if (on.alongM < gap - 3) on.id else road.next(on.id))
    }

    private fun forget(from: Int) {
        road.dropFrom(from)
        while (fresh.isNotEmpty() && fresh.last().first >= road.size) fresh.removeLast()
        settled = fresh.firstOrNull()?.first ?: road.size
    }

    private fun append(s: Spot) {
        val from = tail
        val id = road.add(s.latE7, s.lonE7, s.heading.toFloat(), from)
        if (from != NONE && road.next(from) == NONE) road.setNext(from, id)
        if (from == NONE) {
            first = id
            strayed = true
        }
        tail = id
        fresh.addLast(id to travelled)
        if (!strayed) strayed = road.find(s.latE7, s.lonE7, s.heading, WANDER_M, WANDER_TURN, first) == null
    }

    /** True if [to] is a little further along the same road as [from]. */
    private fun leads(from: Int, to: Int): Boolean {
        var id = from
        var gone = 0.0
        for (step in 0 until RoadMemory.MAX_STEPS) {
            if (gone >= WANDER_LENGTH_M) return false
            val n = road.next(id)
            if (n == NONE || n >= first) return false
            gone += road.gapM(id, n)
            if (n == to) return true
            id = n
        }
        return false
    }

    companion object {
        const val SPACING_M = 8.0
        const val MIN_SPEED_MPS = 3.0

        /** A fix vaguer than this says little about which road it's on. */
        const val MAX_ERROR_M = 30.0

        /** This close, heading this nearly the same way, is the same road (lanes and GPS error included). */
        private const val MAX_CROSS_M = 16.0
        private const val MAX_TURN = 26.0

        /** Points in a row before it's sure it has left a road, or found one. */
        private const val SURE = 3

        private const val MAX_GAP_M = 160.0

        /** Facing this far from the way it was going a point ago (or from the road it was on), the car has turned round. */
        private const val TURNED_ROUND_DEG = 100.0
        private const val REACH_M = 220.0
        private const val FRESH_M = 250.0

        private const val WANDER_M = 45.0
        private const val WANDER_TURN = 45.0
        private const val WANDER_LENGTH_M = 3_000.0
    }
}
