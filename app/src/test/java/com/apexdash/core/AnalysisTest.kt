package com.apexdash.core

import com.apexdash.core.analysis.DriveSummary
import com.apexdash.core.analysis.GSpot
import com.apexdash.core.analysis.RecordKind
import com.apexdash.core.analysis.Records
import com.apexdash.core.engine.GpsLock
import com.apexdash.core.engine.ReplayModel
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.gforce.GStats
import com.apexdash.core.model.PerfKind
import com.apexdash.core.model.PerfResult
import com.apexdash.core.model.SessionMeta
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.storage.Sample
import com.apexdash.core.voice.Callouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Corner report, lap compare, records and voice callouts. */
class AnalysisTest {

    /** The demo session up to a few seconds after [laps] complete laps, as the replay screen sees it. */
    private fun replay(drive: DemoDrive, laps: Int): Pair<ReplayModel, TelemetryEngine> {
        val engine = TelemetryEngine()
        engine.setTrack(drive.track)
        val start = 1_000_000L
        val until = (DemoDrive.HOLD_S + drive.crossingTimes(0)[laps] + 5) * 1000
        for (fix in drive.fixes(start, 1_782_000_000_000L)) {
            if (fix.elapsedMs - start > until) break
            engine.onFix(fix)
        }
        val dyn = GpsDynamics()
        val samples = engine.sessionFixes.map { Sample(it, dyn.update(it), false) }
        val meta = SessionMeta("x", samples.first().fix.utcMs, samples.last().fix.utcMs, laps = engine.laps, perf = engine.sessionPerf)
        return ReplayModel.build(meta, samples, engine.track) to engine
    }

    @Test fun lapTraceRunsLineToLine() {
        val drive = DemoDrive(rateHz = 1.0)
        val (model, _) = replay(drive, 2)
        for (i in model.meta.laps.indices) {
            val t = model.lapTrace(i)!!
            assertEquals(0.0, t.tMs.first(), 1e-6)
            assertEquals(model.meta.laps[i].timeMs.toDouble(), t.tMs.last(), 1.0)
            assertEquals(drive.circuit.length, t.lengthM, drive.circuit.length * 0.03)
        }
    }

    @Test fun aLapComparedWithItselfIsLevel() {
        val (model, _) = replay(DemoDrive(rateHz = 1.0), 2)
        val c = model.compare(0, 0)!!
        assertTrue(c.deltaMs.all { abs(it) < 1f })
    }

    @Test fun lapCompareMatchesTheSimulator() {
        val drive = DemoDrive(rateHz = 10.0, noise = false)
        val (model, _) = replay(drive, 2)
        val c = model.compare(0, 1)!!
        val laps = model.meta.laps
        assertEquals((laps[1].timeMs - laps[0].timeMs).toDouble(), c.totalDeltaMs, 1.0)
        assertEquals(c.totalDeltaMs, c.deltaMs.last().toDouble(), 20.0)
        val plan = drive.plan(0)
        val len = drive.circuit.length
        val first = ((DemoDrive.SF_S - DemoDrive.LAUNCH_S) % len + len) % len
        fun t(lap: Int, d: Double) = plan.timeAt(first + lap * len + d) - plan.timeAt(first + lap * len)
        for (frac in listOf(0.2, 0.45, 0.7, 0.9)) {
            val d = len * frac
            val truth = (t(1, d) - t(0, d)) * 1000
            assertEquals("delta at $frac of the lap", truth, c.deltaAt(d * c.lengthM / len), 40.0)
        }
    }

    @Test fun cornerReportOnTheDemoCircuit() {
        val (model, _) = replay(DemoDrive(rateHz = 1.0), 2)
        val r = model.corners
        assertNotNull(r)
        r!!
        assertTrue("corners ${r.corners.size}", r.corners.size in 4..14)
        // Numbered from the line, and their stretches cover the lap end to end.
        r.corners.forEachIndexed { i, c ->
            assertEquals(i + 1, c.number)
            assertTrue(c.startM <= c.apexM + 1e-6 && c.apexM <= c.endM + 1e-6)
            if (i > 0) assertEquals(r.corners[i - 1].segEndM, c.segStartM, 1e-6)
        }
        assertEquals(0.0, r.corners.first().segStartM, 1e-9)
        assertEquals(model.lapTrace(r.referenceLap)!!.lengthM, r.corners.last().segEndM, 1e-6)
        // Each lap's corner times add up to its lap time.
        for ((li, lap) in model.meta.laps.withIndex()) {
            val sum = r.laps[li].sumOf { it!!.segmentMs }
            assertEquals("lap $li", lap.timeMs.toDouble(), sum, 2.0)
        }
        // The apex is the slowest point, and the fastest lap through a corner is 0.00 behind itself.
        for ((ci, cl) in r.laps[r.referenceLap].withIndex()) {
            cl!!
            assertTrue(cl.minSpeedMps <= cl.inSpeedMps + 0.5 && cl.minSpeedMps <= cl.outSpeedMps + 0.5)
            assertTrue("peak ${cl.peakG}", cl.peakG in 0.25..1.4)
            assertEquals(0.0, r.deltaMs(r.bestLap[ci]!!, ci)!!, 1e-9)
        }
        val best = model.meta.laps[r.referenceLap].timeMs
        assertTrue(r.idealLapMs!! <= best + 1.0)
    }

