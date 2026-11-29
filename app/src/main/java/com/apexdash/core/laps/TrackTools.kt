package com.apexdash.core.laps

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.bearingDeg
import com.apexdash.core.geo.projectOnSegment
import com.apexdash.core.model.Fix
import com.apexdash.core.model.Gate

object TrackTools {

    /**
     * Builds a reference lap from session fixes. Includes the fix just before the start line and
     * just after the finish so the line crossings are inside the polyline (times may be < 0 / > total).
     */
    fun referenceLap(fixes: List<Fix>, proj: LocalProjection, lapStartMs: Long, lapEndMs: Long): ReferenceLap? {
        if (fixes.isEmpty() || lapEndMs <= lapStartMs) return null
        var first = fixes.indexOfLast { it.elapsedMs <= lapStartMs }
        if (first < 0) first = 0
        var last = fixes.indexOfFirst { it.elapsedMs >= lapEndMs }
        if (last < 0) last = fixes.size - 1
        if (last - first < 3) return null
        val n = last - first + 1
        val xs = DoubleArray(n)
        val ys = DoubleArray(n)
        val ts = LongArray(n)
        for (k in 0 until n) {
            val f = fixes[first + k]
            val p = proj.toLocal(f.lat, f.lon)
            xs[k] = p.x
            ys[k] = p.y
            ts[k] = f.elapsedMs - lapStartMs
        }
        return ReferenceLap(xs, ys, ts, lapEndMs - lapStartMs)
    }

    /** Splits a lap into [count] equal-distance sectors and returns the (count - 1) sector gates. */
    fun autoSectors(ref: ReferenceLap, proj: LocalProjection, count: Int, widthM: Double): List<Gate> {
        if (ref.size < 4 || count < 2) return emptyList()
        // Distance at the start line (t = 0) and finish (t = total), so sectors split the timed lap only.
        val d0 = distanceAtTime(ref, 0L)
        val d1 = distanceAtTime(ref, ref.totalMs)
        val total = d1 - d0
        if (total < 200) return emptyList()
        return (1 until count).map { k ->
            val target = d0 + total * k / count
            var i = 0
            while (i < ref.size - 2 && ref.dist[i + 1] < target) i++
            val segLen = (ref.dist[i + 1] - ref.dist[i]).coerceAtLeast(1e-6)
            val u = ((target - ref.dist[i]) / segLen).coerceIn(0.0, 1.0)
            val a = ref.point(i)
            val b = ref.point(i + 1)
            val p = a + (b - a) * u
            val (lat, lon) = proj.toLatLon(p)
            val (aLat, aLon) = proj.toLatLon(a)
            val (bLat, bLon) = proj.toLatLon(b)
            Gates.create(lat, lon, bearingDeg(aLat, aLon, bLat, bLon), widthM)
        }
    }

    private fun distanceAtTime(ref: ReferenceLap, t: Long): Double {
        for (i in 0 until ref.size - 1) {
            if (ref.ts[i + 1] >= t) {
                val span = (ref.ts[i + 1] - ref.ts[i]).coerceAtLeast(1)
                val u = ((t - ref.ts[i]).toDouble() / span).coerceIn(0.0, 1.0)
                return ref.dist[i] + u * (ref.dist[i + 1] - ref.dist[i])
            }
        }
        return ref.lengthM
    }

    data class Snap(val point: Vec2, val headingDeg: Double, val distanceM: Double)

    /** Nearest point on a driven path to [target] (all in the same local frame), with the path heading there. */
    fun snapToPath(xs: FloatArray, ys: FloatArray, count: Int, target: Vec2, maxDistM: Double): Snap? {
        var best: Snap? = null
        for (i in 0 until count - 1) {
            val a = Vec2(xs[i].toDouble(), ys[i].toDouble())
            val b = Vec2(xs[i + 1].toDouble(), ys[i + 1].toDouble())
            if ((b - a).length < 0.5) continue
            val (u, d) = projectOnSegment(target, a, b)
            if (d <= maxDistM && (best == null || d < best.distanceM)) {
                val dir = b - a
                val heading = Math.toDegrees(kotlin.math.atan2(dir.x, dir.y)).let { (it + 360) % 360 }
                best = Snap(a + dir * u, heading, d)
            }
        }
        return best
    }
}
