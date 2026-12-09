package com.apexdash.core

import com.apexdash.core.geo.LocalProjection
import com.apexdash.core.geo.Vec2
import com.apexdash.core.model.Fix
import com.apexdash.core.road.Bend
import com.apexdash.core.road.BendFinder
import com.apexdash.core.road.BendShape
import com.apexdash.core.road.CoDriver
import com.apexdash.core.road.RoadLearner
import com.apexdash.core.road.RoadMemory
import com.apexdash.core.sim.DemoDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A made-up road: straights and bends end to end, a point every metre. */
private class MadeUpRoad(start: Vec2 = Vec2(0.0, 0.0), headingDeg: Double = 20.0) {
    val x = ArrayList<Double>()
    val y = ArrayList<Double>()
    val h = ArrayList<Double>()
    val k = ArrayList<Double>()
    private var px = start.x
    private var py = start.y
    private var ph = Math.toRadians(headingDeg)

    fun straight(m: Int) = apply { repeat(m) { step(0.0) } }

    fun bend(radius: Double, deg: Double, right: Boolean) = apply {
        repeat((Math.toRadians(deg) * radius).toInt()) { step((if (right) 1 else -1) / radius) }
    }

    private fun step(curve: Double) {
        x += px
        y += py
        h += ph
        k += curve
        ph += curve
        px += sin(ph)
        py += cos(ph)
    }

    val end get() = Vec2(px, py)
    val endHeading get() = Math.toDegrees(ph)
    val length get() = x.size

    /** The same road the other way. */
    fun back() = MadeUpRoad().also { r ->
        for (i in x.indices.reversed()) {
            r.x += x[i]
            r.y += y[i]
            r.h += h[i] + PI
            r.k += -k[i]
        }
    }
}

class RoadTest {
    private val origin = LocalProjection(40.6, -111.6)
    private var clock = 0L

    /** Someone driving [road] at up to [top] m/s (or [cap] at each metre), slowing for its bends, seen by a GPS that wanders a few metres. */
    private fun drive(
        road: MadeUpRoad, top: Double = 22.0, hz: Double = 1.0, seed: Long = 1, noise: Double = 1.0, shiftM: Double = 0.0, cap: (Double) -> Double = { top },
    ): List<Pair<Fix, Double>> {
        val r = Random(seed)
        val n = road.length
        val v = DoubleArray(n) { min(min(top, cap(it.toDouble())), sqrt(3.4 / abs(road.k[it]).coerceAtLeast(1e-5))) }
        for (i in n - 2 downTo 0) v[i] = min(v[i], sqrt(v[i + 1] * v[i + 1] + 2 * 2.5))
        for (i in 1 until n) v[i] = min(v[i], sqrt(v[i - 1] * v[i - 1] + 2 * 2.0))
        val out = ArrayList<Pair<Fix, Double>>()
        var s = 0.0
        var bx = r.nextGaussian() * 2.0 * noise
        var by = r.nextGaussian() * 2.0 * noise
        val dt = 1 / hz
        while (s < n - 1) {
            val i = s.toInt()
            bx = bx * (1 - 0.03 * dt) + r.nextGaussian() * 0.4 * sqrt(dt) * noise
            by = by * (1 - 0.03 * dt) + r.nextGaussian() * 0.4 * sqrt(dt) * noise
            val side = Vec2(cos(road.h[i]), -sin(road.h[i])) * shiftM
            val (lat, lon) = origin.toLatLon(Vec2(road.x[i] + bx + side.x, road.y[i] + by + side.y))
            val deg = Math.toDegrees(road.h[i]) + r.nextGaussian() * 0.8 * noise
            out += Fix(clock, clock, lat, lon, null, v[i], (deg % 360 + 360) % 360, 4.0, 10) to s
            clock += (dt * 1000).toLong()
            s += v[i] * dt
        }
        clock += 3_600_000
        return out
    }

    private fun memoryOf(vararg drives: List<Pair<Fix, Double>>): RoadMemory {
        val m = RoadMemory()
        for (d in drives) RoadLearner(m).also { l -> d.forEach { l.onFix(it.first) } }
        return m
    }

    private fun coDriver(memory: RoadMemory) = CoDriver().apply {
        on = true
        saved = memory
    }

