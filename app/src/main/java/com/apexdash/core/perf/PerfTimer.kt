package com.apexdash.core.perf

import com.apexdash.core.MPH_TO_MPS
import com.apexdash.core.M_PER_MILE
import com.apexdash.core.model.Fix
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * GPS drag-timer. Arms itself when the car has been stopped for a moment, starts on launch
 * (back-extrapolating the exact launch instant), and interpolates every target between fixes
 * so a 1 Hz receiver still gives usable numbers. 60-0 braking is detected independently.
 */
class PerfTimer(var rollout: Boolean = false) {

    enum class Phase { IDLE, ARMED, RUNNING }

    var phase = Phase.IDLE
        private set
    /** Launch instant on the monotonic clock (rollout-adjusted), while RUNNING. */
    var runStartMs: Double? = null
        private set
    var runDistanceM = 0.0
        private set

    private var launchMs = 0.0          // estimated moment the car started moving
    private var launchAccel = 3.0       // m/s², refined on the 2nd moving fix
    private var refinePending = false
    private var peakSpeed = 0.0
    private var stillSince: Long? = null
    private var lastStillMs = 0L
    private var prev: Fix? = null
    private var prevSpeed = 0.0
    private val hit = HashSet<PerfKind>()

    /** When the motion sensor felt the car move off, if there is one: far sharper than working it out from GPS speed. */
    var feltLaunchMs: Double? = null

    /** When the starting lights go green, if they've been run. */
    var greenAtMs: Long? = null
        private set

    /** The drag-strip slip for this run as it fills in, then for the last run. */
    var slip: TimeSlip? = null
        private set
    private var lastSlip: TimeSlip? = null
    private var slipOn = false
    private var finishedSlip: TimeSlip? = null

    private var brakeActive = false
    private var brakeStartMs = 0.0
    private var brakeDistM = 0.0
    private var brakeMin = 0.0

    fun reset() {
        phase = Phase.IDLE
        runStartMs = null
        runDistanceM = 0.0
        prev = null
        stillSince = null
        brakeActive = false
        hit.clear()
        feltLaunchMs = null
        greenAtMs = null
        slip = null
        lastSlip = null
        slipOn = false
        finishedSlip = null
    }

    /** Starts the lights: green at [greenAtMs]. Only from a standstill. */
    fun runLights(greenAtMs: Long): Boolean {
        if (phase == Phase.RUNNING || prevSpeed >= STILL_MPS) return false
        this.greenAtMs = greenAtMs
        return true
    }

    /** A slip that has just been finished, once. */
    fun takeFinishedSlip(): TimeSlip? = finishedSlip.also { finishedSlip = null }

