package com.apexdash.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import com.apexdash.core.engine.GpsInfo
import com.apexdash.core.engine.GpsStatus
import com.apexdash.core.engine.TelemetryEngine
import com.apexdash.core.motion.FrameGate
import com.apexdash.core.motion.Glide
import com.apexdash.core.motion.HeadingGlide
import com.apexdash.core.motion.NeonRoad
import com.apexdash.core.motion.RoadGlide
import com.apexdash.core.motion.Sparks
import com.apexdash.core.motion.Spring
import com.apexdash.core.motion.StarField
import com.apexdash.core.motion.TyreLoads
import com.apexdash.core.motion.WireCar
import com.apexdash.core.motion.patternStep
import com.apexdash.core.motion.showSpin
import com.apexdash.core.physics.BrakeHeat
import com.apexdash.core.road.RoadAhead
import com.apexdash.core.road.Stretch
import com.apexdash.core.sim.DemoDrive
import com.apexdash.core.sun.Sun
import com.apexdash.ui.components.heat
import com.apexdash.ui.components.loadColor
import com.apexdash.ui.theme.Skins
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What moves the 1.8 gauges: weight shift, liquid G, neon road, warp, spool and brake glow. */
class MotionTest {

    /** The co-driver's road with a fix a second: it should roll by evenly, never jump or go backwards, and stay with the car. */
    @Test fun theRoadRollsByBetweenFixes() {
        val heading = FloatArray(400)
        val glide = RoadGlide()
        val random = java.util.Random(4)
        var speed = 20.0
        var truth = 100.0
        var ahead = RoadAhead(1, 0, truth, speed, emptyList(), Stretch(0.0, heading, 2000.0, false))
        glide.step(ahead, 0f)
        for (frame in 1..1200) {
            val t = frame / 30.0
            speed = 20 + 6 * kotlin.math.sin(t / 3)
            truth += speed / 30
            if (frame % 30 == 0) ahead = RoadAhead(1, frame * 33L, truth + random.nextGaussian() * 1.0, speed, emptyList(), ahead.road)
            val was = glide.carM
            assertTrue(glide.step(ahead, 1 / 30f))
            val moved = (glide.carM - was) * 30
            assertTrue("$moved m/s at ${speed.toInt()}", moved > speed * 0.4 && moved < speed * 1.6)
            assertEquals(truth, glide.carM, 4.5)
        }
        // No more fixes: it carries on for a moment, then waits.
        var moving = 0
        repeat(150) { if (glide.step(ahead, 1 / 30f)) moving++ }
        assertTrue("$moving frames", moving in 40..80)
        // It lost the road and found it again somewhere else: straight there.
        glide.step(RoadAhead(2, 99_999, 7.0, 10.0, emptyList(), ahead.road), 1 / 30f)
        assertEquals(7.0, glide.carM, 1e-9)
    }

    @Test fun glideCoversTheGapBetweenReadingsEvenly() {
        val g = Glide()
        // A reading of 10 that should take a second to reach: halfway after half a second.
        repeat(15) { g.step(10f, 1 / 30f, 1f) }
        assertEquals(5f, g.value, 0.01f)
        assertFalse(g.settled)
        // A new reading part way: it carries on from where it is, without a jump.
        val before = g.value
        g.step(0f, 1 / 30f, 1f)
        assertTrue(abs(g.value - before) < 0.4f)
        repeat(40) { g.step(0f, 1 / 30f, 1f) }
        assertEquals(0f, g.value, 0f)
        assertTrue(g.settled)
    }

    @Test fun headingTurnsTheShortWayRound() {
        val h = HeadingGlide()
        assertEquals(350f, h.step(350f, 0.03f, 1f), 0f)
        repeat(40) { h.step(10f, 1 / 30f, 1f) }
        assertEquals("on through north, not back round", 370f, h.value, 0.01f)
        repeat(40) { h.step(null, 1 / 30f, 1f) }
        assertEquals("no heading: stays put", 370f, h.value, 0.01f)
        assertEquals(-20f, HeadingGlide.shortestTurn(10f, 350f), 1e-3f)
    }

