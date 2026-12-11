package com.apexdash.core

import com.apexdash.core.aplog.ApChannel
import com.apexdash.core.aplog.ApLog
import com.apexdash.core.engine.EngineEvent
import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.gears.GearFit
import com.apexdash.core.gears.Gearing
import com.apexdash.core.gforce.CornerTracer
import com.apexdash.core.gforce.HeldG
import com.apexdash.core.model.Fix
import com.apexdash.core.model.ImuSample
import com.apexdash.core.model.PerfKind
import com.apexdash.core.perf.LaunchSensor
import com.apexdash.core.perf.PerfTimer
import com.apexdash.core.perf.StartLights
import com.apexdash.core.physics.CoolDown
import com.apexdash.core.physics.ImuAligner
import com.apexdash.core.physics.ImuCalibration
import com.apexdash.core.physics.TiltSource
import com.apexdash.core.physics.TiltTracker
import com.apexdash.core.physics.WaterCup
import com.apexdash.core.physics.tiltDrawn
import com.apexdash.core.road.Bend
import com.apexdash.core.road.BendShape
import com.apexdash.core.road.RoadMemory
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.trip.BreakTimer
import com.apexdash.core.trip.SpeedAlarm
import com.apexdash.core.voice.Callouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** The data behind 1.9's widgets. */
class DriveDataTest {

    /** Calls [f] with the time in ms and seconds, [hz] times a second for [seconds]. */
    private fun ticks(hz: Int, seconds: Double, from: Long = 0, f: (Long, Double) -> Unit) {
        for (i in 0..(seconds * hz).toInt()) f(from + i * 1000L / hz, i.toDouble() / hz)
    }

    // ------------------------------------------------------------------ held G

    private fun index(s: Float) = HeldG.SECONDS.indexOfFirst { it == s }

    @Test fun heldGIsWhatNeverDroppedOff() {
        for (hz in listOf(50, 10)) {
            val h = HeldG()
            ticks(hz, 12.0) { t, s -> h.onG(t, if (s in 2.0..6.2) 0.7 else 0.2, 0.0, 20.0) }
            val best = h.snapshot().best
            assertEquals("$hz Hz", 0.7f, best[index(3f)], 0.01f)
            assertEquals("$hz Hz", 0.7f, best[index(4f)], 0.01f)
            assertEquals("$hz Hz", 0.2f, best[index(5f)], 0.06f)
            assertEquals("$hz Hz", 0.2f, best[index(10f)], 0.01f)
        }
        assertEquals(3f, HeldG.SECONDS[HeldG.HEADLINE], 0f)
    }

    @Test fun aSpikeHoldsNothing() {
        val h = HeldG()
        ticks(50, 8.0) { t, s -> h.onG(t, if (s in 3.0..3.4) 1.2 else 0.3, 0.0, 20.0) }
        assertEquals(0.3f, h.snapshot().best[0], 0.01f)
        // Parked and crawling don't count, whatever the sensor says.
        val parked = HeldG()
        ticks(50, 8.0) { t, _ -> parked.onG(t, 0.5, 0.0, 1.0) }
        assertEquals(0f, parked.snapshot().best[0], 0f)
    }

    @Test fun heldGWorksFromGpsAlone() {
        val h = HeldG()
        val lat = listOf(0.1, 0.1, 0.5, 0.8, 0.82, 0.79, 0.81, 0.4, 0.1, 0.1)
        lat.forEachIndexed { i, g -> h.onG(i * 1000L, g, 0.0, 20.0) }
        val best = h.snapshot().best
        assertEquals(0.79f, best[index(3f)], 0.011f)
        assertTrue(best[index(4f)] in 0.45f..0.79f)
        for (i in 1 until best.size) assertTrue("longer can't be more", best[i] <= best[i - 1])
    }

    // ------------------------------------------------------------------ corner shape

