package com.apexdash.core

import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.gforce.GStats
import com.apexdash.core.model.GVec
import com.apexdash.core.sim.DemoDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G screen statistics: peak hold, maxima, grip shape, trace and corner/braking summaries. */
class GStatsTest {

    private fun <T> nn(v: T?): T {
        assertNotNull(v)
        return v!!
    }

    // 1 s apart, like the built-in GPS: smoothing leaves these values untouched.
    private fun GStats.feedLat(vararg lat: Double, speed: Double = 20.0) =
        lat.forEachIndexed { i, l -> onG(i * 1000L, GVec(0.0, l), speed) }

    @Test fun peakHoldKeepsTheBiggestValueThenFollowsLive() {
        val s = GStats()
        s.feedLat(0.2, 0.5, 0.3)
        assertEquals(0.5, s.snapshot().holdLat, 1e-9)
        s.onG(3000, GVec(0.0, 0.2), 20.0)
        assertEquals("hold expired after 1.5 s", 0.2, s.snapshot().holdLat, 1e-9)
        s.onG(4000, GVec(0.0, -0.6), 20.0)
        assertEquals("a bigger value of the other sign takes over at once", -0.6, s.snapshot().holdLat, 1e-9)
    }

    @Test fun cornerSummaryReportsPeakDirectionAndMinimumSpeed() {
        val s = GStats()
        val lat = doubleArrayOf(0.0, 0.3, 0.6, 0.82, 0.5, 0.1, 0.0)
        val v = doubleArrayOf(25.0, 22.0, 18.0, 15.0, 16.0, 19.0, 22.0)
        lat.indices.forEach { s.onG(it * 1000L, GVec(0.0, lat[it]), v[it]) }
        val c = nn(s.lastCorner)
        assertTrue(c.right)
        assertEquals(0.82, c.peakG, 1e-9)
        assertEquals(15.0, c.minSpeedMps, 1e-9)
        assertEquals(3000L, c.durationMs)
    }

    @Test fun sBendGivesTwoCorners() {
        val s = GStats()
        s.feedLat(0.4, 0.6, 0.5, -0.4)
        val first = nn(s.lastCorner)
        assertTrue(first.right)
        assertEquals(0.6, first.peakG, 1e-9)
        s.onG(4000, GVec(0.0, -0.7), 20.0)
        s.onG(5000, GVec(0.0, -0.5), 20.0)
        s.onG(6000, GVec(0.0, 0.0), 20.0)
        val second = nn(s.lastCorner)
        assertFalse(second.right)
        assertEquals(0.7, second.peakG, 1e-9)
    }

    @Test fun aSingleSpikeIsNotACorner() {
        val s = GStats()
        s.feedLat(0.0, 0.5, 0.0, 0.0)
        assertNull(s.lastCorner)
    }

    @Test fun brakingZoneReportsPeakAndSpeeds() {
        val s = GStats()
        val lon = doubleArrayOf(0.0, -0.4, -0.85, -0.6, -0.1, 0.0)
        val v = doubleArrayOf(30.0, 27.0, 20.0, 14.0, 12.0, 12.5)
        lon.indices.forEach { s.onG(it * 1000L, GVec(lon[it], 0.0), v[it]) }
        val b = nn(s.lastBrake)
        assertEquals(0.85, b.peakG, 1e-9)
        assertEquals("speed before braking began", 30.0, b.fromSpeedMps, 1e-9)
        assertEquals(12.0, b.toSpeedMps, 1e-9)
    }

    @Test fun gripShapeKeepsTheMaxInEachDirection() {
        val s = GStats()
        s.onG(0, GVec(-0.9, 0.0), 20.0)
        s.onG(1000, GVec(0.0, 0.8), 20.0)
        s.onG(2000, GVec(0.0, 0.5), 20.0)
        val e = s.snapshot().envelope
        assertEquals(0.9f, e[GStats.binOf(0.0, -0.9)], 1e-6f)
        assertEquals(0.8f, e[GStats.binOf(0.8, 0.0)], 1e-6f)
        assertEquals(2, e.count { it > 0f })
        assertEquals(0.9, s.peak.brake, 1e-9)
        assertEquals(0.8, s.peak.right, 1e-9)
        assertEquals(0.9, s.peak.combined, 1e-9)
    }