    /** What it says about the first bend coming up when the car is [before] metres from [at]. */
    private fun heard(c: CoDriver, drive: List<Pair<Fix, Double>>, at: Double, before: Double): Pair<Bend, Double>? {
        var said: Pair<Bend, Double>? = null
        for ((fix, s) in drive) {
            c.onFix(fix)
            if (s > at - before) {
                val a = c.info!!.ahead ?: return null
                said = a.bends.firstOrNull { it.startM > a.carM }?.let { it to it.startM - a.carM + (s - (at - before)) }
                break
            }
        }
        return said
    }

    @Test fun gradesEveryKindOfBend() {
        // Radius, how far round, and the number a co-driver would give it.
        val cases = listOf(
            Triple(12.0, 170.0, 1), Triple(9.0, 90.0, 1), Triple(30.0, 90.0, 2), Triple(55.0, 80.0, 3),
            Triple(90.0, 70.0, 4), Triple(145.0, 60.0, 5), Triple(250.0, 50.0, 6),
        )
        for ((radius, deg, grade) in cases) for (right in listOf(true, false)) {
            val road = MadeUpRoad().straight(600).bend(radius, deg, right).straight(500)
            val c = coDriver(memoryOf(drive(road, seed = 3)))
            val (bend, distance) = heard(c, drive(road, seed = 4), 600.0, 150.0) ?: error("No call for a $radius m bend")
            assertEquals("$radius m, $deg deg: which way", right, bend.right)
            assertEquals("$radius m, $deg deg: grade (drives like ${bend.radiusM.toInt()} m)", grade, bend.grade)
            assertEquals("$radius m, $deg deg: distance", 150.0, distance, 22.0)
            assertEquals("$radius m, $deg deg: angle", deg, bend.angleDeg, 16.0)
            if (grade == 1) assertEquals(deg > 130, bend.hairpin)
        }
    }

    @Test fun saysNothingOnAStraightOrANewRoad() {
        val road = MadeUpRoad().straight(2500)
        val c = coDriver(memoryOf(drive(road, seed = 5)))
        for ((fix, s) in drive(road, seed = 6)) {
            c.onFix(fix)
            if (s > 100 && s < 2300) {
                assertNotNull("lost at $s m", c.info!!.ahead)
                assertEquals("a bend at $s m on a straight", 0, c.info!!.ahead!!.bends.size)
            }
        }
        val elsewhere = MadeUpRoad(Vec2(4000.0, 3000.0), 100.0).straight(300).bend(60.0, 80.0, true).straight(300)
        for ((fix, _) in drive(elsewhere, seed = 7)) {
            c.onFix(fix)
            assertNull(c.info!!.ahead)
        }
        assertTrue(c.info!!.knownM > 2400)
    }

    @Test fun keepsARoadOnceHoweverOftenItsDriven() {
        val road = MadeUpRoad().straight(400).bend(80.0, 80.0, true).straight(300).bend(40.0, 100.0, false).straight(600).bend(120.0, 60.0, true).straight(400)
        val m = memoryOf(drive(road, seed = 1))
        val once = m.lengthM
        assertEquals(road.length.toDouble(), once, 120.0)
        for (seed in 2L..12L) RoadLearner(m).also { l -> drive(road, top = 16.0 + seed, seed = seed).forEach { l.onFix(it.first) } }
        assertTrue("grew from $once to ${m.lengthM} m", m.lengthM < once * 1.08)
        // The other way is a road of its own: its bends come in the other order, turning the other way.
        RoadLearner(m).also { l -> drive(road.back(), seed = 20).forEach { l.onFix(it.first) } }
        assertEquals(once * 2, m.lengthM, once * 0.1)
        val first = heard(coDriver(m), drive(road.back(), seed = 21), 400.0, 120.0)!!.first
        assertFalse(first.right)
        assertEquals(5, first.grade)
    }