    /** Brakes hard, eases off into a [side] bend, coasts for [coast] seconds, then gets on the power. */
    private fun corner(t: CornerTracer, hz: Int, side: Int, coast: Double, from: Long) {
        ticks(hz, 12.0, from) { ms, s ->
            val lon = when {
                s < 1 -> 0.0
                s < 1.4 -> -0.7 * (s - 1) / 0.4
                s < 3 -> -0.7
                s < 4.2 -> -0.7 * (4.2 - s) / 1.2
                s < 4.2 + coast -> -0.05
                s < 9 -> 0.3
                else -> 0.1
            }
            val lat = when {
                s < 3 -> 0.0
                s < 4.5 -> 0.75 * (s - 3) / 1.5
                s < 6 -> 0.75
                s < 7.5 -> 0.75 * (7.5 - s) / 1.5
                else -> 0.0
            }
            t.onG(ms, lat * side, lon, 18.0)
        }
    }

    @Test fun cornerShapeReadsTheBrakesAndTheCoasting() {
        for (hz in listOf(50, 1)) {
            val t = CornerTracer()
            corner(t, hz, -1, 1.0, 0)
            val c = t.snapshot()!!
            assertEquals("$hz Hz", false, c.right)
            assertFalse(c.live)
            assertEquals("$hz Hz", 0.75f, c.peakG, 0.03f)
            assertEquals("$hz Hz", 1.1f, c.coastS, if (hz == 1) 0.7f else 0.25f)
            // It brakes for about 3 seconds and is turning for the last 0.8 of them.
            assertEquals("$hz Hz", 0.27f, c.trail!!, if (hz == 1) 0.2f else 0.06f)
            assertTrue(c.count > 60)
            assertEquals("$hz Hz", -0.7f, (0 until c.count).minOf { c.lon[it] }, 0.03f)
        }
    }

    @Test fun anSBendIsTwoCornersAndAStopIsNone() {
        val t = CornerTracer()
        ticks(50, 8.0) { ms, s -> t.onG(ms, 0.6 * sin(s * Math.PI / 4), 0.0, 20.0) } // right for 4 s, then left for 4
        ticks(50, 2.0, 8_020) { ms, _ -> t.onG(ms, 0.0, 0.0, 20.0) }
        val second = t.snapshot()!!
        assertEquals(false, second.right)
        assertNull("no braking in it", second.trail)
        // Now brake to a stop in a straight line: it's not a corner, so the last one stays.
        var sawBraking = false
        ticks(50, 5.0, 12_000) { ms, s ->
            t.onG(ms, 0.0, if (s < 3) -0.5 else 0.0, max(0.0, 15 - 5 * s))
            if (t.snapshot()!!.right == null) sawBraking = true
        }
        assertTrue(sawBraking)
        assertEquals(second.number, t.snapshot()!!.number)
    }

    // ------------------------------------------------------------------ water cup

    /** Builds to [g] over [rise] seconds, holds it and lets go just as gently. */
    private fun pour(g: Double, rise: Double, hz: Int = 50): WaterCup = WaterCup().also { c ->
        ticks(hz, 4 + 2 * rise + 4) { t, s ->
            val lat = when {
                s < 2 -> 0.0
                s < 2 + rise -> g * (s - 2) / rise
                s < 6 + rise -> g
                else -> g * ((6 + 2 * rise - s) / rise).coerceIn(0.0, 1.0)
            }
            c.onG(t, lat, 0.0, 20.0)
        }
    }

    @Test fun smoothKeepsTheWaterAndSuddenSpillsIt() {
        assertEquals("a smooth 0.8 G", 1.0, pour(0.8, 2.0).level, 0.0)
        assertEquals("a quick 0.35 G", 1.0, pour(0.35, 0.2).level, 0.0)
        val snatched = pour(0.65, 0.2)
        assertTrue("snatched 0.65 G left ${snatched.level}", snatched.level in 0.80..0.99)
        assertTrue(snatched.spills in 1..2)
        assertTrue("harder spills more", pour(0.9, 0.2).level < snatched.level - 0.05)
        snatched.refill()
        assertEquals(1.0, snatched.level, 0.0)
        assertEquals(0, snatched.spills)
    }

    /** The demo laps at the limit: the cup should suffer, but not be empty by the first corner. */
    @Test fun aHardLapCostsYouSomeOfTheCup() {
        val e = TelemetryEngine()
        val demo = DemoDrive(rateHz = 10.0, seed = 4)
        val lap = DemoDrive.HOLD_S + demo.plan(0).timeAt(demo.circuit.length)
        for (fix in demo.fixes(0, 0)) {
            if (fix.elapsedMs > lap * 1000) break
            e.onFix(fix)
        }
        val cup = e.dashState(GpsInfo(), false).cup
        println("after a lap: ${cup.level} left, ${cup.spills} spills")
        assertTrue("${cup.level} left", cup.level in 0.25f..0.95f)
    }

