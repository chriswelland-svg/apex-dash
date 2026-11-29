package com.apexdash.core

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.geo.angleDiffDeg
import com.apexdash.core.geo.haversineM
import com.apexdash.core.geo.segmentIntersection
import com.apexdash.core.laps.Gates
import com.apexdash.core.model.Fix
import com.apexdash.core.model.GVec
import com.apexdash.core.physics.GpsDynamics
import com.apexdash.core.storage.SampleCodec
import com.apexdash.core.sun.Sun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.sin

class CoreMathTest {

    @Test fun haversineMatchesKnownDistance() {
        // One degree of latitude is ~111.2 km.
        assertEquals(111_195.0, haversineM(0.0, 0.0, 1.0, 0.0), 50.0)
    }

    @Test fun projectionRoundTrips() {
        val p = LocalProjection(38.5, -110.5)
        val local = p.toLocal(38.5012, -110.4987)
        val (lat, lon) = p.toLatLon(local)
        assertEquals(38.5012, lat, 1e-9)
        assertEquals(-110.4987, lon, 1e-9)
    }

    @Test fun angleDiffWrapsAround() {
        assertEquals(20.0, angleDiffDeg(350.0, 10.0), 1e-9)
        assertEquals(-20.0, angleDiffDeg(10.0, 350.0), 1e-9)
    }

    @Test fun segmentIntersectionFindsFraction() {
        val t = segmentIntersection(Vec2(0.0, -10.0), Vec2(0.0, 10.0), Vec2(-5.0, 5.0), Vec2(5.0, 5.0))
        assertNotNull(t)
        assertEquals(0.75, t!!, 1e-9)
        assertNull(segmentIntersection(Vec2(0.0, -10.0), Vec2(0.0, 0.0), Vec2(-5.0, 5.0), Vec2(5.0, 5.0)))
    }

    @Test fun crossingTimeUsesAcceleration() {
        // Constant speed: linear.
        assertEquals(1500L, Gates.crossingTimeMs(1000, 2000, 20.0, 20.0, 0.5))
        // Accelerating 10 -> 30 m/s over 1 s covers 20 m (a = 20 m/s^2). A quarter of the way (5 m)
        // is reached when 10 tau + 10 tau^2 = 5  ->  tau = 0.366 s (linear interpolation would say 0.25 s).
        assertEquals(1366.0, Gates.crossingTimeMs(1000, 2000, 10.0, 30.0, 0.25).toDouble(), 2.0)
    }

    @Test fun gpsLateralGMatchesCircle() {
        // Drive a 100 m radius circle at 20 m/s: lateral = v^2 / r = 4 m/s^2 = 0.408 g.
        val dyn = GpsDynamics()
        val p = LocalProjection(38.5, -110.5)
        val r = 100.0
        val v = 20.0
        var last = GVec.ZERO
        for (i in 0..60) {
            val t = i * 1.0
            val ang = v * t / r // radians travelled, clockwise
            val pos = Vec2(r * sin(ang), r * cos(ang))
            val (lat, lon) = p.toLatLon(pos)
            val heading = Math.toDegrees(ang) + 90.0
            last = dyn.update(Fix((t * 1000).toLong(), 0, lat, lon, null, v, heading % 360, 3.0))
        }
        assertEquals(0.408, last.lat, 0.01)
        assertEquals(0.0, last.lon, 0.01)
    }

    @Test fun sampleCodecRoundTrips() {
        val out = ByteArrayOutputStream()
        val w = SampleCodec.Writer(out, 5_000L, 1_700_000_000_000L)
        w.write(Fix(5_000L, 1_700_000_000_000L, 38.5123456, -110.4987654, 412.3, 26.82, 91.25, 3.4, 11), GVec(-0.85, 0.42), true)
        w.write(Fix(6_000L, 1_700_000_001_000L, 38.5124, -110.4987, null, null, null, null, null), GVec.ZERO, false)
        w.close()
        val bytes = out.toByteArray()
        // Truncate mid-record: the complete records must still read back.
        val samples = SampleCodec.read(ByteArrayInputStream(bytes.copyOf(bytes.size - 5)))
        assertEquals(1, samples.size)
        val all = SampleCodec.read(ByteArrayInputStream(bytes))
        assertEquals(2, all.size)
        val s = all[0]
        assertEquals(38.5123456, s.fix.lat, 1e-7)
        assertEquals(26.82, s.fix.speedMps!!, 0.01)
        assertEquals(91.25, s.fix.bearingDeg!!, 0.01)
        assertEquals(-0.85, s.g.lon, 0.001)
        assertTrue(s.imu)
        assertNull(all[1].fix.altM)
        assertNull(all[1].fix.speedMps)
        assertEquals(6_000L, all[1].fix.elapsedMs)
    }

    @Test fun sunIsUpAtNoonAndDownAtMidnight() {
        // 2026-06-21 at 19:00 UTC is around solar noon in Utah (lon -110.5).
        val noon = 1_782_068_400_000L
        assertTrue(Sun.elevationDeg(noon, 38.5, -110.5) > 60)
        assertTrue(Sun.isNight(noon + 12 * 3_600_000L, 38.5, -110.5))
    }

    @Test fun formattingIsStable() {
        assertEquals("1:24.38", Fmt.lapTime(84_380))
        assertEquals("58.21", Fmt.lapTime(58_210))
        assertEquals("−0.42", Fmt.delta(-420))
        assertEquals("+0.19", Fmt.delta(190))
        assertEquals("0:42:17", Fmt.duration(2_537_000))
        assertEquals("NE", Fmt.cardinal(42.0))
        assertEquals("N", Fmt.cardinal(359.0))
        assertEquals(60, Fmt.speed(26.8224, UnitSystem.IMPERIAL))
    }
}
