package com.apexdash.core

import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.model.PerfKind
import com.apexdash.core.sim.DemoDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Drives the simulated circuit through the full engine and checks the numbers it produces
 * against the simulator's exact ground truth.
 */
class EngineDemoTest {

    private fun run(drive: DemoDrive, engine: TelemetryEngine, seconds: Double) {
        val start = 1_000_000L
        for (fix in drive.fixes(start, 1_782_000_000_000L)) {
            if (fix.elapsedMs - start > seconds * 1000) break
            engine.onFix(fix)
        }
    }

    private fun expectedZeroTo(drive: DemoDrive, target: Double): Double {
        val p = drive.plan(0)
        for (i in 0 until p.v.size - 1) {
            if (p.v[i] < target && p.v[i + 1] >= target) {
                val u = (target - p.v[i]) / (p.v[i + 1] - p.v[i])
                return p.t[i] + u * (p.t[i + 1] - p.t[i])
            }
        }
        error("never reached")
    }

    @Test fun lapTimesMatchGroundTruthAt10Hz() {
        val drive = DemoDrive(rateHz = 10.0, noise = false)
        val engine = TelemetryEngine()
        engine.setTrack(drive.track)
        run(drive, engine, DemoDrive.HOLD_S + drive.plan(0).duration - 1)
        val c = drive.crossingTimes(0)
        val laps = engine.laps
        assertTrue("expected 2 laps, got ${laps.size}", laps.size >= 2)
        assertEquals((c[1] - c[0]) * 1000, laps[0].timeMs.toDouble(), 15.0)
        assertEquals((c[2] - c[1]) * 1000, laps[1].timeMs.toDouble(), 15.0)
    }

    @Test fun lapTimesAreCloseAt1HzWithGpsNoise() {
        val drive = DemoDrive(rateHz = 1.0, noise = true)
        val engine = TelemetryEngine()
        engine.setTrack(drive.track)
        run(drive, engine, DemoDrive.HOLD_S + drive.plan(0).duration - 1)
        val c = drive.crossingTimes(0)
        val laps = engine.laps
        assertTrue(laps.size >= 2)
        assertEquals((c[1] - c[0]) * 1000, laps[0].timeMs.toDouble(), 200.0)
        assertEquals((c[2] - c[1]) * 1000, laps[1].timeMs.toDouble(), 200.0)
    }

    @Test fun autoSectorsAndDeltaAppearAfterFirstLap() {
        val drive = DemoDrive(rateHz = 1.0)
        val engine = TelemetryEngine()
        engine.setTrack(drive.track)
        val c = drive.crossingTimes(0)
        val start = 1_000_000L
        val midLap2Ms = ((DemoDrive.HOLD_S + c[1] + 40) * 1000).toLong()
        var midLap2: com.apexdash.core.engine.DashState? = null
        for (fix in drive.fixes(start, 1_782_000_000_000L)) {
            if (fix.elapsedMs - start > (DemoDrive.HOLD_S + c[2] + 5) * 1000) break
            engine.onFix(fix)
            if (midLap2 == null && fix.elapsedMs - start >= midLap2Ms) midLap2 = engine.dashState(GpsInfo(), recording = true)
        }
        // Mid lap 2, compared against lap 1.
        val lap = midLap2!!.lap!!
        assertNotNull("live delta", lap.deltaMs)
        assertTrue("delta ${lap.deltaMs} within 3 s", abs(lap.deltaMs!!) < 3000)
        assertNotNull(lap.predictedMs)
        assertEquals(3, lap.sectors.size)
        // Sectors were created after lap 1 and timed lap 2 completely.
        assertEquals(2, engine.track!!.sectors.size)
        val laps = engine.laps
        assertEquals(3, laps[1].sectorMs.size)
        assertEquals(laps[1].timeMs, laps[1].sectorMs.sum())
    }

    @Test fun dragTimesMatchGroundTruth() {
        val drive = DemoDrive(rateHz = 10.0, noise = false)
        val engine = TelemetryEngine()
        run(drive, engine, DemoDrive.HOLD_S + 30)
        val r = engine.sessionPerf.associateBy { it.kind }
        val zeroSixty = r[PerfKind.ZERO_60]
        assertNotNull("0-60 recorded", zeroSixty)
        assertEquals(expectedZeroTo(drive, 26.8224) * 1000, zeroSixty!!.timeMs.toDouble(), 60.0)
        assertNotNull("1/4 mile recorded", r[PerfKind.QUARTER_MILE])
        assertTrue(r[PerfKind.QUARTER_MILE]!!.trapSpeedMps!! > 35)
    }

    @Test fun dragTimesAt1HzAreUsable() {
        val drive = DemoDrive(rateHz = 1.0, noise = true)
        val engine = TelemetryEngine()
        run(drive, engine, DemoDrive.HOLD_S + 30)
        val zeroSixty = engine.sessionPerf.firstOrNull { it.kind == PerfKind.ZERO_60 }
        assertNotNull(zeroSixty)
        assertEquals(expectedZeroTo(drive, 26.8224) * 1000, zeroSixty!!.timeMs.toDouble(), 400.0)
    }

    @Test fun brakingSixtyToZeroIsDetected() {
        val drive = DemoDrive(rateHz = 10.0, noise = false)
        val engine = TelemetryEngine()
        run(drive, engine, DemoDrive.HOLD_S + drive.plan(0).duration + 2)
        val stop = engine.sessionPerf.lastOrNull { it.kind == PerfKind.SIXTY_ZERO }
        assertNotNull("60-0 recorded", stop)
        // Ground truth: last time the plan passes 60 mph on the way down, to the moment it stops.
        val p = drive.plan(0)
        val target = 26.8224
        var i = p.v.size - 2
        while (i > 0 && !(p.v[i] >= target && p.v[i + 1] < target)) i--
        val u = (p.v[i] - target) / (p.v[i] - p.v[i + 1])
        val tCross = p.t[i] + u * (p.t[i + 1] - p.t[i])
        val sCross = p.sigma[i] + u * (p.sigma[i + 1] - p.sigma[i])
        assertEquals((p.duration - tCross) * 1000, stop!!.timeMs.toDouble(), 150.0)
        assertEquals(p.sigma.last() - sCross, stop.distanceM, 3.0)
    }

    @Test fun placingStartFinishAfterDrivingRetimesTheSession() {
        val drive = DemoDrive(rateHz = 1.0)
        val engine = TelemetryEngine()
        run(drive, engine, DemoDrive.HOLD_S + drive.plan(0).duration - 1)
        assertTrue(engine.laps.isEmpty())
        // Tap on the main straight, near the real start/finish.
        val f = engine.sessionFixes.first()
        val proj = com.apexdash.core.geo.LocalProjection(f.lat, f.lon)
        val sf = drive.track.startFinish.center
        val ok = engine.setStartFinishAt(proj.toLocal(sf.lat, sf.lon), 30.0, "t1", "TEST", 0)
        assertTrue(ok)
        val c = drive.crossingTimes(0)
        assertTrue(engine.laps.size >= 2)
        assertEquals((c[1] - c[0]) * 1000, engine.laps[0].timeMs.toDouble(), 250.0)
    }
}