    @Test fun liquidSwingsPastAndSettlesAtTheRealAngle() {
        val tilt = Spring(stiffness = 34f, damping = 2.1f)
        val target = atan(0.8f)
        var most = 0f
        repeat(30) { tilt.step(target, 1 / 30f); most = max(most, tilt.x) }
        assertTrue("it sloshes past: $most", most > target * 1.2f)
        repeat(300) { tilt.step(target, 1 / 30f) }
        assertEquals(target, tilt.x, 0.005f)
        // A long pause between frames can't make it fly off.
        val late = Spring(34f, 2.1f)
        repeat(50) { late.step(target, FrameGate.MAX_S); assertTrue(abs(late.x) < 2 * target) }
    }

    @Test fun framesAreCappedAndPausesDontJump() {
        val gate = FrameGate(30)
        var through = 0
        var time = 0f
        for (i in 0..600) { // ten seconds of a 60 Hz display
            val dt = gate.tick(i * 16_666_667L)
            if (dt > 0f) through++
            time += dt
        }
        assertEquals(300, through)
        assertEquals("no time is lost", 10f, time, 0.05f)
        assertEquals(FrameGate.MAX_S, gate.tick(60_000_000_000L), 0f)
    }

    @Test fun aHeadUnitThatCantKeepUpGetsHalfTheFrames() {
        /** Frames let through in [seconds] of a display that manages one every [everyMs]. */
        class Run(val gate: FrameGate) {
            var now = 0L
            fun frames(seconds: Int, everyMs: Double, moving: Boolean = true): Int =
                (1..(seconds * 1000 / everyMs).toInt()).count { now += (everyMs * 1e6).toLong(); gate.tick(now, moving) > 0f }
        }
        val slow = Run(FrameGate(30))
        assertEquals("slow: a few seconds' grace", 60, slow.frames(3, 50.0), 1)
        slow.frames(5, 50.0)
        assertTrue(slow.gate.eased)
        assertEquals("then 15 a second, once that lets it breathe", 150, slow.frames(10, 1000 / 60.0), 2)

        val fine = Run(FrameGate(30))
        fine.frames(3, 50.0) // a stutter as the page opens
        fine.frames(60, 1000 / 60.0)
        fine.frames(120, 150.0, moving = false) // parked, only looking in now and then
        assertFalse(fine.gate.eased)
        assertEquals(300, fine.frames(10, 1000 / 60.0), 1)
        val fifty = Run(FrameGate(30))
        fifty.frames(60, 20.0)
        assertFalse("a 50 Hz display is fine too", fifty.gate.eased)
    }

    private fun assertEquals(message: String, expected: Int, actual: Int, within: Int) =
        assertTrue("$message: $actual", abs(actual - expected) <= within)

    private fun assertEquals(expected: Int, actual: Int, within: Int) = assertEquals("frames", expected, actual, within)

    @Test fun wheelsNeverTurnFarEnoughToStrobe() {
        // The turbo wheel repeats every 60 degrees and the brake disc's holes every 25.7.
        val blades = (PI / 3).toFloat()
        val holes = (2 * PI / 14).toFloat()
        for (mph in 0..160 step 10) {
            val blade = showSpin(mph / 2.237f, 9f)
            val hole = showSpin(mph / 2.237f, 5.5f)
            assertEquals("at 30 frames a second nothing holds them back", blade / 30f, patternStep(blade, 1 / 30f, blades), 1e-6f)
            assertEquals(hole / 30f, patternStep(hole, 1 / 30f, holes), 1e-6f)
            for (dt in listOf(1 / 20f, 1 / 15f, FrameGate.MAX_S)) {
                assertTrue(patternStep(blade, dt, blades) < blades / 2)
                assertTrue(patternStep(hole, dt, holes) < holes / 2)
            }
        }
        assertEquals(0f, showSpin(0f, 9f), 0f)
        assertTrue(showSpin(30f, 9f) > showSpin(10f, 9f))
    }