    /** Straight on most days, left at the junction now and then: it can't know which until you've done it. */
    @Test fun doesntGuessAtAJunction() {
        val toJunction = MadeUpRoad().straight(900)
        val straightOn = MadeUpRoad().straight(900 + 700).bend(60.0, 90.0, true).straight(300)
        val left = MadeUpRoad().straight(900).bend(8.0, 90.0, false).straight(250).bend(90.0, 70.0, true).straight(400)
        for (order in listOf(listOf(straightOn, left), listOf(left, straightOn))) {
            val m = memoryOf(drive(order[0], seed = 1), drive(order[1], seed = 2), drive(order[0], seed = 3))
            for ((i, way) in listOf(straightOn, left).withIndex()) {
                val c = coDriver(m)
                var after = 0
                for ((fix, s) in drive(way, seed = 30L + i)) {
                    c.onFix(fix)
                    val a = c.info!!.ahead
                    if (s > 100 && s < 860) {
                        assertNotNull(a)
                        assertEquals("guessed at $s m", 0, a!!.bends.count { it.startM > a.carM })
                        if (s > 600) assertTrue(a.road.toFork)
                    }
                    // Past it, the way you went has one bend still to come.
                    val bendAt = if (way === straightOn) 1600.0 else 900.0 + 12 + 250
                    if (s > bendAt - 130 && s < bendAt - 60) {
                        assertNotNull("lost past the junction at $s m", a)
                        val b = a!!.bends.first { it.startM > a.carM }
                        assertTrue(b.right)
                        assertEquals(if (way === straightOn) 3 else 4, b.grade)
                        after++
                    }
                }
                assertTrue(after > 0)
            }
            // Going straight on, nothing from the turn it isn't taking: not as it nears the junction, nor as it crosses it.
            for (seed in 40L until 52L) {
                val c = coDriver(m)
                for ((fix, s) in drive(straightOn, seed = seed)) {
                    c.onFix(fix)
                    assertTrue("called the turn it didn't take, at $s m", c.drainCalls().flatten().all { it.right })
                    val a = c.info!!.ahead
                    if (a != null && s < 1250) assertEquals("showed the turn it didn't take, at $s m", 0, a.bends.size)
                }
            }
        }
        assertEquals(900, toJunction.length)
    }

    @Test fun aWanderToTheSideIsntAnotherRoad() {
        val road = MadeUpRoad().straight(3000).bend(100.0, 90.0, true).straight(400)
        val m = memoryOf(drive(road, seed = 1))
        val before = m.lengthM
        // A bad reflection in a canyon: 30 m off to one side for 600 m, then back.
        val d = drive(road, seed = 2).map { (fix, s) ->
            if (s < 1200 || s > 1800) fix to s else fix.copy(lon = fix.lon + 30 / 84_500.0) to s
        }
        RoadLearner(m).also { l -> d.forEach { l.onFix(it.first) } }
        assertEquals(before, m.lengthM, 1.0)
        for (i in 0 until m.size) assertFalse("left a fork behind", m.isFork(i))
    }

    /** One drive ended half way along, another began further on: once you've driven through, it sees right past the join. */
    @Test fun seesPastWhereAnOldDriveEnded() {
        val whole = MadeUpRoad().straight(900).bend(60.0, 90.0, true).straight(400)
        val all = drive(whole, seed = 1)
        val m = memoryOf(all.filter { it.second < 700 }, all.filter { it.second > 730 })
        assertEquals("before driving through it stops at the gap", 0, coDriver(m).let { c ->
            var n = 0
            for ((fix, s) in drive(whole, seed = 2)) if (s < 690) { c.onFix(fix); n = c.info!!.ahead?.bends?.size ?: 0 }
            n
        })
        RoadLearner(m).also { l -> drive(whole, seed = 3).forEach { l.onFix(it.first) } }
        val (bend, distance) = heard(coDriver(m), drive(whole, seed = 4), 900.0, 260.0)!!
        assertEquals(3, bend.grade)
        assertEquals(260.0, distance, 25.0)
    }

    @Test fun learnsALapTheFirstTimeRound() {
        val demo = DemoDrive(rateHz = 1.0, seed = 11)
        val c = CoDriver().apply {
            on = true
            saved = RoadMemory()
        }
        // The circuit's own bends, worked out from its shape.
        val circuit = demo.circuit
        val turned = FloatArray((circuit.length / BendFinder.STEP_M).toInt())
        var h = 0.0
        for (i in turned.indices) {
            turned[i] = h.toFloat()
            h += circuit.curvatureAt(DemoDrive.LAUNCH_S + (i + 0.5) * BendFinder.STEP_M) * BendFinder.STEP_M
        }
        val truth = BendFinder.find(0.0, turned)
        assertTrue("only ${truth.size} bends in the circuit", truth.size >= 4 && truth.any { it.right } && truth.any { !it.right })
        val plan = demo.plan(0)
        val lap2 = DemoDrive.HOLD_S + plan.timeAt(circuit.length)
        val called = ArrayList<Bend>()
        for (fix in demo.fixes(0, 0)) {
            val t = fix.elapsedMs / 1000.0
            if (t > DemoDrive.HOLD_S + plan.timeAt(2 * circuit.length - 60)) break
            c.onFix(fix.copy(bearingDeg = fix.bearingDeg))
            if (t < lap2 - 5) assertNull("knew the road on lap 1 at $t s", c.info!!.ahead)
            for (told in c.drainCalls()) called += told
        }
        assertEquals("called ${called.map { (if (it.right) "R" else "L") + it.grade }}, should be ${truth.map { (if (it.right) "R" else "L") + it.grade }}",
            truth.map { it.right }, called.map { it.right })
        for ((a, b) in truth.zip(called)) assertTrue("a ${a.grade} called as a ${b.grade}", abs(a.grade - b.grade) <= 1)
    }

