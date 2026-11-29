package com.apexdash.core.laps

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.segmentIntersection
import com.apexdash.core.model.Fix
import com.apexdash.core.model.Gate
import com.apexdash.core.model.GeoPoint
import kotlin.math.abs
import kotlin.math.sqrt

object Gates {
    const val DEFAULT_WIDTH_M = 30.0

    /** A gate centred on a point, perpendicular to the direction of travel. */
    fun create(lat: Double, lon: Double, headingDeg: Double, widthM: Double = DEFAULT_WIDTH_M): Gate {
        val proj = LocalProjection(lat, lon)
        val fwd = Vec2.ofBearing(headingDeg)
        val right = Vec2(fwd.y, -fwd.x)
        val half = widthM / 2.0
        val (aLat, aLon) = proj.toLatLon(right * -half)
        val (bLat, bLon) = proj.toLatLon(right * half)
        return Gate(GeoPoint(aLat, aLon), GeoPoint(bLat, bLon), headingDeg)
    }

    /**
     * Exact crossing time between two fixes, assuming constant acceleration between them
     * (much better than straight-line interpolation when braking or accelerating over the line).
     * [u] is the crossing fraction along the straight segment between the two positions.
     */
    fun crossingTimeMs(t0: Long, t1: Long, v0: Double, v1: Double, u: Double): Long {
        val dt = (t1 - t0) / 1000.0
        if (dt <= 0) return t0
        val linear = t0 + (u * (t1 - t0)).toLong()
        val sTotal = (v0 + v1) / 2.0 * dt
        if (sTotal < 0.05 || v0 < 0 || v1 < 0) return linear
        val s = u * sTotal
        val a = (v1 - v0) / dt
        val tau = if (abs(a) < 1e-6) {
            if (v0 < 1e-6) return linear else s / v0
        } else {
            val disc = v0 * v0 + 2 * a * s
            if (disc < 0) return linear
            (-v0 + sqrt(disc)) / a
        }
        if (tau.isNaN() || tau < 0 || tau > dt) return linear
        return t0 + (tau * 1000.0).toLong()
    }
}

/** A gate projected into a track's local frame, ready for fast intersection tests. */
class GateGeom(gate: Gate, proj: LocalProjection) {
    val a: Vec2 = proj.toLocal(gate.a.lat, gate.a.lon)
    val b: Vec2 = proj.toLocal(gate.b.lat, gate.b.lon)
    val forward: Vec2 = Vec2.ofBearing(gate.headingDeg)

    /** Crossing time (monotonic ms) if moving p→q crosses this gate in the right direction. */
    fun crossing(p: Vec2, q: Vec2, fp: Fix, fq: Fix, vp: Double, vq: Double): Long? {
        val move = q - p
        if (move.length < 1e-3 || (move dot forward) <= 0) return null
        val u = segmentIntersection(p, q, a, b) ?: return null
        return Gates.crossingTimeMs(fp.elapsedMs, fq.elapsedMs, vp, vq, u)
    }
}