    fun onFix(fix: Fix, speedMps: Double, gpsHz: Double): List<PerfResult> {
        val p = prev
        val pv = prevSpeed
        prev = fix
        prevSpeed = speedMps
        if (p == null) return emptyList()
        val t = fix.elapsedMs
        val dtMs = t - p.elapsedMs
        if (dtMs <= 0) return emptyList()
        val dt = dtMs / 1000.0
        val v = speedMps
        val out = ArrayList<PerfResult>(2)

        if (dt > MAX_GAP_S) {
            if (phase == Phase.RUNNING) endRun()
            brakeActive = false
        }

        // ---- 60-0 braking (independent of launches) ----
        if (brakeActive) {
            when {
                v > brakeMin + 1.0 || t - brakeStartMs > MAX_BRAKE_MS -> brakeActive = false
                v < STILL_MPS -> {
                    val frac = if (pv > v) (pv / (pv - v)).coerceIn(0.0, 1.0) else 1.0
                    val tStop = p.elapsedMs + frac * dtMs
                    brakeDistM += pv / 2.0 * frac * dt
                    val timeMs = (tStop - brakeStartMs).toLong()
                    if (timeMs in 1..MAX_BRAKE_MS.toLong()) {
                        out += PerfResult(PerfKind.SIXTY_ZERO, timeMs, brakeDistM, null, fix.utcMs, gpsHz)
                    }
                    brakeActive = false
                }
                else -> {
                    brakeDistM += (pv + v) / 2.0 * dt
                    brakeMin = min(brakeMin, v)
                }
            }
        } else if (pv >= SIXTY_MPS && v < SIXTY_MPS && v < pv) {
            val f = (pv - SIXTY_MPS) / (pv - v)
            brakeStartMs = p.elapsedMs + f * dtMs
            brakeDistM = (SIXTY_MPS + v) / 2.0 * (1 - f) * dt
            brakeMin = v
            brakeActive = true
        }

        // ---- stationary / arming ----
        if (v < STILL_MPS) {
            if (stillSince == null) stillSince = t
            lastStillMs = t
            if (phase == Phase.RUNNING) endRun()
            if (t - (stillSince ?: t) >= ARM_MS) phase = Phase.ARMED
        } else {
            stillSince = null
        }
        greenAtMs?.let { if (phase != Phase.RUNNING && t > it + StartLights.STAY_MS) greenAtMs = null }

        when (phase) {
            Phase.ARMED -> if (v >= MOVE_MPS) {
                val aGuess = max((v - pv) / dt, 1.0)
                launchAccel = aGuess
                launchMs = (t - v / aGuess * 1000.0).coerceIn(lastStillMs.toDouble(), t.toDouble())
                // GPS speed can lag the car a little, so it may have felt it go just before the last still fix.
                val felt = feltLaunchMs?.takeIf { it >= lastStillMs - FELT_EARLY_MS && it < t }
                if (felt != null) {
                    launchMs = felt
                    launchAccel = max(v / ((t - felt) / 1000.0), 1.0)
                }
                runDistanceM = v / 2.0 * (t - launchMs) / 1000.0
                refinePending = felt == null
                peakSpeed = v
                hit.clear()
                phase = Phase.RUNNING
                runStartMs = startWithRollout()
                lastSlip = slip
                slip = TimeSlip(utcMs = fix.utcMs, sharp = felt != null)
                slipOn = true
                timeReaction()
                checkTargets(p, pv, fix, v, 0.0, out, gpsHz, firstInterval = true)
            }
            Phase.RUNNING -> {
                if (refinePending) {
                    refinePending = false
                    val a = (v - pv) / dt
                    if (a > 0.5 && pv > 0) {
                        launchAccel = a
                        launchMs = (p.elapsedMs - pv / a * 1000.0).coerceIn(lastStillMs.toDouble(), p.elapsedMs.toDouble())
                        runDistanceM = pv / 2.0 * (p.elapsedMs - launchMs) / 1000.0
                        runStartMs = startWithRollout()
                        timeReaction()
                    }
                }
                val d0 = runDistanceM
                runDistanceM += (pv + v) / 2.0 * dt
                peakSpeed = max(peakSpeed, v)
                checkTargets(p, pv, fix, v, d0, out, gpsHz, firstInterval = false)
                val elapsed = t - launchMs
                if (hit.size == LAUNCH_KINDS || v < peakSpeed - LIFT_MPS || elapsed > MAX_RUN_MS) endRun()
            }
            Phase.IDLE -> Unit
        }
        return out
    }

    private fun startWithRollout(): Double =
        if (rollout) launchMs + sqrt(2 * ROLLOUT_M / launchAccel) * 1000.0 else launchMs

    private fun distanceOffset(): Double = if (rollout) ROLLOUT_M else 0.0

    private fun checkTargets(
        p: Fix, pv: Double, fix: Fix, v: Double, d0: Double,
        out: MutableList<PerfResult>, gpsHz: Double, firstInterval: Boolean,
    ) {
        val start = runStartMs ?: return
        val t0 = if (firstInterval) launchMs else p.elapsedMs.toDouble()
        val v0 = if (firstInterval) 0.0 else pv
        val span = fix.elapsedMs - t0
        if (span <= 0) return
        val dt = span / 1000.0

        for ((kind, target) in SPEED_TARGETS) {
            if (kind in hit || v0 >= target || v < target) continue
            val f = (target - v0) / (v - v0)
            val tHit = t0 + f * span
            val dist = d0 + (v0 + target) / 2.0 * f * dt - distanceOffset()
            hit += kind
            out += PerfResult(kind, (tHit - start).toLong(), dist, null, fix.utcMs, gpsHz)
        }
        val d1 = if (firstInterval) runDistanceM else d0 + (v0 + v) / 2.0 * dt
        for ((kind, distance) in DISTANCE_TARGETS) {
            val goal = distance + distanceOffset()
            if (kind in hit || d0 >= goal || d1 < goal) continue
            val tau = timeTo(goal - d0, v0, v, dt, d1 - d0)
            hit += kind
            out += PerfResult(kind, (t0 + tau * 1000.0 - start).toLong(), distance, v0 + (v - v0) / dt * tau, fix.utcMs, gpsHz)
        }
        for ((i, distance) in SLIP_MARKS.withIndex()) {
            val goal = distance + distanceOffset()
            if (!slipOn || d0 >= goal || d1 < goal) continue
            val tau = timeTo(goal - d0, v0, v, dt, d1 - d0)
            mark(i, (t0 + tau * 1000.0 - start).toLong(), v0 + (v - v0) / dt * tau)
        }
    }