    @Test fun callsEachBendOnceAndOnlyWhenItMatters() {
        val road = MadeUpRoad().straight(500).bend(60.0, 90.0, true).straight(20).bend(45.0, 80.0, false).straight(600).bend(250.0, 50.0, true).straight(300)
        val m = memoryOf(drive(road, seed = 1))
        fun calls(top: Double): List<List<Bend>> {
            val c = coDriver(m)
            val out = ArrayList<List<Bend>>()
            for ((fix, _) in drive(road, top = top, seed = 9)) {
                c.onFix(fix)
                out += c.drainCalls()
            }
            return out
        }
        val brisk = calls(26.0)
        assertEquals(2, brisk.size)
        assertEquals(listOf(true, false), brisk[0].map { it.right }) // "right three into left three"
        assertEquals(1, brisk[1].size)
        assertEquals(0, calls(7.0).size) // at 15 mph none of them need a word
    }

    @Test fun spotsABendThatTightens() {
        val tightens = MadeUpRoad().straight(400).bend(130.0, 45.0, false).bend(40.0, 80.0, false).straight(300)
        val m = memoryOf(drive(tightens, seed = 1))
        val bend = heard(coDriver(m), drive(tightens, seed = 2), 400.0, 100.0)!!.first
        assertEquals(BendShape.TIGHTENS, bend.shape)
        assertEquals(3, bend.grade)
        val opens = heard(coDriver(memoryOf(drive(tightens.back(), seed = 3))), drive(tightens.back(), seed = 4), 300.0, 100.0)!!.first
        assertEquals(BendShape.OPENS, opens.shape)
    }

    /** A gentle bend you'd hardly notice, then a hairpin just after it: the hairpin still gets called. */
    @Test fun aGentleBendDoesntHideASharpOne() {
        val road = MadeUpRoad().straight(600).bend(250.0, 25.0, true).straight(15).bend(12.0, 170.0, false).straight(400)
        val c = coDriver(memoryOf(drive(road, top = 15.0, seed = 1)))
        val called = ArrayList<Bend>()
        for ((fix, _) in drive(road, top = 15.0, seed = 2)) {
            c.onFix(fix)
            called += c.drainCalls().flatten()
        }
        assertTrue("called ${called.map { (if (it.right) "R" else "L") + it.grade }}", called.any { !it.right && it.hairpin })
    }

    /** Crawling out of a junction, a bend just ahead doesn't matter; pulling away towards it, it does. */
    @Test fun callsABendYouSpeedUpFor() {
        val road = MadeUpRoad().straight(600).bend(40.0, 80.0, false).straight(400)
        val c = coDriver(memoryOf(drive(road, seed = 1)))
        val called = ArrayList<Bend>()
        for ((fix, _) in drive(road, seed = 2, cap = { s -> if (s < 559) 6.0 else 99.0 })) {
            c.onFix(fix)
            called += c.drainCalls().flatten()
        }
        assertEquals(listOf(false), called.map { it.right })
    }

    /** Out to a viewpoint, round in three points, back the same way. Another day, driving on past it, there's no hairpin there. */
    @Test fun turningRoundIsntAHairpin() {
        val out = MadeUpRoad().straight(700).bend(100.0, 60.0, true).straight(500)
        val m = RoadMemory()
        RoadLearner(m).also { l -> (drive(out, seed = 1) + drive(out.back(), seed = 2)).forEach { l.onFix(it.first) } }
        val further = MadeUpRoad().straight(700).bend(100.0, 60.0, true).straight(1300)
        val c = coDriver(m)
        val called = ArrayList<Bend>()
        for ((fix, s) in drive(further, seed = 3)) {
            c.onFix(fix)
            called += c.drainCalls().flatten()
            val a = c.info!!.ahead
            if (a != null && s > 900) assertEquals("a bend that isn't there, at $s m", 0, a.bends.count { it.startM > a.carM })
        }
        assertEquals(listOf(true), called.map { it.right })
    }