    @Test fun weightMovesToTheOutsideAndTheFront() {
        val w = FloatArray(4)
        TyreLoads.of(0f, 0f, w)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f, 1f), w, 0f)
        TyreLoads.of(lat = 0.8f, lon = 0f, out = w) // right turn: onto the left tyres
        assertTrue(w[TyreLoads.FRONT_LEFT] > 1.5f && w[TyreLoads.REAR_LEFT] > 1.5f && w[TyreLoads.FRONT_RIGHT] < 0.5f)
        assertEquals("nothing is lost", 4f, w.sum(), 1e-4f)
        TyreLoads.of(lat = 0f, lon = -0.9f, out = w) // braking: onto the front
        assertTrue(w[TyreLoads.FRONT_LEFT] > 1.3f && w[TyreLoads.FRONT_RIGHT] > 1.3f && w[TyreLoads.REAR_LEFT] < 0.7f)
        TyreLoads.of(lat = 0f, lon = 0.5f, out = w) // accelerating: onto the back
        assertTrue(w[TyreLoads.REAR_LEFT] > w[TyreLoads.FRONT_LEFT])
    }

    @Test fun theWireframeCarStaysInItsSpaceAndLeansTheRightWay() {
        val car = WireCar()
        var x = 0f
        var up = 0f
        var down = 0f
        for (lat in -12..12 step 3) for (lon in -10..6 step 2) for (yaw in 4..8) {
            car.pose(lat / 10f, lon / 10f, 1f, yaw / 10f, 1f, 0f, 0f)
            for (a in listOf(car.body, car.wheels, car.patches, car.brakeLights)) for (i in a.indices step 2) {
                assertTrue(a[i].isFinite() && a[i + 1].isFinite())
                x = max(x, abs(a[i]))
                up = max(up, -a[i + 1])
                down = max(down, a[i + 1])
            }
        }
        val reach = "reach x $x, up $up, down $down"
        assertTrue(reach, x <= WireCar.REACH_X && up <= WireCar.REACH_UP && down <= WireCar.REACH_DOWN)
        assertTrue("and not far short of it: $reach", x > WireCar.REACH_X * 0.9f && up > WireCar.REACH_UP * 0.9f && down > WireCar.REACH_DOWN * 0.9f)

        // Seen from straight behind, a right turn leans the body to the left, a left turn to the right.
        fun lean(lat: Float): Double {
            car.pose(lat, 0f, 0f, 0f, 1f, 0f, 0f)
            return car.body.filterIndexed { i, _ -> i % 2 == 0 }.average()
        }
        assertEquals(0.0, lean(0f), 0.01)
        assertTrue("leans ${lean(0.9f)}", lean(0.9f) < -0.03 && lean(-0.9f) > 0.03)
    }

    @Test fun aGentleGAlreadyMovesTheCarAndItsTyres() {
        // Twice as far as a straight line near zero, all the way at full, and no further.
        assertEquals(0f, WireCar.shown(0f, 1f), 0f)
        assertEquals(0.19f, WireCar.shown(0.1f, 1f), 1e-4f)
        assertEquals(-0.19f, WireCar.shown(-0.1f, 1f), 1e-4f)
        assertEquals(1f, WireCar.shown(1f, 1f), 0f)
        assertEquals(1f, WireCar.shown(3f, 1f), 0f)
        for (i in 0 until 20) assertTrue(WireCar.shown((i + 1) / 20f, 1f) > WireCar.shown(i / 20f, 1f))

        // Seen side on, nose to the right: how much higher the front of the body is than the back.
        val car = WireCar()
        fun noseUp(lon: Float): Double {
            car.pose(0f, lon, 0f, (PI / 2).toFloat(), 1f, 0f, 0f)
            val xs = car.body.filterIndexed { i, _ -> i % 2 == 0 }
            val ys = car.body.filterIndexed { i, _ -> i % 2 == 1 }
            return ys.filterIndexed { i, _ -> xs[i] < -1.5f }.average() - ys.filterIndexed { i, _ -> xs[i] > 1.5f }.average()
        }
        val level = noseUp(0f)
        assertTrue("a tenth of a G of acceleration lifts the nose: ${noseUp(0.1f) - level}", noseUp(0.1f) - level > 0.12)
        assertTrue("a tenth of a G of braking dips it: ${noseUp(-0.1f) - level}", noseUp(-0.1f) - level < -0.07)

        // A fifth of a G of braking already shows plainly on the tyres: the fronts heavier, the backs lighter.
        car.pose(0f, -0.2f, 0f, 0.6f, 1f, 0f, 0f)
        assertTrue(car.shift.contentToString(), car.shift[TyreLoads.FRONT_LEFT] > 0.2f && car.shift[TyreLoads.FRONT_RIGHT] > 0.2f)
        assertTrue(car.shift.contentToString(), car.shift[TyreLoads.REAR_LEFT] < -0.2f && car.shift[TyreLoads.REAR_RIGHT] < -0.2f)
        car.pose(0f, 0f, 0f, 0.6f, 1f, 0f, 0f)
        assertArrayEquals("even when the car's still", FloatArray(4), car.shift, 1e-6f)
    }

    @Test fun aTyresColourMovesRoundTheWheelSoonInEverySkin() {
        fun hue(c: Color) = c.convert(ColorSpaces.Oklab).let { Math.toDegrees(atan2(it.blue, it.green).toDouble()) }
        fun apart(a: Color, b: Color) = abs(((hue(a) - hue(b)) % 360 + 540) % 360 - 180)
        for (skin in Skins.all) for (night in listOf(false, true)) {
            val p = skin.palette(night)
            fun at(t: Float) = loadColor(p.blue, p.green, p.amber, p.red, t)
            assertEquals(p.green, at(0f))
            assertEquals(p.blue, at(-1f))
            assertEquals(p.red, at(1f))
            assertTrue("${skin.title}: a fifth heavier is ${apart(at(0.2f), p.green)} degrees round", apart(at(0.2f), p.green) >= 12)
            assertTrue("${skin.title}: a fifth lighter is ${apart(at(-0.2f), p.green)} degrees round", apart(at(-0.2f), p.green) >= 12)
        }
    }

    @Test fun streaksComeTowardsYouAtTheCarsSpeed() {
        val a = StarField(120)
        val b = StarField(120)
        assertArrayEquals("the same every time", a.depth, b.depth, 0f)
        a.step(1 / 30f, 0f)
        assertArrayEquals("parked: they hang still", b.depth, a.depth, 0f)
        repeat(900) { a.step(1 / 30f, 45f) }
        assertTrue(a.depth.all { it in StarField.NEAREST..1f })
        assertTrue("faster, longer streaks", a.tail(0.4f, 40f) > a.tail(0.4f, 10f))
    }

    @Test fun sparksFlyOnlyWhileBrakingAndBurnOut() {
        val s = Sparks()
        repeat(30) { s.step(1 / 30f, 0f, 2f) }
        assertFalse(s.any)
        repeat(30) { s.step(1 / 30f, 60f, 2f) }
        assertTrue("they leave the bottom of the caliper, backwards", s.any && s.vx.zip(s.life).filter { it.second > 0f }.all { it.first < 0f })
        repeat(30) { s.step(1 / 30f, 0f, 2f) }
        assertFalse(s.any)
    }

    @Test fun roadBendsWithTheTurnNotJustTheG() {
        assertTrue(NeonRoad.bend(-0.8f, 25f) < -0.3f)
        assertTrue("a slow hairpin bends more than a fast sweeper", NeonRoad.bend(0.5f, 10f) > NeonRoad.bend(0.5f, 35f) * 2)
        assertEquals(0f, NeonRoad.bend(0.4f, 0f), 0f)
        assertEquals("the hills join up", NeonRoad.hills(0f), NeonRoad.hills((2 * PI).toFloat()), 1e-3f)
        for (i in 0 until 360) assertTrue(NeonRoad.hills(i * PI.toFloat() / 180) in 0f..1f)
    }

    /** Brakes from [mph] at a steady [g], at 10 Hz, after rolling at that speed for a moment. */
    private fun stop(h: BrakeHeat, mph: Double, g: Double): Long {
        var v = mph / 2.23694
        var t = 0L
        h.onG(t, 0.0, v)
        while (v > 0) {
            t += 100
            v = (v - g * 9.81 * 0.1).coerceAtLeast(0.0)
            h.onG(t, -g, v)
        }
        return t
    }

    @Test fun aHardStopGlowsAGentleOneHardlyDoesAndBothCool() {
        val hard = BrakeHeat()
        val t = stop(hard, 60.0, 0.9)
        assertTrue("hard stop ${hard.level}", hard.level in 0.65..0.95)
        val gentle = BrakeHeat()
        stop(gentle, 30.0, 0.25)
        assertTrue("gentle stop ${gentle.level}", gentle.level in 0.05..0.25)
        val coasting = BrakeHeat()
        for (i in 0..300) coasting.onG(i * 100L, -0.05, 25.0)
        assertEquals("lifting off isn't braking", 0.0, coasting.level, 0.0)
        hard.onG(t + 10_000, 0.0, 0.0)
        assertTrue("still warm after ten seconds ${hard.level}", hard.level in 0.25..0.55)
        hard.onG(t + 70_000, 0.0, 0.0)
        assertTrue("cold after a minute ${hard.level}", hard.level < 0.03)
        // Once-a-second GPS gives much the same glow.
        val slow = BrakeHeat()
        var v = 60 / 2.23694
        for (i in 0..4) { slow.onG(i * 1000L, if (i == 0) 0.0 else -0.85, v); v = (v - 0.85 * 9.81).coerceAtLeast(0.0) }
        assertTrue("at 1 Hz ${slow.level}", slow.level in 0.5..1.0)
    }

    @Test fun theDemoLapHeatsTheBrakesAndAFreshDriveStartsCold() {
        val e = TelemetryEngine()
        val heat = DemoDrive(rateHz = 1.0, seed = 7).fixes(1_000_000L, 1_764_345_600_000L).takeWhile { it.elapsedMs < 1_240_000L }
            .map { e.onFix(it); e.dashState(GpsInfo(GpsStatus.FIX), recording = true).brakeHeat }.toList()
        assertEquals("parked", 0f, heat.first(), 0f)
        assertTrue("hottest ${heat.max()}", heat.max() in 0.3f..1f)
        assertTrue("and it cools between corners", heat.zipWithNext().any { (a, b) -> b < a })
        e.resetSession()
        assertEquals(0f, e.dashState(GpsInfo(GpsStatus.FIX), recording = true).brakeHeat, 0f)
    }

    @Test fun heatingUpStaysVividInEverySkin() {
        fun vivid(c: Color) = c.convert(ColorSpaces.Oklab).let { hypot(it.green, it.blue) }
        for (skin in Skins.all) for (night in listOf(false, true)) {
            val p = skin.palette(night)
            val cool = skin.neon(p)
            // Screens can't show teal quite as vivid as blue or gold, so a little less is fine.
            val least = min(vivid(cool), min(vivid(p.amber), vivid(p.red))) * 0.7f
            for (i in 0..40) {
                val c = heat(cool, p.amber, p.red, i / 40f)
                assertTrue("${skin.title} at ${i / 40f}: ${vivid(c)} of $least", vivid(c) >= least)
                assertFalse("${skin.title} at ${i / 40f}: purple", c.blue > c.green * 1.1f && c.red > c.green * 1.1f && i < 20)
            }
            assertEquals(cool, heat(cool, p.amber, p.red, -1f))
            assertEquals(p.red, heat(cool, p.amber, p.red, 2f))
            if (skin == Skins.Rally || skin == Skins.Gt) assertTrue("a plain blend turns muddy", vivid(lerp(cool, p.amber, 0.5f)) < least)
        }
    }

    @Test fun theSunIsWhereItShouldBe() {
        // Utah at midsummer: up in the north-east, due south at solar noon, down in the north-west.
        val noon = 1_782_068_400_000L
        val set = Sun.nextEvent(noon, 38.5, -110.5)!!
        val rise = Sun.nextEvent(set.utcMs + 60_000, 38.5, -110.5)!!
        assertEquals(300.0, Sun.azimuthDeg(set.utcMs, 38.5, -110.5), 3.0)
        assertEquals(60.0, Sun.azimuthDeg(rise.utcMs, 38.5, -110.5), 3.0)
        val highest = (0..120).map { noon - 3_600_000L + it * 60_000L }.maxBy { Sun.elevationDeg(it, 38.5, -110.5) }
        assertEquals(180.0, Sun.azimuthDeg(highest, 38.5, -110.5), 3.0)
        assertEquals("the refactor left the height alone", 74.9, Sun.elevationDeg(highest, 38.5, -110.5), 0.3)
    }
}