    @Test fun driveSummaryAgreesWithTheGScreen() {
        val (model, engine) = replay(DemoDrive(rateHz = 1.0), 2)
        val sum = DriveSummary.of(model.meta, model.samples)
        val g = GStats()
        model.samples.forEach { g.onG(it.fix.elapsedMs, it.g, it.fix.speedMps ?: 0.0) }
        val peak = g.peak
        assertEquals(maxOf(peak.left, peak.right), sum.corner!!.value, 1e-6)
        assertEquals(peak.brake, sum.brake!!.value, 1e-6)
        assertEquals(peak.accel, sum.accel!!.value, 1e-6)
        assertEquals(peak.combined, sum.peakCombined, 1e-6)
        val env = g.snapshot().envelope
        for (b in env.indices) assertEquals(env[b], sum.envelope[b], 1e-4f)
        assertEquals(model.samples.maxOf { it.fix.speedMps ?: 0.0 }, sum.topSpeed!!.value, 1e-9)
        assertTrue(sum.pathX.size in 2..DriveSummary.MAX_PATH + 1)
        assertEquals(engine.sessionPerf.size, sum.perf.size)
        sum.perf.forEach { assertTrue(it.from <= it.to && it.to < sum.pathX.size) }
    }

    @Test fun recordsKeepDemoDrivesApart() {
        fun drive(id: String, demo: Boolean, corner: Double, start: Long) = DriveSummary(
            id, start, demo, 10, List(GStats.BINS) { (corner * 0.8).toFloat() }, corner,
            corner = GSpot(corner, 0, start, 20.0, right = true),
            perf = listOf(com.apexdash.core.analysis.PerfSpot(PerfKind.ZERO_60, (8000 - corner * 1000).toLong(), 80.0, null, start, 0, 1)),
            pathX = listOf(0f, 1f), pathY = listOf(0f, 1f),
        )
        val r = Records.of(listOf(drive("a", false, 0.8, 1), drive("b", false, 0.9, 2), drive("c", true, 1.3, 3)))
        assertEquals(false, r.demo)
        assertEquals("b", r.entries.getValue(RecordKind.CORNER).drive.id)
        assertEquals("b", r.entries.getValue(RecordKind.ZERO_60).drive.id)
        assertEquals(listOf("a", "b"), r.drives.map { it.id })
        assertEquals(0.72f, r.allTime[0], 1e-6f)
        val demoOnly = Records.of(listOf(drive("c", true, 1.3, 3)))
        assertEquals(true, demoOnly.demo)
        assertEquals("c", demoOnly.entries.getValue(RecordKind.CORNER).drive.id)
    }

    @Test fun calloutsReadWell() {
        assertEquals("Lap 3. 1 23.4. Plus 0.42.", Callouts.lap(3, 83_430, true, false, false, 420))
        assertEquals("Lap 4. 1 22.9. Minus 0.08.", Callouts.lap(4, 82_910, true, false, false, -80))
        assertEquals("Lap 1. 58.2. New best.", Callouts.lap(1, 58_210, true, allTimeBest = true, sessionBest = true, deltaMs = null))
        assertEquals("Lap 2, not timed.", Callouts.lap(2, 90_000, false, false, false, null))
        fun r(kind: PerfKind, ms: Long, dist: Double = 0.0, trap: Double? = null) = PerfResult(kind, ms, dist, trap, 0L, 10.0)
        assertEquals("0 to 60, 5.42 seconds. Best.", Callouts.perf(r(PerfKind.ZERO_60, 5420), true, UnitSystem.IMPERIAL))
        assertEquals("Quarter mile, 13.90 seconds at 101 miles per hour.", Callouts.perf(r(PerfKind.QUARTER_MILE, 13_900, 402.3, 45.0), false, UnitSystem.IMPERIAL))
        assertEquals("30 to 70, 4.87 seconds.", Callouts.perf(r(PerfKind.ROLL_30_70, 4870), false, UnitSystem.IMPERIAL))
        assertEquals("60 to 0 in 118 feet.", Callouts.perf(r(PerfKind.SIXTY_ZERO, 2900, 36.0), false, UnitSystem.IMPERIAL))
    }

    @Test fun greetsOnceAsTheGpsLocksOnNotAfterATunnel() {
        assertEquals("Hello, Chris.", Callouts.greeting("Chris"))
        assertEquals("Hello, Chris.", Callouts.greeting("  Chris "))
        assertEquals("Hello.", Callouts.greeting(" "))

        val lock = GpsLock()
        val min = 60_000L
        assertTrue("the first fix after Apex starts", lock.onFix(10_000))
        assertFalse(lock.onFix(11_000))
        // A two-minute tunnel: no second hello.
        assertFalse(lock.onFix(11_000 + 2 * min))
        // Parked out of signal for longer than the relock time: hello again.
        assertTrue(lock.onFix(11_000 + 2 * min + GpsLock.RELOCK_MS))
        assertFalse(lock.onFix(12_000 + 2 * min + GpsLock.RELOCK_MS))
        // Apex restarted: the next fix is a lock again, however soon it comes.
        lock.reset()
        assertTrue(lock.onFix(13_000 + 2 * min + GpsLock.RELOCK_MS))
    }
}