    @Test fun implausibleSpikesNeverBecomeMaxima() {
        val s = GStats()
        s.feedLat(0.6, 2.6)
        assertEquals(0.6, s.peak.right, 1e-9)
    }

    @Test fun parkedReadingsDontCount() {
        val s = GStats()
        s.onG(0, GVec(-0.5, 0.0), 1.0)
        assertEquals(0.0, s.peak.brake, 0.0)
        assertEquals(0, s.snapshot().cloud.count)
        assertEquals("the live readout still responds", -0.5, s.snapshot().holdLon, 1e-9)
    }

    @Test fun shortBumpsAreSmoothedAtSensorRate() {
        val s = GStats()
        for (i in 0 until 50) s.onG(i * 20L, GVec.ZERO, 20.0)
        s.onG(1000, GVec(-1.0, 0.0), 20.0) // one 20 ms spike: a pothole, not braking
        for (i in 51 until 100) s.onG(i * 20L, GVec.ZERO, 20.0)
        assertTrue("brake peak ${s.peak.brake}", s.peak.brake < 0.15)
        assertNull(s.lastBrake)
    }

    @Test fun traceCoversTheLast30Seconds() {
        val s = GStats()
        for (i in 0..40) s.onG(i * 1000L, GVec(0.0, 0.1), 20.0)
        val tr = s.snapshot().trace
        assertEquals(31, tr.count)
        assertEquals(10_000L, tr.t[0])
        assertEquals(40_000L, tr.t[tr.count - 1])
    }

    @Test fun snapshotIsReusedUntilNewData() {
        val s = GStats()
        s.feedLat(0.3)
        val a = s.snapshot()
        assertTrue(a === s.snapshot())
        s.onG(5000, GVec(0.0, 0.2), 20.0)
        assertFalse(a === s.snapshot())
    }

    @Test fun resetClearsEverything() {
        val s = GStats()
        s.feedLat(0.0, 0.4, 0.7, 0.5, 0.0)
        assertNotNull(s.lastCorner)
        s.reset()
        val info = s.snapshot()
        assertNull(info.lastCorner)
        assertEquals(0.0, info.peak.combined, 0.0)
        assertEquals(0, info.envelope.count { it > 0f })
        assertEquals(0, info.trace.count)
        assertEquals(0, info.cloud.count)
    }

    @Test fun demoLapProducesCornersBrakingAndAGripShape() {
        val drive = DemoDrive(rateHz = 1.0, noise = true)
        val engine = TelemetryEngine()
        val start = 1_000_000L
        for (fix in drive.fixes(start, 1_782_000_000_000L)) {
            if (fix.elapsedMs - start > (DemoDrive.HOLD_S + drive.crossingTimes(0)[2]) * 1000) break
            engine.onFix(fix)
        }
        val g = engine.dashState(GpsInfo(), recording = true).gInfo
        val corner = nn(g.lastCorner)
        assertTrue("corner peak ${corner.peakG}", corner.peakG in 0.3..1.3)
        val brake = nn(g.lastBrake)
        assertTrue("brake peak ${brake.peakG}", brake.peakG in 0.3..1.3)
        assertTrue("brake from ${brake.fromSpeedMps} to ${brake.toSpeedMps}", brake.fromSpeedMps > brake.toSpeedMps)
        assertTrue("total max ${g.peak.combined}", g.peak.combined in 0.6..1.4)
        assertTrue("grip shape bins ${g.envelope.count { it > 0f }}", g.envelope.count { it > 0f } >= 12)
        assertTrue(g.cloud.count > 100)
        assertEquals(engine.peakG().combined, g.peak.combined, 1e-9)
    }
}
