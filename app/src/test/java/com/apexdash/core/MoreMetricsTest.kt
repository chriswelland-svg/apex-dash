package com.apexdash.core

import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.perf.RollingTimer
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.physics.Turning
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.storage.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rolling acceleration times, turn rate / corner radius, and per-lap G for the replay. */
class MoreMetricsTest {

    /** Feeds a speed profile v(t) to a fresh rolling timer at [hz]. */
    private fun rolling(hz: Double, seconds: Double, v: (Double) -> Double): Map<PerfKind, Long> {
        val r = RollingTimer()
        val out = HashMap<PerfKind, Long>()
        var i = 0
        while (i / hz <= seconds) {
            val t = i / hz
            r.onFix((t * 1000).toLong(), v(t), 0L, hz).forEach { out[it.kind] = it.timeMs }
            i++
        }
        return out
    }

    @Test fun rollingTimesOnASteadyPull() {
        val a = 3.0 // m/s², a brisk pull
        val res = rolling(10.0, 40.0) { t -> 20 * MPH_TO_MPS + a * t }
        fun expected(from: Int, to: Int) = (to - from) * MPH_TO_MPS / a * 1000
        assertEquals(expected(30, 70), res.getValue(PerfKind.ROLL_30_70).toDouble(), 5.0)
        assertEquals(expected(40, 60), res.getValue(PerfKind.ROLL_40_60).toDouble(), 5.0)
        assertEquals(expected(50, 70), res.getValue(PerfKind.ROLL_50_70).toDouble(), 5.0)
        assertEquals(expected(60, 100), res.getValue(PerfKind.ROLL_60_100).toDouble(), 5.0)
    }

    @Test fun liftingBreaksThePull() {
        // 25 -> 55 mph, lift down to 50, then pull on to 75 (6 mph/s, a real pull): no 30-70, 40-60
        // or 50-70, because their lower crossings happened before the lift.
        val res = rolling(10.0, 40.0) { t ->
            val mph = when {
                t < 5.0 -> 25 + 6 * t
                t < 5.8334 -> 55 - 6 * (t - 5.0)
                else -> 50 + 6 * (t - 5.8334)
            }
            mph.coerceAtMost(75.0) * MPH_TO_MPS
        }
        assertNull(res[PerfKind.ROLL_30_70])
        assertNull(res[PerfKind.ROLL_50_70])
        assertNull(res[PerfKind.ROLL_40_60])
    }

    @Test fun gentleAccelerationIsNotAPull() {
        val res = rolling(1.0, 120.0) { t -> (25 + 0.4 * t).coerceAtMost(80.0) * MPH_TO_MPS } // ~0.02 g
        assertTrue(res.toString(), res.isEmpty())
    }

    @Test fun shortShiftPausesDontBreakThePull() {
        // Pull from 25 mph at 6 mph/s with a 0.6 s flat spot (gear change) at 55 mph.
        val res = rolling(10.0, 30.0) { t ->
            val mph = when {
                t < 5.0 -> 25 + 6 * t
                t < 5.6 -> 55.0
                else -> 55 + 6 * (t - 5.6)
            }
            mph * MPH_TO_MPS
        }
        // 30 mph at 0.83 s, 70 mph at 8.1 s.
        assertEquals(7267.0, res.getValue(PerfKind.ROLL_30_70).toDouble(), 5.0)
        assertNotNull(res[PerfKind.ROLL_50_70])
    }

    @Test fun rollingTimesMatchTheSimulatorLaunch() {
        for ((hz, tol) in listOf(10.0 to 60.0, 1.0 to 400.0)) {
            val drive = DemoDrive(rateHz = hz, noise = hz < 5)
            val engine = TelemetryEngine()
            val start = 1_000_000L
            for (fix in drive.fixes(start, 1_782_000_000_000L)) {
                if (fix.elapsedMs - start > (DemoDrive.HOLD_S + 30) * 1000) break
                engine.onFix(fix)
            }
            val plan = drive.plan(0)
            fun cross(mph: Double): Double {
                val target = mph * MPH_TO_MPS
                for (i in 0 until plan.v.size - 1) {
                    if (plan.v[i] < target && plan.v[i + 1] >= target) {
                        val u = (target - plan.v[i]) / (plan.v[i + 1] - plan.v[i])
                        return plan.t[i] + u * (plan.t[i + 1] - plan.t[i])
                    }
                }
                error("never reached $mph")
            }
            val got = engine.sessionPerf.filter { it.kind.rolling }.associateBy { it.kind }
            for ((kind, lo, hi) in listOf(Triple(PerfKind.ROLL_30_70, 30.0, 70.0), Triple(PerfKind.ROLL_40_60, 40.0, 60.0), Triple(PerfKind.ROLL_50_70, 50.0, 70.0))) {
                val r = got[kind]
                assertNotNull("$kind at $hz Hz", r)
                assertEquals("$kind at $hz Hz", (cross(hi) - cross(lo)) * 1000, r!!.timeMs.toDouble(), tol)
            }
        }
    }

    @Test fun turnRateAndRadius() {
        // 0.5 g at 20 m/s: radius v^2/a = 81.6 m, rate a/v = 0.245 rad/s = 14.05 deg/s.
        assertEquals(81.58, Turning.radiusM(0.5, 20.0)!!, 0.05)
        assertEquals(14.05, Turning.rateDegS(0.5, 20.0)!!, 0.02)
        assertEquals(-14.05, Turning.rateDegS(-0.5, 20.0)!!, 0.02)
        assertNull("straight", Turning.radiusM(0.01, 30.0))
        assertNull("parked", Turning.rateDegS(0.3, 1.0))
    }

    @Test fun replayLapGForce() {
        val drive = DemoDrive(rateHz = 1.0, noise = true)
        val engine = TelemetryEngine()
        engine.setTrack(drive.track)
        val start = 1_000_000L
        for (fix in drive.fixes(start, 1_782_000_000_000L)) {
            if (fix.elapsedMs - start > (DemoDrive.HOLD_S + drive.crossingTimes(0)[2] + 5) * 1000) break
            engine.onFix(fix)
        }
        val dyn = GpsDynamics()
        val samples = engine.sessionFixes.map { Sample(it, dyn.update(it), false) }
        val meta = SessionMeta("x", 0, 0, laps = engine.laps)
        val model = ReplayModel.build(meta, samples, engine.track)
        assertEquals(engine.laps.size, model.lapG.size)
        val lap = model.lapG[0]
        assertTrue("peak lat ${lap.peakLat}", lap.peakLat in 0.6..1.3)
        val avg = lap.avgCornerLat!!
        assertTrue("avg corner $avg", avg in 0.3..lap.peakLat)
        assertTrue("peak brake ${lap.peakBrake}", lap.peakBrake in 0.4..1.3)
        val info = model.gInfo(model.lapRanges[0])
        assertTrue(info.envelope.count { it > 0f } >= 10)
        assertEquals(lap.peakLat, maxOf(info.peak.left, info.peak.right), 0.05)
    }
}
