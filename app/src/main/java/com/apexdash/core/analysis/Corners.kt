package com.apexdash.core.analysis

import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.gforce.GStats
import com.apexdash.core.storage.Sample
import kotlin.math.abs
import kotlin.math.max

/** A corner found in the G trace, from turn-in to track-out. Indices are drive samples. */
class Corner(
    val right: Boolean,
    val start: Int,
    val end: Int,
    /** The slowest point (the apex, as a data logger marks it). */
    val apex: Int,
    /** The point with the most lateral G. */
    val peak: Int,
    val peakG: Double,
    val minSpeedMps: Double,
    val inSpeedMps: Double,
    val outSpeedMps: Double,
    val durationMs: Long,
)

/**
 * Finds corners the way the G screen's "last corner" does: lateral G above [START_G] starts one,
 * it continues while the G stays the same way above [END_G], and it ends after [QUIET_MS] below
 * that or when the car turns hard the other way (an S-bend starts the next corner at once).
 */
object CornerFinder {
    const val START_G = GStats.CORNER_START_G
    const val END_G = GStats.CORNER_END_G
    const val MIN_SPEED_MPS = GStats.EVENT_MIN_SPEED_MPS
    const val MIN_MS = GStats.MIN_EVENT_MS
    const val QUIET_MS = GStats.QUIET_MS

    fun find(samples: List<Sample>, range: IntRange = samples.indices): List<Corner> {
        val out = ArrayList<Corner>()
        var start = -1
        var right = false
        var lastAbove = -1
        var peakI = -1
        var peakG = 0.0
        var minI = -1
        var minV = 0.0

        fun speed(i: Int) = samples[i].fix.speedMps ?: 0.0
        fun begin(i: Int, r: Boolean, mag: Double) {
            start = i
            right = r
            lastAbove = i
            peakI = i
            peakG = mag
            minI = i
            minV = speed(i)
        }
        fun close() {
            if (start < 0) return
            val dur = samples[lastAbove].fix.elapsedMs - samples[start].fix.elapsedMs
            if (dur >= MIN_MS) out += Corner(right, start, lastAbove, minI, peakI, peakG, minV, speed(start), speed(lastAbove), dur)
            start = -1
        }

        for (i in range) {
            if (i !in samples.indices) continue
            val s = samples[i]
            if (s.g.total > GStats.MAX_PLAUSIBLE_G) continue
            val v = speed(i)
            val lat = s.g.lat
            val mag = abs(lat)
            val r = lat > 0
            if (start < 0) {
                if (mag >= START_G && v >= MIN_SPEED_MPS) begin(i, r, mag)
                continue
            }
            if (r == right && mag >= END_G) {
                if (mag > peakG) { peakG = mag; peakI = i }
                if (v < minV) { minV = v; minI = i }
                lastAbove = i
                continue
            }
            val flipped = r != right && mag >= START_G
            val quiet = s.fix.elapsedMs - samples[lastAbove].fix.elapsedMs >= QUIET_MS
            if (flipped || quiet) {
                close()
                if (flipped && v >= MIN_SPEED_MPS) begin(i, r, mag)
            }
        }
        close()
        return out
    }
}

/** A numbered corner of a circuit, placed along the reference lap (metres from the start line). */
class TrackCorner(
    val number: Int,
    val right: Boolean,
    val startM: Double,
    val apexM: Double,
    val endM: Double,
    /** The stretch of lap this corner owns for timing: its approach and half the straights either side. */
    val segStartM: Double,
    val segEndM: Double,
)

/** How one lap went through one corner. */
class CornerLap(
    val peakG: Double,
    val minSpeedMps: Double,
    val inSpeedMps: Double,
    val outSpeedMps: Double,
    /** Time through the corner's stretch of lap (see [TrackCorner.segStartM]). */
    val segmentMs: Double,
    /** Drive sample at this lap's slowest point in the corner, for the replay cursor and map label. */
    val apexSample: Int,
)

/**
 * Corner-by-corner breakdown of a track session. Corners are found on the best lap and numbered
 * T1, T2... from the start line; every lap is matched onto that lap's line by position, so the
 * same corner is compared lap to lap. The corners' stretches cover the whole lap, so a lap's
 * corner times add up to its lap time.
 */
