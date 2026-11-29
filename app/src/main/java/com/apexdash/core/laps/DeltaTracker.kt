package com.apexdash.core.laps

import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.projectOnSegment

/**
 * A reference lap as a polyline in the track frame, with the time (ms since the start line)
 * at each point and the cumulative distance.
 */
class ReferenceLap(
    val xs: DoubleArray,
    val ys: DoubleArray,
    val ts: LongArray,
    val totalMs: Long,
) {
    val size: Int get() = xs.size
    val dist: DoubleArray = DoubleArray(xs.size).also { d ->
        for (i in 1 until xs.size) d[i] = d[i - 1] + kotlin.math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
    }
    val lengthM: Double get() = if (dist.isEmpty()) 0.0 else dist.last()

    fun point(i: Int) = Vec2(xs[i], ys[i])
}

/**
 * Live delta against a reference lap, matched by *position* (projection onto the reference line)
 * rather than by distance travelled, so a different line through a corner doesn't drift the delta.
 * The search only looks a short distance ahead of the last match, so sections of track that run
 * close together (hairpins, crossovers) can't be confused.
 */
class DeltaTracker {
    var reference: ReferenceLap? = null
        set(value) {
            field = value
            idx = 0
        }

    private var idx = 0

    fun startLap() {
        idx = 0
    }

    /** Returns current - reference in ms at this point of the lap, or null if off the reference line. */
    fun update(pos: Vec2, lapElapsedMs: Long): Long? {
        val ref = reference ?: return null
        if (ref.size < 2) return null
        val startDist = ref.dist[idx]
        var bestD = Double.MAX_VALUE
        var bestI = -1
        var bestU = 0.0
        var i = (idx - 2).coerceAtLeast(0)
        while (i < ref.size - 1) {
            if (ref.dist[i] - startDist > SEARCH_AHEAD_M) break
            val (u, d) = projectOnSegment(pos, ref.point(i), ref.point(i + 1))
            if (d < bestD) {
                bestD = d
                bestI = i
                bestU = u
            }
            i++
        }
        if (bestI < 0 || bestD > MAX_OFF_LINE_M) {
            // Lost the trail (reference swapped mid-lap, or a GPS dropout): re-acquire over the whole
            // lap, with a tighter tolerance because there is no continuity check here.
            bestD = Double.MAX_VALUE
            bestI = -1
            for (j in 0 until ref.size - 1) {
                val (u, d) = projectOnSegment(pos, ref.point(j), ref.point(j + 1))
                if (d < bestD) {
                    bestD = d
                    bestI = j
                    bestU = u
                }
            }
            if (bestI < 0 || bestD > REACQUIRE_M) return null
        }
        idx = bestI
        val tRef = ref.ts[bestI] + bestU * (ref.ts[bestI + 1] - ref.ts[bestI])
        return lapElapsedMs - tRef.toLong()
    }

    companion object {
        const val SEARCH_AHEAD_M = 250.0
        const val MAX_OFF_LINE_M = 40.0
        const val REACQUIRE_M = 20.0
    }
}