    /** A file where a point leads to itself, or back to one made after it, can't send anything round forever. */
    @Test fun mendsOrRefusesBrokenLinks() {
        val m = RoadMemory()
        var last = RoadMemory.NONE
        repeat(3) {
            val id = m.add(406_000_000 + it * 900, -1_116_000_000, 0f, last)
            if (last != RoadMemory.NONE) m.setNext(last, id)
            last = id
        }
        val bytes = ByteArrayOutputStream().also { m.write(DataOutputStream(it)) }.toByteArray()
        // The last point's link on is written in full, at the very end: make it lead to itself.
        val loop = bytes.copyOf().also { ByteBuffer.wrap(it).putInt(it.size - 4, 2) }
        assertEquals(RoadMemory.NONE, RoadMemory.read(DataInputStream(ByteArrayInputStream(loop))).next(2))
        // The first point's link back follows its flags, position and heading: point it at the last.
        val backwards = bytes.copyOf().also { ByteBuffer.wrap(it).putInt(4 + 11, 2) }
        assertTrue(runCatching { RoadMemory.read(DataInputStream(ByteArrayInputStream(backwards))) }.exceptionOrNull() is IOException)
    }

    @Test fun savesAndLoads() {
        val road = MadeUpRoad().straight(400).bend(60.0, 90.0, true).straight(400)
        val other = MadeUpRoad().straight(200).bend(20.0, 90.0, true).straight(300)
        val m = memoryOf(drive(road, seed = 1), drive(other, seed = 2))
        val bytes = ByteArrayOutputStream().also { m.write(DataOutputStream(it)) }.toByteArray()
        assertTrue("${bytes.size} bytes for ${m.size} points", bytes.size < m.size * 13)
        val r = RoadMemory.read(DataInputStream(ByteArrayInputStream(bytes)))
        assertEquals(m.size, r.size)
        assertEquals(m.lengthM, r.lengthM, 0.5)
        for (i in 0 until m.size) {
            assertEquals(m.next(i), r.next(i))
            assertEquals(m.prev(i), r.prev(i))
            assertEquals(m.isFork(i), r.isFork(i))
        }
        val bend = heard(coDriver(r), drive(road, seed = 3), 400.0, 120.0)!!.first
        assertTrue(bend.right)
    }

    /** Forty made-up mountain roads, each learned on one drive and called on another: nearly every bend should be right. */
    @Test fun knowsFortyMountainRoads() {
        var bends = 0
        var missed = 0
        var wrongWay = 0
        var offByOne = 0
        var offByMore = 0
        var farOut = 0
        val r = Random(99)
        for (n in 0 until 40) {
            val road = MadeUpRoad(headingDeg = r.nextDouble() * 360).straight(300)
            class Made(val at: Double, val right: Boolean, val grade: Int)
            val made = ArrayList<Made>()
            var right = r.nextBoolean()
            repeat(10) {
                val radius = doubleArrayOf(13.0, 28.0, 33.0, 50.0, 60.0, 85.0, 100.0, 140.0, 165.0)[r.nextInt(9)]
                val deg = if (radius < 20) 120 + r.nextDouble() * 55 else 40 + r.nextDouble() * 80
                made += Made(road.length.toDouble(), right, BendFinder.gradeOf(radius + 1.5 * cos(Math.toRadians(deg / 2)) / (1 - cos(Math.toRadians(deg / 2))))!!)
                road.bend(radius, deg, right).straight(45 + r.nextInt(200))
                right = if (r.nextInt(3) == 0) right else !right
            }
            road.straight(200)
            val c = coDriver(memoryOf(drive(road, top = 20.0, seed = 1000L + n)))
            var i = 0
            for ((fix, s) in drive(road, top = 24.0, seed = 2000L + n)) {
                c.onFix(fix)
                while (i < made.size && s > made[i].at - 35) {
                    val want = made[i++]
                    bends++
                    val a = c.info!!.ahead
                    val b = a?.bends?.minByOrNull { abs(it.startM - a.carM - (want.at - s)) }?.takeIf { abs(it.startM - a.carM - (want.at - s)) < 45 }
                    when {
                        b == null -> missed++
                        b.right != want.right -> wrongWay++
                        abs(b.grade - want.grade) == 1 -> offByOne++
                        abs(b.grade - want.grade) > 1 -> offByMore++
                    }
                    if (b != null && abs(b.startM - a.carM - (want.at - s)) > 20) farOut++
                }
            }
        }
        val said = "$bends bends: $missed missed, $wrongWay the wrong way, $offByOne one grade out, $offByMore more, $farOut over 20 m out"
        println(said)
        assertTrue(said, missed + wrongWay + offByMore <= bends / 100 && offByOne <= bends / 8 && farOut <= bends / 20)
    }