class CornerReport(
    val referenceLap: Int,
    val corners: List<TrackCorner>,
    /** [lap][corner]; null where that lap couldn't be matched. */
    val laps: List<List<CornerLap?>>,
    /** The fastest valid lap's time through each corner. */
    val bestSegmentMs: List<Double?>,
    /** Which lap was fastest through each corner. */
    val bestLap: List<Int?>,
) {
    /** Every corner at its best, added up: the lap you've shown you can do. */
    val idealLapMs: Double? =
        if (corners.isEmpty() || bestSegmentMs.any { it == null }) null else bestSegmentMs.sumOf { it!! }

    /** This lap's time through [corner] minus the fastest lap's; null if unknown. */
    fun deltaMs(lap: Int, corner: Int): Double? {
        val mine = laps.getOrNull(lap)?.getOrNull(corner)?.segmentMs ?: return null
        val best = bestSegmentMs.getOrNull(corner) ?: return null
        return mine - best
    }

    companion object {
        /** Corners of the same direction closer than this are one corner (a double apex). */
        const val MERGE_GAP_M = 25.0

        /** Null when the drive has no valid timed lap. */
        fun of(model: ReplayModel): CornerReport? {
            val laps = model.meta.laps
            val ref = model.bestLap ?: return null
            val refTrace = model.lapTrace(ref) ?: return null
            val range = model.lapRanges.getOrNull(ref) ?: return null

            // Corners on the reference lap, placed along its own line.
            class Raw(var right: Boolean, var startM: Double, var apexM: Double, var endM: Double, var minV: Double)
            val raw = ArrayList<Raw>()
            for (c in CornerFinder.find(model.samples, range)) {
                val s = refTrace.dist[refTrace.pointOfSample(c.start)]
                val e = refTrace.dist[refTrace.pointOfSample(c.end)]
                val a = refTrace.dist[refTrace.pointOfSample(c.apex)]
                val prev = raw.lastOrNull()
                if (prev != null && prev.right == c.right && s - prev.endM < MERGE_GAP_M) {
                    prev.endM = max(prev.endM, e)
                    if (c.minSpeedMps < prev.minV) {
                        prev.minV = c.minSpeedMps
                        prev.apexM = a
                    }
                } else {
                    raw += Raw(c.right, s, a, max(e, s), c.minSpeedMps)
                }
            }
            if (raw.isEmpty()) return CornerReport(ref, emptyList(), laps.map { emptyList() }, emptyList(), emptyList())

            val length = refTrace.lengthM
            val corners = raw.mapIndexed { i, r ->
                val segStart = if (i == 0) 0.0 else (raw[i - 1].endM + r.startM) / 2
                val segEnd = if (i == raw.size - 1) length else (r.endM + raw[i + 1].startM) / 2
                TrackCorner(i + 1, r.right, r.startM, r.apexM, r.endM, segStart, segEnd)
            }

            val perLap = laps.indices.map { li ->
                val trace = if (li == ref) refTrace else model.lapTrace(li)
                if (trace == null) {
                    corners.map { null }
                } else {
                    val d = if (li == ref) trace.dist else trace.distancesAlong(refTrace)
                    corners.map { c -> lapThrough(trace, d, c) }
                }
            }

            val bestSeg = ArrayList<Double?>()
            val bestLap = ArrayList<Int?>()
            for (ci in corners.indices) {
                var best: Double? = null
                var who: Int? = null
                for (li in laps.indices) {
                    if (!laps[li].valid) continue
                    val seg = perLap[li][ci]?.segmentMs ?: continue
                    if (best == null || seg < best) { best = seg; who = li }
                }
                bestSeg += best
                bestLap += who
            }
            return CornerReport(ref, corners, perLap, bestSeg, bestLap)
        }

        private fun lapThrough(t: LapTrace, d: DoubleArray, c: TrackCorner): CornerLap {
            val sign = if (c.right) 1.0 else -1.0
            var peak = 0.0
            var minV = Double.MAX_VALUE
            var apex = -1
            val lo = c.startM - WINDOW_PAD_M
            val hi = c.endM + WINDOW_PAD_M
            for (k in 0 until t.size) {
                if (d[k] < lo || d[k] > hi) continue
                val g = t.lat[k] * sign
                if (g > peak) peak = g
                if (t.speed[k] < minV) { minV = t.speed[k]; apex = t.index[k] }
            }
            if (apex < 0) {
                // A fast pass with a slow GPS can skip a short corner entirely: read it off the line.
                minV = interpAt(d, t.speed, c.apexM)
                peak = (interpAt(d, t.lat, c.apexM) * sign).coerceAtLeast(0.0)
                apex = t.index[nearestPoint(d, c.apexM)]
            }
            return CornerLap(
                peakG = peak,
                minSpeedMps = minV,
                inSpeedMps = interpAt(d, t.speed, c.startM),
                outSpeedMps = interpAt(d, t.speed, c.endM),
                segmentMs = interpAt(d, t.tMs, c.segEndM) - interpAt(d, t.tMs, c.segStartM),
                apexSample = apex,
            )
        }

        private fun nearestPoint(d: DoubleArray, at: Double): Int {
            var best = 0
            for (k in d.indices) if (abs(d[k] - at) < abs(d[best] - at)) best = k
            return best
        }

        /** Points this far either side of a corner still count towards it (a 1 Hz GPS is sparse). */
        private const val WINDOW_PAD_M = 15.0
    }
}
