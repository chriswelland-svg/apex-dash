package com.apexdash.core.road

import com.apexdash.core.STANDARD_G
import com.apexdash.core.geo.haversineM
import com.apexdash.core.model.Fix

/**
 * The road in front of you, from the last time you drove it. Distances are metres along the road;
 * the car was at [carM] at [atMs] (the engine's clock), so a gauge can carry on between fixes.
 */
class RoadAhead(
    /** Distances only compare within the same lock: a new one means it lost the road and found it again. */
    val lock: Int,
    val atMs: Long,
    val carM: Double,
    val speedMps: Double,
    /** The bend you're in, if you are in one, then those coming up. */
    val bends: List<Bend>,
    val road: Stretch,
)

/** What CO-DRIVER shows. [ahead] is null on a road it doesn't know. */
class RoadInfo(
    val ahead: RoadAhead?,
    /** Metres of road it knows, counting this drive. */
    val knownM: Double,
    /** Still reading your saved drives. */
    val loading: Boolean = false,
)

/**
 * A rally co-driver that reads the road back to you: it remembers every road you've driven, and
 * the next time you're on one it calls the bends before you reach them. It knows the roads in
 * [saved] (from your saved drives) and what it has seen on this one, so on track it has the whole
 * lap from the second time round. It never says how fast to go.
 */
class CoDriver {
    /** Off unless a page shows it: it costs nothing then. */
    var on = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) reset()
        }

    /** The roads from saved drives; null while they're still being read. */
    var saved: RoadMemory? = null
        set(value) {
            if (field === value) return
            field = value
            savedTracker = value?.let { RoadTracker(it) }
        }

    private var savedTracker: RoadTracker? = null
    private var live = RoadMemory()
    private var learner = RoadLearner(live)
    private var liveTracker = RoadTracker(live)

    private var last: Fix? = null
    private var ahead: RoadAhead? = null
    private var locks = 0
    private var lockOf: Pair<RoadTracker, Int>? = null
    private var calledM = Double.NEGATIVE_INFINITY
    private val calls = ArrayList<List<Bend>>(1)

    val info: RoadInfo?
        get() = if (!on) null else RoadInfo(ahead, (saved?.lengthM ?: 0.0) + live.lengthM, loading = saved == null)

    /** Bends to call out loud since last asked: each is the next bend, and any that follows straight on from it. */
    fun drainCalls(): List<List<Bend>> {
        if (calls.isEmpty()) return emptyList()
        val out = calls.toList()
        calls.clear()
        return out
    }

    /** A new drive: forgets this one's roads (they're in the saved drives by then). */
    fun reset() {
        live = RoadMemory()
        learner = RoadLearner(live)
        liveTracker = RoadTracker(live)
        savedTracker?.lose()
        last = null
        ahead = null
        lockOf = null
        calls.clear()
    }

    /** Times something went wrong reading the road, so it started this drive's afresh rather than take the dash down. Should stay 0. */
    var faults = 0
        private set

    /** [fix] with its speed and heading filled in. */
    fun onFix(fix: Fix) {
        if (!on) return
        try {
            follow(fix)
        } catch (e: RuntimeException) {
            faults++
            reset()
        }
    }

    private fun follow(fix: Fix) {
        val speed = fix.speedMps ?: 0.0
        val heading = fix.bearingDeg
        // Stopped or crawling there's no telling which way it faces: keep what it had.
        if (heading == null || speed < RoadLearner.MIN_SPEED_MPS) return
        val moved = last?.let { haversineM(it.lat, it.lon, fix.lat, fix.lon) } ?: 0.0
        last = fix
        val known = savedTracker
        known?.onFix(fix.lat, fix.lon, heading, moved)
        var tracker = known?.takeIf { it.located }
        if (tracker == null) {
            val points = live.size
            learner.onFix(fix)
            // It can think better of a stretch and drop it, with the tracker's place along with it.
            if (live.size < points) liveTracker.lose()
            liveTracker.onFix(fix.lat, fix.lon, heading, moved, learner.settled)
            tracker = liveTracker.takeIf { it.located }
        }
        ahead = tracker?.let { look(it, fix, speed) }
    }

    private fun look(tracker: RoadTracker, fix: Fix, speed: Double): RoadAhead? {
        val reach = (speed * LOOK_S).coerceIn(MIN_LOOK_M, MAX_LOOK_M)
        val road = tracker.stretch(reach + MORE_M) ?: return null
        val place = tracker to tracker.lock
        if (place != lockOf) {
            lockOf = place
            locks++
            calledM = Double.NEGATIVE_INFINITY
        }
        val car = tracker.carM
        val bends = BendFinder.find(road.fromM, road.heading).filter { it.endM > car && it.startM < car + reach }
        call(bends, car, speed)
        return RoadAhead(locks, fix.elapsedMs, car, speed, bends, road)
    }

    /**
     * Each bend once, a few seconds before it, if at the speed you're doing it would take some G. One that wouldn't
     * is looked at again on every fix until it's too close to be worth a word, so pulling away towards a bend still
     * gets it called, and a gentle bend never hides a sharp one just after it.
     */
    private fun call(bends: List<Bend>, car: Double, speed: Double) {
        val window = speed * LATE_S..maxOf(speed * CALL_S, MIN_CALL_M)
        val i = bends.indexOfFirst { it.startM > calledM + 1 && it.startM - car in window && matters(it, speed) }
        if (i < 0) return
        val next = bends[i]
        val told = ArrayList<Bend>(2)
        told += next
        bends.getOrNull(i + 1)?.let { if (it.startM - next.endM < INTO_M && matters(it, speed)) told += it }
        calledM = told.last().startM
        calls += told
    }

    private fun matters(b: Bend, speed: Double) = speed * speed / b.radiusM > CALL_G * STANDARD_G

    private companion object {
        const val LOOK_S = 15.0
        const val MIN_LOOK_M = 180.0
        const val MAX_LOOK_M = 750.0

        /** It reads further than it shows, so it has seen all of a bend before it calls it. */
        const val MORE_M = 220.0

        const val CALL_S = 6.0
        const val MIN_CALL_M = 45.0

        /** Any nearer than this and it's too late to be worth saying. */
        const val LATE_S = 2.0
        const val INTO_M = 40.0

        /** At the speed you're doing now, the bend would need more than this: worth a mention. */
        const val CALL_G = 0.14
    }
}
