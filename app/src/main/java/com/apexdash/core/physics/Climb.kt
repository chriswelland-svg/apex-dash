package com.apexdash.core.physics

import com.apexdash.core.geo.haversineM
import com.apexdash.core.model.Fix

/**
 * Climb rate and road gradient from GPS altitude. Altitude is noisy fix to fix (a few metres), so
 * both come from a least-squares slope over the last [WINDOW_MS]: altitude against time for the
 * climb rate, altitude against distance driven for the gradient. Null until there's enough to go
 * on (and the gradient while barely moving, where it means nothing).
 */
class ClimbTracker {
    private val t = ArrayDeque<Double>()
    private val alt = ArrayDeque<Double>()
    private val dist = ArrayDeque<Double>()
    private var travelled = 0.0
    private var prev: Fix? = null

    /** Metres per second, positive going up. */
    var climbMps: Double? = null
        private set

    /** Percent: rise over run, positive uphill. */
    var gradePct: Double? = null
        private set

    fun onFix(fix: Fix) {
        val p = prev
        if (p != null && fix.elapsedMs <= p.elapsedMs) return
        if (p != null) travelled += haversineM(p.lat, p.lon, fix.lat, fix.lon)
        prev = fix
        val a = fix.altM ?: return
        t.addLast(fix.elapsedMs / 1000.0)
        alt.addLast(a)
        dist.addLast(travelled)
        while (t.isNotEmpty() && (fix.elapsedMs / 1000.0 - t.first()) * 1000 > WINDOW_MS) {
            t.removeFirst()
            alt.removeFirst()
            dist.removeFirst()
        }
        val spanMs = (t.last() - t.first()) * 1000
        if (t.size < MIN_POINTS || spanMs < MIN_SPAN_MS) {
            climbMps = null
            gradePct = null
            return
        }
        climbMps = slope(t, alt)?.coerceIn(-MAX_CLIMB_MPS, MAX_CLIMB_MPS)
        val run = dist.last() - dist.first()
        gradePct = if (run >= MIN_RUN_M) slope(dist, alt)?.let { (it * 100).coerceIn(-MAX_GRADE_PCT, MAX_GRADE_PCT) } else null
    }

    fun reset() {
        t.clear()
        alt.clear()
        dist.clear()
        travelled = 0.0
        prev = null
        climbMps = null
        gradePct = null
    }

    private fun slope(x: ArrayDeque<Double>, y: ArrayDeque<Double>): Double? {
        val n = x.size
        val mx = x.sum() / n
        val my = y.sum() / n
        var sxx = 0.0
        var sxy = 0.0
        for (i in 0 until n) {
            val dx = x[i] - mx
            sxx += dx * dx
            sxy += dx * (y[i] - my)
        }
        return if (sxx < 1e-9) null else sxy / sxx
    }

    companion object {
        const val WINDOW_MS = 12_000.0
        const val MIN_SPAN_MS = 4_000.0
        const val MIN_POINTS = 4
        const val MIN_RUN_M = 40.0
        const val MAX_CLIMB_MPS = 30.0
        const val MAX_GRADE_PCT = 30.0
    }
}