    /** Seconds to cover [s] metres of an interval that goes steadily from [v0] to [v] in [dt] and covers [all]. */
    private fun timeTo(s: Double, v0: Double, v: Double, dt: Double, all: Double): Double {
        val a = (v - v0) / dt
        return if (abs(a) < 1e-6) s / max(v0, 0.1) else {
            val disc = v0 * v0 + 2 * a * s
            if (disc < 0) dt * (s / all) else (-v0 + sqrt(disc)) / a
        }.coerceIn(0.0, dt)
    }

    private fun timeReaction() {
        val green = greenAtMs ?: return
        val start = runStartMs ?: return
        slip = slip?.copy(reactionMs = (start - green).toLong())
    }

    private fun mark(i: Int, ms: Long, speed: Double) {
        val s = slip ?: return
        slip = when (i) {
            0 -> {
                if (ms > DRIVING_OFF_MS && s.reactionMs == null) {
                    // Just driving off, not a run: the last real slip goes back up.
                    slipOn = false
                    lastSlip
                } else {
                    s.copy(sixtyFt = ms)
                }
            }
            1 -> s.copy(threeThirtyFt = ms)
            2 -> s.copy(eighth = ms, eighthMps = speed)
            3 -> s.copy(thousandFt = ms)
            else -> s.copy(quarter = ms, quarterMps = speed)
        }
    }

    private fun endRun() {
        phase = Phase.IDLE
        runStartMs = null
        greenAtMs = null
        feltLaunchMs = null
        if (!slipOn) return
        slipOn = false
        // Worth keeping if it got going, or if the lights were run.
        if (slip?.threeThirtyFt != null || slip?.reactionMs != null) finishedSlip = slip else slip = lastSlip
    }

    companion object {
        const val STILL_MPS = 0.45          // ~1 mph
        const val MOVE_MPS = 0.9
        const val ARM_MS = 1500L
        const val LIFT_MPS = 2.2            // ~5 mph drop from peak = lifted
        const val MAX_RUN_MS = 45_000.0
        const val MAX_GAP_S = 3.0
        const val MAX_BRAKE_MS = 6_000.0    // slower than this is a normal stop, not a brake test
        const val ROLLOUT_M = 0.3048        // drag-strip 1-ft rollout
        val SIXTY_MPS = 60 * MPH_TO_MPS
        private const val LAUNCH_KINDS = 5
        private const val FELT_EARLY_MS = 800.0

        /** Sixty feet slower than this is pulling away from the lights in traffic. */
        const val DRIVING_OFF_MS = 3_600L

        val SPEED_TARGETS = listOf(
            PerfKind.ZERO_30 to 30 * MPH_TO_MPS,
            PerfKind.ZERO_60 to 60 * MPH_TO_MPS,
            PerfKind.ZERO_100KMH to 100 / 3.6,
        )
        val DISTANCE_TARGETS = listOf(
            PerfKind.EIGHTH_MILE to M_PER_MILE / 8,
            PerfKind.QUARTER_MILE to M_PER_MILE / 4,
        )

        /** The slip's lines, in metres: 60 ft, 330 ft, 1/8 mile, 1000 ft and 1/4 mile. */
        private val SLIP_MARKS = doubleArrayOf(60 * 0.3048, 330 * 0.3048, M_PER_MILE / 8, 1000 * 0.3048, M_PER_MILE / 4)
    }
}