    // ------------------------------------------------------------------ turbo timer

    @Test fun cruisingIsCoolAndHardPullsArent() {
        val c = CoolDown()
        ticks(10, 600.0) { t, _ -> c.onG(t, 0.0, 31.0, 0.0) } // ten minutes at 70 mph
        assertEquals(0.0, c.secondsLeft, 0.0)
        assertNull(c.info.coolAtMs)
        var t0 = 601_000L
        repeat(4) { // four pulls through the gears, with a breather between
            ticks(10, 7.0, t0) { t, s -> c.onG(t, 0.4 - 0.02 * s, 18 + 3.0 * s, 0.0) }
            ticks(10, 8.0, t0 + 7_100) { t, _ -> c.onG(t, -0.1, 25.0, 0.0) }
            t0 += 15_200
        }
        val hot = c.secondsLeft
        assertTrue("$hot s", hot in 40.0..CoolDown.MOST_S)
        ticks(1, 30.0, t0) { t, _ -> c.onG(t, 0.0, 0.0, null) }
        assertEquals("counts down a second a second", hot - 30, c.secondsLeft, 1.5)
        assertEquals(t0 + 30_000 + (c.secondsLeft * 1000).toLong(), c.info.coolAtMs!!)
        ticks(1, 90.0, t0 + 31_000) { t, _ -> c.onG(t, 0.0, 0.0, null) }
        assertNull(c.info.coolAtMs)
    }

    // ------------------------------------------------------------------ tilt

    /** A head unit leaning back 25 degrees and twisted 8, in a car tipped by [pitch] and [roll] and pushed by the G. */
    private class Mounted {
        private val random = Random(3)
        private val a = Math.toRadians(25.0)
        private val b = Math.toRadians(8.0)

        /** Car axes (right, forward, up) to the head unit's. */
        fun toUnit(r: Double, f: Double, u: Double): DoubleArray {
            val r2 = r * cos(b) - f * sin(b)
            val f2 = r * sin(b) + f * cos(b)
            return doubleArrayOf(r2, f2 * sin(a) + u * cos(a), -f2 * cos(a) + u * sin(a))
        }

        val forward get() = toUnit(0.0, 1.0, 0.0)

        fun reading(t: Long, pitch: Double, roll: Double, lon: Double, lat: Double, noise: Double = 0.15): ImuSample {
            val p = Math.toRadians(pitch)
            val q = Math.toRadians(roll)
            val v = toUnit((-sin(q) + lat) * STANDARD_G, (sin(p) + lon) * STANDARD_G, cos(p) * cos(q) * STANDARD_G)
            return ImuSample(t, v[0] + random.nextGaussian() * noise, v[1] + random.nextGaussian() * noise, v[2] + random.nextGaussian() * noise)
        }
    }

