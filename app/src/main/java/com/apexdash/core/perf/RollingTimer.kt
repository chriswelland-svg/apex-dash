package com.apexdash.core.perf

import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Rolling (in-gear) acceleration times: 30-70, 40-60, 50-70 and 60-100 mph. Turbo cars are best
 * compared on rolling pulls, because launch technique and traction drop out of the number.
 *
 * A pull is a stretch of continuous acceleration. It ends if the car slows by more than
 * [LIFT_MPS] from its best speed, or stops gaining speed for longer than [PLATEAU_MS] (a gear
 * change is quicker than that). Inside a pull each window is timed from the last upward crossing
 * of its lower speed to the crossing of its upper speed, both interpolated between fixes.
 * Gentle acceleration (under [MIN_PULL_MPS2] on average) isn't recorded, so everyday driving
 * doesn't fill the table.
 */
class RollingTimer {
    private class Window(val kind: PerfKind, val from: Double, val to: Double)

    private var have = false
    private var prevT = 0L
    private var prevV = 0.0
    private var runMax = 0.0
    private var dist = 0.0
    private var plateauMs = 0L
    private val lowT = DoubleArray(WINDOWS.size) { Double.NaN }
    private val lowD = DoubleArray(WINDOWS.size)
    private val done = BooleanArray(WINDOWS.size)

    fun reset() {
        have = false
    }

    private fun startPull(v: Double) {
        runMax = v
        dist = 0.0
        plateauMs = 0
        lowT.fill(Double.NaN)
        done.fill(false)
    }

    /** Feed every fix: [t] monotonic ms, [v] speed in m/s. Returns any windows completed by this fix. */
    fun onFix(t: Long, v: Double, utcMs: Long, gpsHz: Double): List<PerfResult> {
        if (!have) {
            have = true
            prevT = t
            prevV = v
            startPull(v)
            return emptyList()
        }
        val t0 = prevT
        val v0 = prevV
        val dtMs = t - t0
        if (dtMs <= 0) return emptyList()
        prevT = t
        prevV = v
        val dt = dtMs / 1000.0
        val accel = (v - v0) / dt
        plateauMs = if (accel >= MIN_ACCEL_MPS2) 0 else plateauMs + dtMs
        if (dtMs > MAX_GAP_MS || plateauMs > PLATEAU_MS || v < runMax - LIFT_MPS) {
            startPull(v)
            return emptyList()
        }
        var out: ArrayList<PerfResult>? = null
        for (i in WINDOWS.indices) {
            if (done[i]) continue
            val w = WINDOWS[i]
            if (v0 < w.from && v >= w.from) {
                val f = (w.from - v0) / (v - v0)
                lowT[i] = t0 + f * dtMs
                lowD[i] = dist + (v0 + w.from) / 2 * f * dt
            }
            if (lowT[i].isNaN() || v0 >= w.to || v < w.to) continue
            val f = (w.to - v0) / (v - v0)
            val tHit = t0 + f * dtMs
            val dHit = dist + (v0 + w.to) / 2 * f * dt
            val ms = (tHit - lowT[i]).roundToLong()
            done[i] = true
            if (ms in 1..MAX_PULL_MS && (w.to - w.from) / (ms / 1000.0) >= MIN_PULL_MPS2) {
                val list = out ?: ArrayList<PerfResult>(2).also { out = it }
                list += PerfResult(w.kind, ms, dHit - lowD[i], null, utcMs, gpsHz)
            }
        }
        dist += (v0 + v) / 2 * dt
        runMax = max(runMax, v)
        return out ?: emptyList()
    }

    companion object {
        const val MIN_ACCEL_MPS2 = 0.6      // slower than this counts towards a plateau
        const val PLATEAU_MS = 1_200L       // longer than a gear change
        const val LIFT_MPS = 1.0            // ~2 mph below the best speed = lifted
        const val MAX_GAP_MS = 3_000L
        const val MAX_PULL_MS = 30_000L
        const val MIN_PULL_MPS2 = 1.5       // ~0.15 g average: a real pull, not a cruise

        private val WINDOWS = listOf(
            Window(PerfKind.ROLL_30_70, 30 * MPH_TO_MPS, 70 * MPH_TO_MPS),
            Window(PerfKind.ROLL_40_60, 40 * MPH_TO_MPS, 60 * MPH_TO_MPS),
            Window(PerfKind.ROLL_50_70, 50 * MPH_TO_MPS, 70 * MPH_TO_MPS),
            Window(PerfKind.ROLL_60_100, 60 * MPH_TO_MPS, 100 * MPH_TO_MPS),
        )
    }
}
