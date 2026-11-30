package com.apexdash.core.analysis

import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.projectOnSegment
import kotlin.math.hypot
import kotlin.math.max

/**
 * One lap as a line from its start/finish crossing to the next: positions in the replay frame,
 * time since the crossing, speed and G at each point. The two end points are interpolated onto
 * the moment the line was crossed, so every lap starts at t = 0 and ends at exactly its lap time.
 */
class LapTrace(
    val xs: DoubleArray,
    val ys: DoubleArray,
    /** Milliseconds since this lap's start crossing. */
    val tMs: DoubleArray,
    val speed: DoubleArray,
    val lat: DoubleArray,
    val lon: DoubleArray,
    /** Drive sample behind each point (non-decreasing; the interpolated ends use the nearest sample inside the lap). */
    val index: IntArray,
) {
    val size: Int get() = xs.size

    /** Distance travelled along this lap's own line, metres. */
    val dist: DoubleArray = DoubleArray(xs.size).also { d ->
        for (i in 1 until xs.size) d[i] = d[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
    }

    val lengthM: Double get() = if (dist.isEmpty()) 0.0 else dist.last()

    fun point(i: Int) = Vec2(xs[i], ys[i])

    /** The trace point closest in sequence to drive sample [sample]. */
    fun pointOfSample(sample: Int): Int {
        var lo = 0
        var hi = size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (index[mid] < sample) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Where each point of this lap falls along [ref]'s line, in metres from the start line. Points
     * are matched by position (as the live delta does) so a different line through a corner doesn't
     * drift, searching only a short way ahead so sections of track that run close together can't be
     * confused. The result never goes backwards; the ends are pinned to the start and finish lines.
     */
    fun distancesAlong(ref: LapTrace): DoubleArray {
        val out = DoubleArray(size)
        if (ref.size < 2 || size == 0) return out
        var idx = 0
        var last = 0.0
        for (k in 0 until size) {
            val p = point(k)
            var bestD = Double.MAX_VALUE
            var bestI = -1
            var bestU = 0.0
            val startDist = ref.dist[idx]
            var i = (idx - 2).coerceAtLeast(0)
            while (i < ref.size - 1) {
                if (ref.dist[i] - startDist > SEARCH_AHEAD_M) break
                val (u, d) = projectOnSegment(p, ref.point(i), ref.point(i + 1))
                if (d < bestD) {
                    bestD = d
                    bestI = i
                    bestU = u
                }
                i++
            }
            if (bestI < 0 || bestD > MAX_OFF_LINE_M) {
                // Lost the trail (a GPS gap or a wide moment): look further, but only near where we were.
                bestD = Double.MAX_VALUE
                bestI = -1
                for (j in 0 until ref.size - 1) {
                    if (ref.dist[j + 1] < last - REACQUIRE_BACK_M || ref.dist[j] > last + REACQUIRE_AHEAD_M) continue
                    val (u, d) = projectOnSegment(p, ref.point(j), ref.point(j + 1))
                    if (d < bestD) {
                        bestD = d
                        bestI = j
                        bestU = u
                    }
                }
                if (bestI < 0 || bestD > REACQUIRE_M) {
                    out[k] = last
                    continue
                }
            }
            idx = bestI
            val d = ref.dist[bestI] + bestU * (ref.dist[bestI + 1] - ref.dist[bestI])
            last = max(last, d)
            out[k] = last
        }
        out[0] = 0.0
        out[size - 1] = ref.lengthM
        for (k in 1 until size) if (out[k] < out[k - 1]) out[k] = out[k - 1]
        return out
    }

    companion object {
        const val SEARCH_AHEAD_M = 250.0
        const val MAX_OFF_LINE_M = 40.0
        const val REACQUIRE_M = 25.0
        const val REACQUIRE_BACK_M = 50.0
        const val REACQUIRE_AHEAD_M = 500.0

        /** Lap [lapIdx] of a replay, or null if it has too few points. */
        fun of(model: ReplayModel, lapIdx: Int): LapTrace? {
            val lap = model.meta.laps.getOrNull(lapIdx) ?: return null
            val range = model.lapRanges.getOrNull(lapIdx) ?: return null
            val s = model.samples
            if (s.isEmpty() || range.first !in s.indices || range.last !in s.indices) return null
            val t0 = lap.startElapsedMs
            val t1 = lap.startElapsedMs + lap.timeMs
            val xs = ArrayList<Double>()
            val ys = ArrayList<Double>()
            val ts = ArrayList<Double>()
            val vs = ArrayList<Double>()
            val la = ArrayList<Double>()
            val lo = ArrayList<Double>()
            val ix = ArrayList<Int>()

            fun add(i: Int, j: Int, at: Long, keep: Int) {
                val ti = s[i].fix.elapsedMs
                val tj = s[j].fix.elapsedMs
                val u = if (tj == ti) 1.0 else ((at - ti).toDouble() / (tj - ti)).coerceIn(0.0, 1.0)
                val pi = model.position(i)
                val pj = model.position(j)
                xs += pi.x + (pj.x - pi.x) * u
                ys += pi.y + (pj.y - pi.y) * u
                ts += (at - t0).toDouble()
                val vi = s[i].fix.speedMps ?: 0.0
                val vj = s[j].fix.speedMps ?: 0.0
                vs += vi + (vj - vi) * u
                la += s[i].g.lat + (s[j].g.lat - s[i].g.lat) * u
                lo += s[i].g.lon + (s[j].g.lon - s[i].g.lon) * u
                ix += keep
            }

            val a = range.first
            val b = range.last
            if (a > 0 && s[a - 1].fix.elapsedMs < t0) add(a - 1, a, t0, a) else add(a, a, t0.coerceAtLeast(s[a].fix.elapsedMs), a)
            for (i in a..b) {
                val t = s[i].fix.elapsedMs
                if (t > t0 && t < t1) add(i, i, t, i)
            }
            if (b + 1 < s.size && s[b + 1].fix.elapsedMs > t1) add(b, b + 1, t1, b) else add(b, b, t1, b)
            if (xs.size < 3) return null
            // Times must not run backwards (an end point placed exactly on a sample).
            for (k in 1 until ts.size) if (ts[k] < ts[k - 1]) ts[k] = ts[k - 1]
            return LapTrace(
                xs.toDoubleArray(), ys.toDoubleArray(), ts.toDoubleArray(), vs.toDoubleArray(),
                la.toDoubleArray(), lo.toDoubleArray(), ix.toIntArray(),
            )
        }
    }
}

/** Linear interpolation of [values] at [x] on the non-decreasing grid [xs] (flat beyond the ends). */
fun interpAt(xs: DoubleArray, values: DoubleArray, x: Double): Double {
    val n = xs.size
    if (n == 0) return Double.NaN
    if (x <= xs[0]) return values[0]
    if (x >= xs[n - 1]) return values[n - 1]
    var lo = 0
    var hi = n - 1
    while (hi - lo > 1) {
        val mid = (lo + hi) ushr 1
        if (xs[mid] <= x) lo = mid else hi = mid
    }
    val span = xs[hi] - xs[lo]
    if (span <= 1e-9) return values[hi]
    return values[lo] + (values[hi] - values[lo]) * ((x - xs[lo]) / span)
}

/**
 * Two laps side by side, measured along lap [a]'s line: speed, lateral G and the running time
 * difference ([deltaMs] = b's time minus a's at the same point, so positive means b is behind).
 */
class LapComparison(
    val a: LapTrace,
    val b: LapTrace,
    /** Each point of [b] as a distance along [a]. */
    val bDist: DoubleArray,
    val gridM: DoubleArray,
    val speedA: FloatArray,
    val speedB: FloatArray,
    val latA: FloatArray,
    val latB: FloatArray,
    val deltaMs: FloatArray,
) {
    val lengthM: Double get() = a.lengthM
    val totalDeltaMs: Double get() = b.tMs.last() - a.tMs.last()

    private val deltaD = DoubleArray(deltaMs.size) { deltaMs[it].toDouble() }

    fun deltaAt(distM: Double): Double = interpAt(gridM, deltaD, distM)

    /** Where lap [a] was at [distM] along its line. */
    fun aPointAt(distM: Double): Vec2 = Vec2(interpAt(a.dist, a.xs, distM), interpAt(a.dist, a.ys, distM))

    fun aSpeedAt(distM: Double): Double = interpAt(a.dist, a.speed, distM)
    fun bSpeedAt(distM: Double): Double = interpAt(bDist, b.speed, distM)

    /** Distance along [a] of drive sample [sample] of lap [b]. */
    fun distOfSample(sample: Int): Double = bDist[b.pointOfSample(sample)]

    companion object {
        fun of(a: LapTrace, b: LapTrace, stepM: Double = 4.0): LapComparison {
            val bDist = b.distancesAlong(a)
            val n = max(2, (a.lengthM / stepM).toInt() + 1)
            val grid = DoubleArray(n) { a.lengthM * it / (n - 1) }
            val speedA = FloatArray(n)
            val speedB = FloatArray(n)
            val latA = FloatArray(n)
            val latB = FloatArray(n)
            val delta = FloatArray(n)
            for (k in 0 until n) {
                val d = grid[k]
                speedA[k] = interpAt(a.dist, a.speed, d).toFloat()
                speedB[k] = interpAt(bDist, b.speed, d).toFloat()
                latA[k] = interpAt(a.dist, a.lat, d).toFloat()
                latB[k] = interpAt(bDist, b.lat, d).toFloat()
                delta[k] = (interpAt(bDist, b.tMs, d) - interpAt(a.dist, a.tMs, d)).toFloat()
            }
            return LapComparison(a, b, bDist, grid, speedA, speedB, latA, latB, delta)
        }
    }
}