    @Test fun learnsLevelFromWhereYouStop() {
        val m = Mounted()
        val tilt = TiltTracker()
        val r = Random(8)
        var t = 0L
        fun driveOn() {
            tilt.onFix(t, 12.0, 0.0, m.forward)
            repeat(100) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.1, 0.0), false, m.forward); t += 20 }
        }
        repeat(40) { // forty stops, each on a little slope of its own
            driveOn()
            val pitch = r.nextGaussian() * 1.5
            val roll = r.nextGaussian() * 1.2
            repeat(200) { tilt.onImu(m.reading(t, pitch, roll, 0.0, 0.0), true, m.forward); t += 20 }
        }
        driveOn()
        assertEquals(40, tilt.mark!!.stops)
        repeat(300) { tilt.onImu(m.reading(t, 9.0, -6.0, 0.0, 0.0), true, m.forward); t += 20 }
        assertEquals(9.0, tilt.pitchDeg!!, 1.0)
        assertEquals(-6.0, tilt.rollDeg!!, 1.0)
    }

    /** GPS takes a second to see the car move off, and parked it wanders: neither may tip what level is. */
    @Test fun pullingAwayDoesntTipLevel() {
        val m = Mounted()
        val tilt = TiltTracker()
        var t = 0L
        fun drive(seconds: Int) = repeat(seconds) {
            tilt.onFix(t, 12.0, 0.0, m.forward)
            repeat(50) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), false, m.forward); t += 20 }
        }
        drive(5)
        repeat(30) { // thirty sets of lights, all on the flat
            repeat(250) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), true, m.forward); t += 20 }
            repeat(50) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.25, 0.0), true, m.forward); t += 20 } // pulling away, GPS not yet sure
            drive(5)
        }
        assertEquals(30, tilt.mark!!.stops)
        // Parked for ten minutes with GPS wandering now and then: one stop, one say.
        repeat(10) {
            repeat(3000) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), true, m.forward); t += 20 }
            tilt.onFix(t, 0.6, null, m.forward)
            repeat(5) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), false, m.forward); t += 20 }
        }
        assertEquals(31, tilt.mark!!.stops)
        repeat(250) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), true, m.forward); t += 20 }
        assertEquals(0.0, tilt.pitchDeg!!, 0.4)
        assertEquals(0.0, tilt.rollDeg!!, 0.4)
    }

    /** A hard launch from the lights, before GPS has seen the car move: it mustn't be taken for which way is up. */
    @Test fun aHardLaunchIsntTakenForUp() {
        val m = Mounted()
        val imu = ImuAligner(ImuCalibration(m.toUnit(0.0, 0.0, 1.0).toList(), m.forward.toList()))
        var t = 0L
        for (launch in 0 until 6) {
            // Stops of different lengths, so the launch lands at every point of a reading.
            repeat(250 + launch * 9) { imu.onSample(m.reading(t, 0.0, 0.0, 0.0, 0.0), true); t += 20 }
            repeat(50) { imu.onSample(m.reading(t, 0.0, 0.0, 0.7, 0.0), true); t += 20 }
            var lon = 0.0
            repeat(100) { imu.onSample(m.reading(t, 0.0, 0.0, 0.7, 0.0), false)?.let { lon = it.lon }; t += 20 }
            assertNotNull("lost which way is forwards after launch $launch", imu.forwardAxis)
            assertEquals("launch $launch", 0.7, lon, 0.05)
        }
    }

    @Test fun tellsAHillFromAcceleration() {
        val m = Mounted()
        val tilt = TiltTracker()
        var t = 0L
        repeat(200) { tilt.onImu(m.reading(t, 0.0, 0.0, 0.0, 0.0), true, m.forward); t += 20 }
        assertTrue(tilt.setLevel())
        // Up a 6 degree hill, speeding up at a quarter of a G, then round a right-hander at 0.4 G leaning 2 degrees left.
        var speed = 8.0
        var heading = 10.0
        for (second in 0 until 14) {
            val turning = second >= 7
            tilt.onFix(t, speed, heading, m.forward)
            repeat(50) {
                tilt.onImu(m.reading(t, 6.0, if (turning) -2.0 else 0.0, if (turning) 0.0 else 0.25, if (turning) 0.4 else 0.0), false, m.forward)
                t += 20
                if (!turning) speed += 0.25 * STANDARD_G / 50 else heading += Math.toDegrees(0.4 * STANDARD_G / speed) / 50
            }
            if (second == 6) {
                assertEquals(6.0, tilt.pitchDeg!!, 1.0)
                assertEquals(0.0, tilt.rollDeg!!, 1.0)
            }
        }
        assertEquals(6.0, tilt.pitchDeg!!, 1.2)
        assertEquals(-2.0, tilt.rollDeg!!, 1.2)
        assertTrue("set by hand, so stops don't move it", tilt.mark!!.byHand)
    }

    @Test fun aDegreeOfTiltIsDrawnSteepEnoughToSee() {
        assertEquals(0f, tiltDrawn(0f), 0f)
        assertTrue("1 degree looks like ${tiltDrawn(1f)}", tiltDrawn(1f) >= 4f)
        assertEquals(-tiltDrawn(5f), tiltDrawn(-5f), 0f)
        for (i in 0 until 64) assertTrue("steeper is always drawn steeper", tiltDrawn(i + 1f) > tiltDrawn(i.toFloat()))
        assertTrue("the steepest it can read still fits: ${tiltDrawn(64f)}", tiltDrawn(64f) < 45f)
    }

    // ------------------------------------------------------------------ gears

    /** A log of working up and down through [gears] of a box, with gear changes, a slow speed sensor and noise. */
    private fun gearLog(box: DoubleArray, drive: Double, gears: IntRange, withGear: Boolean, hz: Int = 15): ApLog {
        val r = Random(12)
        val rpm = ArrayList<Float>()
        val mph = ArrayList<Float>()
        val gear = ArrayList<Float>()
        var v = 1800 / (box[gears.first - 1] * drive)
        fun row(engine: Double, g: Int) {
            rpm += (engine + r.nextGaussian() * 15).toFloat()
            mph += (floor(v * 3.6) / 1.609344).toFloat() // whole km/h, as the car reports it
            gear += g.toFloat()
        }
        repeat(3) {
            for (g in gears) {
                val k = box[g - 1] * drive
                while (v * k < 5600) { row(v * k, g); v += 2.6 / g / hz * 1.5 }
                val next = (box.getOrElse(g) { box[g - 1] }) * drive
                for (i in 0 until hz / 2) row(v * (k + (next - k) * i / (hz / 2.0)), g) // changing up
            }
            while (v > 1800 / (box[gears.first - 1] * drive)) { row(900.0, 0); v -= 4.0 / hz } // coasting down in neutral
        }
        val n = rpm.size
        val channels = listOfNotNull(
            ApChannel("RPM", "RPM", rpm.toFloatArray()), ApChannel("Vehicle Speed", "mph", mph.toFloatArray()),
            if (withGear) ApChannel("Gear Position", "Gear", gear.toFloatArray()) else null,
        )
        return ApLog(FloatArray(n) { it.toFloat() / hz }, channels)
    }

    private val wrx = doubleArrayOf(3.166, 1.882, 1.296, 0.972, 0.738)

    @Test fun learnsTheGearsFromALog() {
        for (withGear in listOf(true, false)) {
            val g = GearFit.learn(gearLog(wrx, 117.0, 1..5, withGear), 1.0, "log.csv", 5)!!
            assertEquals(listOf(1, 2, 3, 4, 5), g.gears.map { it.number })
            assertEquals(5, g.measured)
            for (gear in g.gears) assertEquals("gear ${gear.number}, logged gear $withGear", wrx[gear.number - 1] * 117, gear.rpmPerMps, wrx[gear.number - 1] * 117 * 0.02)
        }
        // A speedo that reads 4% high is put right by the scale from lining the log up with GPS.
        val high = GearFit.learn(gearLog(wrx, 117.0, 1..5, true), 1 / 1.04, "log.csv", 5)!!
        assertEquals(wrx[2] * 117 * 1.04, high.gears[2].rpmPerMps, 4.0)
    }

    @Test fun fillsInTheGearsALogDoesntUse() {
        for (withGear in listOf(true, false)) {
            val g = GearFit.learn(gearLog(wrx, 121.0, 2..4, withGear), 1.0, "pulls.csv", 5)!!
            assertEquals(5, g.gears.size)
            assertEquals(listOf(false, true, true, true, false), g.gears.map { it.measured })
            assertEquals(wrx[0] * 121, g.gears[0].rpmPerMps, wrx[0] * 121 * 0.025)
            assertEquals(wrx[4] * 121, g.gears[4].rpmPerMps, wrx[4] * 121 * 0.025)
        }
    }

    @Test fun saysSoWhenALogIsntEnough() {
        assertNull("one gear", GearFit.learn(gearLog(wrx, 117.0, 3..3, true), 1.0, "", 0))
        assertNull("no RPM", GearFit.learn(ApLog(FloatArray(100) { it * 0.1f }, listOf(ApChannel("Vehicle Speed", "mph", FloatArray(100) { 30f }))), 1.0, "", 0))
        // Two or three gears of a box it has never heard of, with no gear number in the log: no telling which.
        val odd = doubleArrayOf(3.9, 2.5, 1.55, 1.15, 0.9, 0.7)
        assertNull(GearFit.learn(gearLog(odd, 110.0, 2..3, false), 1.0, "", 0))
        assertEquals(listOf(2, 3), GearFit.learn(gearLog(odd, 110.0, 2..3, true), 1.0, "", 0)!!.gears.map { it.number })
        assertEquals(6, GearFit.learn(gearLog(odd, 110.0, 1..6, false), 1.0, "", 0)!!.gears.size)
    }

    @Test fun picksTheGearThatPullsHardest() {
        val g = Gearing.DEMO
        assertEquals(1, g.bestPull(8.0, 6500)!!.number)
        assertEquals(2, g.bestPull(20.0, 6500)!!.number)
        assertEquals(3, g.bestPull(30.0, 6500)!!.number)
        assertNull(g.bestPull(90.0, 6500))
    }

    // ------------------------------------------------------------------ time slip

    /** Waits on the line, then goes at [accel] (tailing off with speed), seen by a GPS [hz] times a second. */
    private fun launch(p: PerfTimer, accel: Double, hz: Int, from: Long, goesAt: Double, seconds: Double = 25.0) {
        var v = 0.0
        val dt = 0.001
        var t = 0.0
        while (t < seconds) {
            if (t > goesAt) v += accel * (1 - v / 60) * dt
            if ((t * 1000).toLong() % (1000 / hz) == 0L && abs(t * 1000 - Math.round(t * 1000)) < 0.4) {
                val ms = from + Math.round(t * 1000)
                p.onFix(Fix(ms, ms, 40.0, -111.0, speedMps = v), v, hz.toDouble())
            }
            t += dt
        }
    }

    @Test fun fillsInASlipThatAgreesWithTheDragTimer() {
        for (hz in listOf(10, 1)) {
            val p = PerfTimer()
            val results = HashMap<PerfKind, Long>()
            var v = 0.0
            var x = 0.0
            val truth = DoubleArray(5)
            val marks = listOf(60, 330, 660, 1000, 1320).map { it * 0.3048 }
            for (ms in 0..24_000L) {
                if (ms > 4_300) {
                    v += 6.4 * (1 - v / 55) * 0.001
                    x += v * 0.001
                }
                for (i in marks.indices) if (truth[i] == 0.0 && x >= marks[i]) truth[i] = ms - 4_300.0
                if (ms % (1000 / hz) == 0L) p.onFix(Fix(ms, ms, 40.0, -111.0, speedMps = v), v, hz.toDouble()).forEach { results[it.kind] = it.timeMs }
            }
            val s = p.slip!!
            val got = listOf(s.sixtyFt!!, s.threeThirtyFt!!, s.eighth!!, s.thousandFt!!, s.quarter!!)
            for (i in got.indices) assertEquals("$hz Hz, line $i", truth[i], got[i].toDouble(), if (hz == 1) 130.0 else 40.0)
            assertEquals(results[PerfKind.EIGHTH_MILE], s.eighth)
            assertEquals(results[PerfKind.QUARTER_MILE], s.quarter)
            assertNull("no lights, no reaction", s.reactionMs)
            assertEquals(s, p.takeFinishedSlip())
            assertNull(p.takeFinishedSlip())
        }
    }

    @Test fun timesYourReactionToTheLights() {
        // The car goes 5.4 s in. Green at 5.0: a 0.4 reaction. Green at 5.6: went early.
        for ((green, reaction) in listOf(5_000L to 400.0, 5_600L to -200.0)) {
            val p = PerfTimer()
            p.onFix(Fix(0, 0, 40.0, -111.0, speedMps = 0.0), 0.0, 10.0)
            assertTrue(p.runLights(green))
            launch(p, 6.0, 10, 100, 5.3)
            assertEquals(reaction, p.slip!!.reactionMs!!.toDouble(), 90.0)
            assertFalse(p.slip!!.sharp)
            assertNull("the lights are done with", p.greenAtMs)
        }
        val moving = PerfTimer()
        moving.onFix(Fix(0, 0, 40.0, -111.0, speedMps = 9.0), 9.0, 10.0)
        moving.onFix(Fix(100, 100, 40.0, -111.0, speedMps = 9.0), 9.0, 10.0)
        assertFalse("not while moving", moving.runLights(5_000))
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(3_400L, 3_500L, 4_000L, 4_500L, 5_000L).map { StartLights.lit(5_000, it) })
    }

    @Test fun pullingAwayInTrafficKeepsTheLastSlip() {
        val p = PerfTimer()
        launch(p, 6.4, 10, 0, 3.0)
        val real = p.slip!!
        assertNotNull(real.quarter)
        p.onFix(Fix(26_000, 26_000, 40.0, -111.0, speedMps = 0.0), 0.0, 10.0)
        launch(p, 1.3, 10, 27_000, 3.0, seconds = 12.0)
        assertEquals(real, p.slip)
    }

    @Test fun feelsTheCarMoveOff() {
        val r = Random(6)
        val s = LaunchSensor()
        // Ten seconds idling on a slight slope, someone gets in, then away at 6 s from there.
        ticks(50, 10.0) { t, sec -> s.onG(t, 0.04 + r.nextGaussian() * 0.012 + if (sec in 4.0..4.3) 0.12 else 0.0) }
        assertNull(s.feltMs)
        ticks(50, 2.0, 10_020) { t, sec ->
            val push = ((sec - 0.98) * 1.6).coerceIn(0.0, 0.6)
            s.onG(t, 0.04 + r.nextGaussian() * 0.012 + push)
        }
        // Without the aligner's own smoothing it comes out early by the lag it allows for.
        assertEquals(11_000.0, s.feltMs!!, 160.0)
    }

    // ------------------------------------------------------------------ alerts and voice

    @Test fun theSpeedAlarmSpeaksOnce() {
        val a = SpeedAlarm()
        val said = listOf(30.0, 35.0, 36.0, 36.5, 35.5, 36.2, 34.0, 36.1).map { a.onSpeed(it, 35.8) }
        assertEquals(listOf(false, false, true, false, false, false, false, true), said)
    }

    @Test fun aBreakIsDueAfterTwoHoursUnlessYouveHadOne() {
        val b = BreakTimer()
        val due = ArrayList<Long>()
        var t = 0L
        fun drive(minutes: Int, speed: Double) = repeat(minutes * 60) { t += 1000; if (b.onFix(t, speed)) due += t / 60_000 }
        drive(70, 25.0)
        drive(4, 0.0) // fuel
        drive(80, 25.0)
        assertEquals(listOf(120L, 150L), due)
        drive(12, 0.0)
        drive(60, 25.0)
        assertEquals("a twelve minute stop was a break", 2, due.size)
        assertEquals("You've been driving 2 hours. Time for a break.", Callouts.breakDue(120 * 60_000L))
        assertEquals("You've been driving 2 and a half hours. Time for a break.", Callouts.breakDue(150 * 60_000L))
    }

    @Test fun readsBendsLikeACoDriver() {
        fun bend(grade: Int, right: Boolean, angle: Double = 70.0, shape: BendShape = BendShape.EVEN, length: Double = 60.0) =
            Bend(0.0, length, right, grade, angle, 50.0, shape)
        assertEquals("Left 4.", Callouts.bends(listOf(bend(4, false))))
        assertEquals("Right 3, tightens. Into hairpin left.", Callouts.bends(listOf(bend(3, true, shape = BendShape.TIGHTENS), bend(1, false, 165.0))))
        assertEquals("Square right.", Callouts.bends(listOf(bend(1, true, 90.0))))
        assertEquals("Right 5, long.", Callouts.bends(listOf(bend(5, true, length = 200.0))))
        assertEquals("Over 80.", Callouts.speedAlarm(80 * MPH_TO_MPS, UnitSystem.IMPERIAL))
    }

    // ------------------------------------------------------------------ all of it together

    /** Wild GPS and sensor readings, gaps, clocks that go backwards, buttons pressed at the wrong moment: the gauges must stay sane. */
    @Test(timeout = 60_000) fun theEngineSurvivesNonsense() {
        for (seed in 0L until 40L) {
            val r = Random(seed)
            val e = TelemetryEngine(TelemetryEngine.Settings(rollout = r.nextBoolean(), speedAlarmMps = 20.0, breakAlert = true))
            e.coDriver.on = r.nextBoolean()
            var t = 1_000L
            var v = 0.0
            var h = 0.0
            var x = 0.0
            var y = 0.0
            for (i in 0 until 6_000) {
                t += when (r.nextInt(400)) {
                    0 -> 90_000L
                    1 -> -500L
                    2 -> 0L
                    else -> 20L
                }
                val g = { r.nextGaussian() * if (r.nextInt(300) == 0) 60.0 else 1.5 }
                e.onImu(ImuSample(t, g(), 9.5 + g(), 2.0 + g()))
                if (i % 50 == 0) {
                    v = if (r.nextInt(6) == 0) 0.0 else (v + r.nextGaussian() * 6).coerceIn(0.0, 70.0)
                    h += r.nextGaussian() * 30
                    x += sin(Math.toRadians(h)) * v
                    y += cos(Math.toRadians(h)) * v
                    e.onFix(Fix(t, t, 40 + y / 111_000, -111 + x / 84_000, if (r.nextBoolean()) r.nextDouble() * 3000 else null,
                        if (r.nextInt(9) == 0) null else v, if (r.nextInt(5) == 0) null else (h % 360 + 360) % 360, r.nextDouble() * 40, 7))
                }
                when (r.nextInt(900)) {
                    0 -> e.runLights(t, 1_500)
                    1 -> e.refillCup()
                    2 -> e.tilt.setLevel()
                    3 -> e.resetSession()
                }
                e.drainEvents()
                if (i % 10 != 0) continue
                val s = e.dashState(GpsInfo(), true)
                assertTrue(s.cup.level in 0f..1f)
                assertTrue(s.held.best.all { it.isFinite() && it in 0f..2f } && s.held.now.all { it.isFinite() })
                for (k in 1 until s.held.best.size) assertTrue(s.held.best[k] <= s.held.best[k - 1] + 1e-4f)
                s.corner?.let { c -> assertTrue(c.count <= c.lat.size && c.peakG.isFinite() && c.coastS >= 0 && (c.trail ?: 0f) in 0f..1f) }
                s.tilt?.let { assertTrue((it.pitchDeg ?: 0.0).isFinite() && abs(it.rollDeg ?: 0.0) <= 90) }
                s.cool.coolAtMs?.let { assertTrue(it <= t + 91_000) }
            }
            assertEquals("seed $seed: the co-driver tripped up", 0, e.coDriver.faults)
        }
    }

    @Test fun theDemoDriveFillsEveryGauge() {
        val e = TelemetryEngine(TelemetryEngine.Settings(speedAlarmMps = 40.0, breakAlert = true))
        e.demoTilt = true
        e.coDriver.on = true
        e.coDriver.saved = RoadMemory()
        val demo = DemoDrive(rateHz = 1.0, seed = 5)
        val seconds = DemoDrive.HOLD_S + demo.plan(0).timeAt(demo.circuit.length * 1.6)
        val events = ArrayList<EngineEvent>()
        for (fix in demo.fixes(0, 0)) {
            if (fix.elapsedMs > seconds * 1000) break
            e.onFix(fix)
            events += e.drainEvents()
        }
        val s = e.dashState(GpsInfo(), true)
        assertTrue("held ${s.held.best[HeldG.HEADLINE]}", s.held.best[HeldG.HEADLINE] in 0.5f..1.1f)
        assertNotNull(s.corner)
        assertEquals(TiltSource.DEMO, s.tilt!!.source)
        assertNotNull("a hard lap leaves the turbo hot", s.cool.coolAtMs)
        assertNotNull("second lap, so it knows the road", s.road!!.ahead)
        assertNotNull(s.perf.slip!!.quarter)
        assertEquals(1, events.filterIsInstance<EngineEvent.Slip>().size)
        assertTrue(events.any { it is EngineEvent.OverSpeed })
        assertTrue(events.any { it is EngineEvent.Bends })
        e.resetSession()
        val fresh = e.dashState(GpsInfo(), false)
        assertEquals(0f, fresh.held.best[0], 0f)
        assertNull(fresh.corner)
        assertNull(fresh.perf.slip)
        assertNull(fresh.road!!.ahead)
        assertEquals(1f, fresh.cup.level, 0f)
        assertTrue(sqrt(1.0) == 1.0)
    }
}