    /**
     * Driving no one would do: round and round a car park's worth of streets with U-turns, stops, GPS jumps and gaps, so roads
     * overlap every way they can. Nothing sensible to say about it, but it must never break, hang or lose its links.
     */
    @Test(timeout = 60_000) fun survivesAnyDriving() {
        for (seed in 0L until 120L) {
            val r = Random(seed)
            val m = RoadMemory()
            val c = CoDriver().apply { on = true }
            repeat(4) { day ->
                val learner = RoadLearner(m)
                var x = r.nextDouble() * 200
                var y = r.nextDouble() * 200
                var h = r.nextInt(8) * PI / 4
                var curve = 0.0
                var speed = 8.0
                // From the second day on it knows what it learned before (and may be handed a new memory mid-drive).
                if (day > 0) c.saved = m.copy()
                for (i in 0 until 500) {
                    when (r.nextInt(40)) {
                        0 -> h += PI
                        1 -> { x += r.nextGaussian() * 120; y += r.nextGaussian() * 120 }
                        2, 3 -> h += (if (r.nextBoolean()) 1 else -1) * PI / 2
                        4 -> speed = 0.0
                        5, 6 -> speed = 3 + r.nextDouble() * 25
                        7, 8, 9 -> curve = r.nextGaussian() * 0.05
                        10 -> curve = 0.0
                        11 -> if (r.nextInt(6) == 0) c.reset()
                        12 -> if (r.nextInt(6) == 0) learner.breakOff()
                    }
                    if (x * x + y * y > 400 * 400) h = kotlin.math.atan2(-x, -y)
                    h += curve * speed
                    x += sin(h) * speed
                    y += cos(h) * speed
                    val (lat, lon) = origin.toLatLon(Vec2(x + r.nextGaussian() * 2, y + r.nextGaussian() * 2))
                    val fix = Fix(clock, clock, lat, lon, null, speed, if (speed > 2.5) (Math.toDegrees(h) % 360 + 360) % 360 else null, 3 + r.nextDouble() * 30, 8)
                    clock += if (r.nextInt(100) == 0) 60_000L else 1_000L
                    learner.onFix(fix)
                    c.onFix(fix)
                    c.drainCalls()
                    c.info!!.ahead?.let { a ->
                        assertTrue(a.carM.isFinite() && a.road.heading.all { it.isFinite() } && a.road.heading.size < 400)
                        for (b in a.bends) assertTrue(b.grade in 1..6 && b.endM >= b.startM && b.radiusM > 0)
                    }
                    assertTrue(learner.settled <= m.size)
                }
            }
            assertEquals("seed $seed: the co-driver tripped up", 0, c.faults)
            for (i in 0 until m.size) assertTrue("seed $seed: point $i links outside the memory", m.next(i) in -1 until m.size && m.next(i) != i && m.prev(i) in -1 until i)
            assertTrue(m.lengthM >= 0)
            val bytes = ByteArrayOutputStream().also { m.write(DataOutputStream(it)) }.toByteArray()
            assertEquals(m.size, RoadMemory.read(DataInputStream(ByteArrayInputStream(bytes))).size)
        }
    }

    /** A 10 Hz receiver puts points closer together; the calls should come out the same. */
    @Test fun worksWithAFasterGps() {
        val road = MadeUpRoad().straight(500).bend(55.0, 80.0, true).straight(400)
        val m = memoryOf(drive(road, hz = 10.0, seed = 1))
        val (bend, distance) = heard(coDriver(m), drive(road, hz = 10.0, seed = 2), 500.0, 150.0)!!
        assertEquals(3, bend.grade)
        assertEquals(150.0, distance, 20.0)
    }
}
